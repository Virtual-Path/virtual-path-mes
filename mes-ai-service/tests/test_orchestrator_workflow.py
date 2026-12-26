"""ScenarioOrchestrator 工作流测试（mock LLM + fake sim）。"""
import copy
import json
import shutil
from datetime import datetime

import pytest

from src.orchestrator.errors import (
    LLMUnavailable,
    PatchRejected,
    SimNotFound,
    SimUnavailable,
    ToolNotFound,
)
from src.orchestrator.orchestrator import ScenarioOrchestrator, _tweak_scenario_for_variant
from src.orchestrator.schema_gate import REPO_ROOT, SchemaGate
from src.orchestrator.tools import OrchestratorToolRegistry
from src.services.llm_service import LLmService
from tests.orchestrator_fakes import FakeSim, ScriptedLLM, load_example, user_text


@pytest.fixture(autouse=True)
def _clean_env(monkeypatch):
    monkeypatch.delenv("LLM_PROVIDER", raising=False)
    monkeypatch.delenv("SIM_CONTRACTS_DIR", raising=False)
    monkeypatch.delenv("ORCHESTRATOR_DATA_DIR", raising=False)


def mock_llm() -> LLmService:
    return LLmService({"llm": {"provider": "mock"}})


def make_orchestrator(
    tmp_path,
    *,
    llm=None,
    sim=None,
    validator=None,
    kpi_fn=None,
    initial_scenarios=None,
    gate=None,
):
    fake = sim or FakeSim(kpi_fn=kpi_fn, validator=validator, initial_scenarios=initial_scenarios)
    orchestrator = ScenarioOrchestrator(
        llm=llm if llm is not None else mock_llm(),
        sim=fake.make_client(),
        gate=gate or SchemaGate(),
        data_dir=tmp_path / "data",
    )
    return orchestrator, fake


def assert_steps_well_formed(steps):
    for step in steps:
        assert set(["step", "tool", "inputSummary", "outputSummary", "ok"]).issubset(step.keys())
        assert isinstance(step["step"], int)
        assert isinstance(step["ok"], bool)
        if not step["ok"]:
            assert step.get("error")


# ---------------------------------------------------------------------------
# Happy paths
# ---------------------------------------------------------------------------


def test_mock_happy_path_generates_validates_simulates_ranks_and_persists_trace(tmp_path):
    def kpi_fn(scenario, seeds):
        is_variant = "变体" in str(scenario.get("name") or "")
        return {
            "throughput": 200.0 if is_variant else 100.0,
            "onTimeDeliveryRate": 0.96 if is_variant else 0.90,
            "oee": 0.86 if is_variant else 0.80,
            "avgLeadTime": 800 if is_variant else 1000,
            "scrapRate": 0.01 if is_variant else 0.03,
        }

    orchestrator, fake = make_orchestrator(tmp_path, kpi_fn=kpi_fn)
    result = orchestrator.orchestrate(
        "提升机加线产能", variants=2, max_rounds=2, save_snapshot=True
    )

    assert result["runId"].startswith("orch-")
    assert result["goal"] == "提升机加线产能"
    assert result["baseScenarioId"] is None
    assert result["timestamp"].endswith("Z")
    assert result["llm"]["provider"] == "mock"

    candidates = result["candidates"]
    assert len(candidates) == 2
    for candidate in candidates:
        assert {
            "scenarioId",
            "valid",
            "violations",
            "runId",
            "kpis",
            "score",
            "rank",
            "notes",
        }.issubset(candidate.keys())
        assert candidate["valid"] is True
        assert candidate["runId"] and candidate["runId"].startswith("run-")
        assert candidate["kpis"]["throughput"] in (100.0, 200.0)
        assert candidate["rank"] in (1, 2)

    primary, variant = candidates
    assert primary["scenarioId"] != variant["scenarioId"]
    assert "_v2" in variant["scenarioId"]
    assert set(fake.scenarios) == {primary["scenarioId"], variant["scenarioId"]}
    assert set(fake.scenarios) == {c["scenarioId"] for c in candidates}

    # 变体 KPI 更优 -> 排名第 1；主候选第 2
    assert variant["rank"] == 1 and primary["rank"] == 2
    assert variant["score"] == pytest.approx(96.1)
    assert primary["score"] == pytest.approx(73.7)
    assert variant["score"] > primary["score"]

    recommended = result["recommended"]
    assert recommended["scenarioId"] == variant["scenarioId"]
    assert recommended["runId"] == variant["runId"]
    assert recommended["rank"] == 1
    assert result["recommendedScenarioId"] == variant["scenarioId"]
    assert result["recommendedRunId"] == variant["runId"]

    # 对比：一次调用包含两次运行
    assert len(fake.comparisons) == 1
    assert fake.comparisons[0]["runIds"] == [primary["runId"], variant["runId"]]
    assert result["comparison"]["runIds"] == [primary["runId"], variant["runId"]]

    # 快照：标签 `AI <goal>`，关联推荐方案与运行
    assert len(fake.snapshots) == 1
    snapshot = fake.snapshots[0]
    assert snapshot["label"] == "AI 提升机加线产能"
    assert snapshot["scenarioId"] == variant["scenarioId"]
    assert snapshot["runIds"] == [variant["runId"]]
    assert result["snapshot"]["snapshotId"] == snapshot["snapshotId"]

    # 种子：变体偏移 1009
    assert variant["seeds"] == [seed + 1009 for seed in primary["seeds"]]
    run_bodies = [r["body"] for r in fake.requests_for("POST", "/api/v1/sim-runs")]
    assert [b["seeds"] for b in run_bodies] == [primary["seeds"], variant["seeds"]]

    # 步骤与轨迹
    assert all(step["ok"] for step in result["steps"])
    assert_steps_well_formed(result["steps"])
    assert any(step["tool"] == "compare_runs" for step in result["steps"])
    assert any(step["tool"] == "create_snapshot" for step in result["steps"])
    assert any(step["tool"] == "trace_store" for step in result["steps"])
    trace_ref = result["traceRef"]
    assert trace_ref == f"data/orchestrator/runs/{result['runId']}.json"
    trace_file = orchestrator.store.trace_path(result["runId"])
    assert trace_file.is_file()
    persisted = json.loads(trace_file.read_text(encoding="utf-8"))
    assert persisted["runId"] == result["runId"]
    assert persisted["goal"] == result["goal"]
    assert persisted["steps"] == result["steps"]
    assert persisted["candidates"] == result["candidates"]
    assert persisted["recommended"] == result["recommended"]
    assert persisted["traceRef"] == trace_ref

    # 内存查询
    listed = orchestrator.list_runs()
    assert listed[0]["runId"] == result["runId"]
    assert listed[0]["recommendedScenarioId"] == variant["scenarioId"]
    assert listed[0]["candidateCount"] == 2
    assert listed[0]["validCandidateCount"] == 2
    record = orchestrator.get_run(result["runId"])
    assert record["steps"] == result["steps"]


def test_mock_provider_is_deterministic_across_runs(tmp_path):
    orchestrator, _fake = make_orchestrator(tmp_path)
    first = orchestrator.orchestrate("为检测线增加一个复检工位", variants=2, max_rounds=1)
    second = orchestrator.orchestrate("为检测线增加一个复检工位", variants=2, max_rounds=1)

    assert first["runId"] != second["runId"]
    assert [(c["name"], c["score"], c["rank"]) for c in first["candidates"]] == [
        (c["name"], c["score"], c["rank"]) for c in second["candidates"]
    ]
    assert [c["scenarioId"] for c in first["candidates"]] != [
        c["scenarioId"] for c in second["candidates"]
    ]
    assert first["recommended"]["score"] == second["recommended"]["score"]


def test_mock_patch_mode_applies_json_patch_to_base_scenario(tmp_path):
    base = load_example("scenario-machining.json")
    orchestrator, fake = make_orchestrator(tmp_path, initial_scenarios=[base])

    result = orchestrator.orchestrate(
        "降低换型时间", base_scenario_id="scn_machining_cell", variants=2, max_rounds=1
    )

    assert result["baseScenarioId"] == "scn_machining_cell"
    assert result["steps"][0]["tool"] == "get_scenario"
    assert result["steps"][0]["ok"] is True
    assert [c["valid"] for c in result["candidates"]] == [True, True]

    primary, variant = result["candidates"]
    assert primary["scenarioId"].startswith("scn_machining_cell-")
    assert variant["scenarioId"] == primary["scenarioId"] + "-v2"
    assert primary["seeds"] == [101, 102, 103]
    assert variant["seeds"] == [101 + 1009, 102 + 1009, 103 + 1009]

    stored_primary = fake.scenarios[primary["scenarioId"]]
    stored_variant = fake.scenarios[variant["scenarioId"]]
    assert stored_primary["name"] == "AI 方案：降低换型时间"
    assert stored_primary["description"].endswith("降低换型时间")
    assert stored_variant["name"] == "AI 变体 2：降低换型时间"
    # 结构保持不变，仅替换字段；变体额外缩放首个工位节拍
    base_station = base["zones"][0]["lines"][0]["stations"][0]
    assert stored_primary["zones"][0]["lines"][0]["stations"][0]["process"]["cycleTime"] == base_station["process"]["cycleTime"]
    assert stored_variant["zones"][0]["lines"][0]["stations"][0]["process"]["cycleTime"] != base_station["process"]["cycleTime"]
    for stored in (stored_primary, stored_variant):
        assert len(stored["zones"][0]["lines"][0]["stations"]) == len(base["zones"][0]["lines"][0]["stations"])
        assert [o["id"] for o in stored["orders"]] == [o["id"] for o in base["orders"]]
        assert stored["scenarioId"] != "scn_machining_cell"

    # 基础场景本身未被修改
    assert fake.scenarios["scn_machining_cell"]["name"] == base["name"]
    assert fake.scenarios["scn_machining_cell"]["description"] == base["description"]


# ---------------------------------------------------------------------------
# Repair loops
# ---------------------------------------------------------------------------


def test_schema_repair_loop_feeds_errors_back_and_fixes_candidate(tmp_path):
    broken = load_example()
    del broken["units"]
    broken["unexpectedField"] = True
    fixed = load_example("scenario-machining.json")
    llm = ScriptedLLM([{"scenario": broken}, {"scenario": fixed}])
    orchestrator, fake = make_orchestrator(tmp_path, llm=llm)

    result = orchestrator.orchestrate("生成一条机加线", variants=1, max_rounds=2)

    assert len(llm.calls) == 2, "1 次初始生成 + 1 次修复"
    feedback = user_text(llm.calls[1])
    assert "修复" in feedback
    assert "units" in feedback and "required property" in feedback
    assert "unexpectedField" in feedback
    assert "Additional properties" in feedback

    candidate = result["candidates"][0]
    assert candidate["valid"] is True
    assert candidate["scenarioId"].startswith("scn_machining_cell-")
    assert candidate["runId"] is not None
    stored_id = candidate["scenarioId"]
    assert set(fake.scenarios) == {stored_id}
    assert fake.scenarios[stored_id]["name"] == fixed["name"]
    # Schema 不通过时不应调用 sim 草稿校验；修复通过后才校验一次
    assert len(fake.draft_validation_calls()) == 1

    validation_steps = [s for s in result["steps"] if s["stepName"] == "validate_candidate_1"]
    assert [s["ok"] for s in validation_steps] == [False, True]
    assert "units" in validation_steps[0]["error"]
    assert any(s["tool"] == "llm.repair" and s["ok"] for s in result["steps"])


def test_repair_loop_stops_after_max_rounds_and_reports_invalid_candidate(tmp_path):
    broken = load_example()
    del broken["units"]
    broken_json = json.dumps({"scenario": broken}, ensure_ascii=False)
    llm = ScriptedLLM([broken_json] * 3)
    orchestrator, fake = make_orchestrator(tmp_path, llm=llm)

    result = orchestrator.orchestrate("生成方案", variants=1, max_rounds=2, save_snapshot=True)

    assert len(llm.calls) == 3  # 初始 1 次 + max_rounds=2 次修复
    candidate = result["candidates"][0]
    assert candidate["valid"] is False
    assert candidate["runId"] is None
    assert candidate["score"] is None and candidate["rank"] is None
    assert candidate["violations"] == []
    assert candidate["schemaErrors"], "应保留最终 Schema 错误"
    assert any("repair round" in note for note in candidate["notes"])
    assert fake.scenarios == {} and fake.runs == {} and fake.comparisons == []
    assert result["recommended"] is None
    assert result["recommendedScenarioId"] is None
    assert result["snapshot"] is None
    assert any(s["stepName"] == "create_snapshot" and s["ok"] is False for s in result["steps"])
    assert any(s["stepName"] == "score_candidates" and s["ok"] is False for s in result["steps"])
    assert orchestrator.store.trace_path(result["runId"]).is_file()


def test_sim_rule_validation_violations_are_fed_back_to_llm_once(tmp_path):
    first = load_example()
    first["name"] = "第一版方案"
    second = load_example()
    second["name"] = "修复后方案"
    llm = ScriptedLLM([{"scenario": first}, {"scenario": second}])

    def validator(scenario):
        if scenario.get("name") == "第一版方案":
            return {
                "valid": False,
                "violations": [
                    {
                        "code": "LAYOUT_FOOTPRINT_OVERLAP",
                        "severity": "error",
                        "entityIds": ["st_20", "st_30"],
                        "message": "Stations st_20 and st_30 footprints overlap.",
                        "fixHint": "Increase the spacing along X by at least 420 mm.",
                    }
                ],
            }
        return {"valid": True, "violations": []}

    orchestrator, fake = make_orchestrator(tmp_path, llm=llm, validator=validator)
    result = orchestrator.orchestrate("生成检测线", variants=1, max_rounds=2)

    assert len(llm.calls) == 2
    feedback = user_text(llm.calls[1])
    assert "LAYOUT_FOOTPRINT_OVERLAP" in feedback
    assert "Stations st_20 and st_30 footprints overlap." in feedback
    assert "Increase the spacing along X by at least 420 mm." in feedback
    assert "st_30" in feedback and "error" in feedback

    draft_calls = fake.draft_validation_calls()
    assert len(draft_calls) == 2
    assert draft_calls[0]["result"]["valid"] is False and draft_calls[1]["result"]["valid"] is True

    candidate = result["candidates"][0]
    assert candidate["valid"] is True
    assert candidate["runId"] is not None
    assert fake.scenarios[candidate["scenarioId"]]["name"] == "修复后方案"
    first_validation = [s for s in result["steps"] if s["stepName"] == "validate_candidate_1"][0]
    assert first_validation["ok"] is False
    assert "sim rule validation failed" in first_validation["error"]


def test_valid_candidate_with_warnings_is_accepted_without_repair(tmp_path):
    scenario = load_example()
    llm = ScriptedLLM([{"scenario": scenario}])

    def validator(_scenario):
        return {
            "valid": True,
            "violations": [
                {
                    "code": "CAPACITY_TIGHT",
                    "severity": "warning",
                    "message": "Utilization above 90%.",
                }
            ],
        }

    orchestrator, fake = make_orchestrator(tmp_path, llm=llm, validator=validator)
    result = orchestrator.orchestrate("生成检测线", variants=1, max_rounds=2)

    assert len(llm.calls) == 1
    candidate = result["candidates"][0]
    assert candidate["valid"] is True
    assert len(candidate["violations"]) == 1
    assert candidate["violations"][0]["code"] == "CAPACITY_TIGHT"
    assert any("warning: CAPACITY_TIGHT" in note for note in candidate["notes"])
    assert candidate["runId"] is not None


def test_variant_falls_back_to_primary_with_different_seeds(tmp_path):
    primary = load_example()
    primary["scenarioId"] = "scn_primary_test"
    primary["name"] = "主方案候选"
    primary["simulation"]["seeds"] = [1, 2, 3]
    invalid = {"schemaVersion": "1.0"}  # 缺少大量必填字段
    llm = ScriptedLLM(
        [{"scenario": primary}, {"scenario": invalid}, {"scenario": invalid}]
    )

    def kpi_fn(scenario, seeds):
        return {
            "throughput": 100 + (sum(seeds) % 500),
            "onTimeDeliveryRate": 0.9,
            "oee": 0.8 if "主方案候选" in str(scenario.get("name")) else 0.9,
        }

    orchestrator, fake = make_orchestrator(tmp_path, llm=llm, kpi_fn=kpi_fn)
    result = orchestrator.orchestrate("生成检测线", variants=2, max_rounds=1)

    assert len(llm.calls) == 3, "主候选 1 次 + 变体初始 1 次 + 变体修复 1 次（耗尽后回退）"
    first, second = result["candidates"]
    assert first["valid"] is True and first["fallback"] is False
    assert second["valid"] is True and second["fallback"] is True
    assert any("fallback" in note for note in second["notes"])
    assert second["runId"] is not None

    assert first["scenarioId"].startswith("scn_primary_test-")
    assert second["scenarioId"] == first["scenarioId"] + "-v2"
    assert fake.scenarios[second["scenarioId"]]["name"] == "主方案候选"
    assert first["seeds"] == [1, 2, 3]
    assert second["seeds"] == [1 + 1009, 2 + 1009, 3 + 1009]
    assert second["seeds"] != first["seeds"]

    run_bodies = [r["body"] for r in fake.requests_for("POST", "/api/v1/sim-runs")]
    assert [b["seeds"] for b in run_bodies] == [first["seeds"], second["seeds"]]
    assert any(s["stepName"] == "fallback_candidate_2" and s["ok"] for s in result["steps"])
    assert {c["rank"] for c in result["candidates"]} == {1, 2}


# ---------------------------------------------------------------------------
# Error propagation & inputs
# ---------------------------------------------------------------------------


def test_sim_unavailable_propagates_for_endpoint_503(tmp_path):
    orchestrator, fake = make_orchestrator(tmp_path, sim=FakeSim(down=True))
    with pytest.raises(SimUnavailable) as exc:
        orchestrator.orchestrate("生成检测线", variants=1)
    assert exc.value.status_code == 503
    assert fake.requests, "应先尝试调用 sim 并失败"


def test_missing_base_scenario_raises_sim_not_found(tmp_path):
    orchestrator, _fake = make_orchestrator(tmp_path)
    with pytest.raises(SimNotFound) as exc:
        orchestrator.orchestrate("在基础方案上修改", base_scenario_id="scn_missing", variants=1)
    assert exc.value.status_code == 404


def test_unavailable_llm_raises_before_touching_sim(tmp_path):
    llm = LLmService({"llm": {"provider": "none"}})
    orchestrator, fake = make_orchestrator(tmp_path, llm=llm)
    with pytest.raises(LLMUnavailable) as exc:
        orchestrator.orchestrate("生成检测线")
    assert exc.value.status_code == 503
    assert fake.requests == []


@pytest.mark.parametrize(
    "kwargs",
    [
        {"variants": 0},
        {"variants": 6},
        {"max_rounds": 0},
        {"max_rounds": 6},
        {"seeds": []},
        {"seeds": [-1]},
        {"seeds": [True]},
    ],
)
def test_invalid_orchestrate_arguments_raise_value_error(tmp_path, kwargs):
    orchestrator, fake = make_orchestrator(tmp_path)
    with pytest.raises(ValueError):
        orchestrator.orchestrate("生成检测线", **kwargs)
    assert fake.requests == []


def test_empty_goal_is_rejected(tmp_path):
    orchestrator, _fake = make_orchestrator(tmp_path)
    with pytest.raises(ValueError):
        orchestrator.orchestrate("   ")


def test_mock_generator_falls_back_to_embedded_template_when_examples_missing(tmp_path, monkeypatch):
    contracts = tmp_path / "contracts"
    (contracts / "schemas").mkdir(parents=True)
    shutil.copy(
        REPO_ROOT / "contracts" / "sim" / "schemas" / "scenario.v1.schema.json",
        contracts / "schemas" / "scenario.v1.schema.json",
    )
    gate = SchemaGate(contracts_dir=contracts)
    assert not (contracts / "examples").exists()
    orchestrator, fake = make_orchestrator(tmp_path, gate=gate)

    result = orchestrator.orchestrate("用内置模板生成", variants=2, max_rounds=1)

    assert [c["valid"] for c in result["candidates"]] == [True, True]
    stored_name = fake.scenarios[result["candidates"][0]["scenarioId"]]["name"]
    assert stored_name == "AI 方案：用内置模板生成"


def test_variant_tweak_helper_scales_all_distribution_kinds():
    samples = [
        {"dist": "constant", "value": 10},
        {"dist": "uniform", "min": 5, "max": 10},
        {"dist": "triangular", "min": 4, "mode": 5, "max": 7},
        {"dist": "normal", "mean": 12, "stdDev": 2, "min": 8, "max": 20},
        {"dist": "lognormal", "mu": 4.1, "sigma": 0.15},
        {"dist": "exponential", "mean": 20},
        {"dist": "empirical", "samples": [3, 4, 5]},
    ]
    gate = SchemaGate()
    for dist in samples:
        scenario = load_example()
        scenario["zones"][0]["lines"][0]["stations"][0]["process"]["cycleTime"] = dist
        assert gate.validate_scenario(scenario) == []
        tweaked = _tweak_scenario_for_variant(scenario, 2)
        assert gate.validate_scenario(tweaked) == []
        assert tweaked["zones"][0]["lines"][0]["stations"][0]["process"]["cycleTime"] != dist
        assert tweaked["scenarioId"].endswith("_v3")


# ---------------------------------------------------------------------------
# Tool registry
# ---------------------------------------------------------------------------


def test_tool_registry_definitions_and_names():
    fake = FakeSim()
    registry = OrchestratorToolRegistry(fake.make_client(), SchemaGate())
    names = [
        "get_scenario",
        "validate_scenario",
        "propose_scenario",
        "propose_patch",
        "run_simulation",
        "get_run_kpis",
        "compare_runs",
        "create_snapshot",
    ]
    definitions = registry.definitions()
    assert [d["function"]["name"] for d in definitions] == names
    assert registry.names() == names
    for definition in definitions:
        assert definition["type"] == "function"
        assert definition["function"]["description"]
        assert definition["function"]["parameters"]["type"] == "object"
        assert registry.has_tool(definition["function"]["name"])
    # 返回深拷贝，外部修改不影响注册表
    definitions[0]["function"]["name"] = "hacked"
    assert registry.definitions()[0]["function"]["name"] == "get_scenario"


def test_tool_registry_execute_handles_proposals_patches_and_unknown_tools():
    scenario = load_example()
    fake = FakeSim(initial_scenarios=[scenario])
    registry = OrchestratorToolRegistry(fake.make_client(), SchemaGate())

    unknown = registry.execute("create_scenario", {})
    assert unknown["success"] is False and unknown["errorType"] == "tool_not_found"
    with pytest.raises(ToolNotFound):
        registry.invoke("create_scenario", {})

    bad_scenario = {"schemaVersion": "1.0", "scenarioId": "bad id!"}
    proposed = registry.execute("propose_scenario", {"scenario": bad_scenario})
    assert proposed["success"] is True and proposed["valid"] is False
    assert proposed["schemaErrors"]

    ok_proposed = registry.execute("propose_scenario", {"scenario": scenario})
    assert ok_proposed["valid"] is True and ok_proposed["schemaErrors"] == []

    # disallowed op -> patchErrors
    bad_op = registry.execute(
        "propose_patch",
        {"base": scenario, "patch": [{"op": "move", "path": "/name", "from": "/description"}]},
    )
    assert bad_op["valid"] is False and bad_op["schemaErrors"] == []
    assert any("不允许的 op" in e for e in bad_op["patchErrors"])

    # unknown field via patch -> Schema rejects (additionalProperties=false)
    unknown_field = registry.execute(
        "propose_patch",
        {"base": scenario, "patch": [{"op": "add", "path": "/unknownField", "value": 1}]},
    )
    assert unknown_field["valid"] is False and unknown_field["patchErrors"] == []
    assert any("Additional properties" in e["message"] for e in unknown_field["schemaErrors"])
    assert unknown_field["patchedScenario"]["unknownField"] == 1

    # patch via scenarioId, resolved through sim
    from_id = registry.execute(
        "propose_patch",
        {"scenarioId": "scn_inspection_line", "patch": [{"op": "replace", "path": "/name", "value": "新名称"}]},
    )
    assert from_id["valid"] is True and from_id["patchedScenario"]["name"] == "新名称"

    # propose must never write to sim
    assert set(fake.scenarios) == {"scn_inspection_line"}


def test_tool_registry_execute_calls_sim_tools_and_normalizes_errors():
    scenario = load_example()
    fake = FakeSim(initial_scenarios=[scenario])
    with fake.make_client() as client:
        registry = OrchestratorToolRegistry(client, SchemaGate())

        got = registry.execute("get_scenario", {"scenarioId": "scn_inspection_line"})
        assert got["success"] is True and got["scenario"]["scenarioId"] == "scn_inspection_line"

        missing = registry.execute("get_scenario", {"scenarioId": "scn_missing"})
        assert missing["success"] is False and missing["errorType"] == "not_found"

        validated_draft = registry.execute("validate_scenario", {"scenario": scenario})
        assert validated_draft["valid"] is True and validated_draft["source"] == "draft"
        validated_patch = registry.execute(
            "validate_scenario",
            {"scenarioId": "scn_inspection_line", "patch": [{"op": "replace", "path": "/name", "value": "补丁名"}]},
        )
        assert validated_patch["valid"] is True and validated_patch["patchedScenario"]["name"] == "补丁名"
        validated_stored = registry.execute("validate_scenario", {"scenarioId": "scn_inspection_line"})
        assert validated_stored["valid"] is True and validated_stored["source"] == "stored"

        sim_run = registry.execute("run_simulation", {"scenarioId": "scn_inspection_line", "seeds": [3, 4]})
        assert sim_run["success"] is True and sim_run["runId"] == "run-0001"
        assert sim_run["kpis"]["throughput"] > 0
        run_id = sim_run["runId"]

        kpis = registry.execute("get_run_kpis", {"runId": run_id})
        assert kpis["success"] is True and kpis["kpis"] == sim_run["kpis"]

        run_two = registry.execute("run_simulation", {"scenarioId": "scn_inspection_line", "seeds": [5, 6]})
        compared = registry.execute("compare_runs", {"runIds": [run_id, run_two["runId"]]})
        assert compared["success"] is True and compared["comparison"]["runIds"] == [run_id, run_two["runId"]]

        snap = registry.execute(
            "create_snapshot",
            {"scenarioId": "scn_inspection_line", "label": "AI 检测线", "runIds": [run_id]},
        )
        assert snap["success"] is True and snap["snapshot"]["label"] == "AI 检测线"

        bad_args = registry.execute("run_simulation", {"scenarioId": "scn_inspection_line", "seeds": [-5]})
        assert bad_args["success"] is False and bad_args["errorType"] == "invalid_arguments"

    with FakeSim(down=True).make_client() as down_client:
        down_registry = OrchestratorToolRegistry(down_client, SchemaGate())
        unavailable = down_registry.execute("get_scenario", {"scenarioId": "scn_x"})
        assert unavailable["success"] is False and unavailable["errorType"] == "unavailable"
        with pytest.raises(SimUnavailable):
            down_registry.invoke("get_scenario", {"scenarioId": "scn_x"})


def test_llm_service_complete_forwards_temperature_and_max_tokens(monkeypatch):
    monkeypatch.setenv("LLM_PROVIDER", "openai")
    monkeypatch.setenv("OPENAI_API_KEY", "sk-test-key-1234567890")
    monkeypatch.setenv("OPENAI_BASE_URL", "http://llm.test/v1")
    service = LLmService({"llm": {}})
    captured = {}

    class FakeResponse:
        status_code = 200
        text = ""

        def json(self):
            return {
                "choices": [{"message": {"content": "{}"}}],
                "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2},
            }

    class FakeClient:
        def post(self, url, json=None, headers=None, timeout=None):
            captured.update(url=url, json=json, headers=headers)
            return FakeResponse()

    service.http_client = FakeClient()
    result = service._complete([{"role": "user", "content": "hi"}], temperature=0.2, max_tokens=3072)
    assert result["content"] == "{}"
    assert captured["url"] == "http://llm.test/v1/chat/completions"
    assert captured["json"]["temperature"] == 0.2
    assert captured["json"]["max_tokens"] == 3072

    # 默认参数保持既有对话行为
    service._complete([{"role": "user", "content": "hi"}])
    assert captured["json"]["temperature"] == 0.7
    assert captured["json"]["max_tokens"] == 1024


def test_invoke_unknown_tool_raises_and_missing_args_raise_value_error():
    fake = FakeSim()
    registry = OrchestratorToolRegistry(fake.make_client(), SchemaGate())
    with pytest.raises(ValueError):
        registry.invoke("get_scenario", {})
    with pytest.raises(ValueError):
        registry.invoke("compare_runs", {"runIds": []})


def test_run_store_lists_and_reads_persisted_trace_from_disk(tmp_path):
    orchestrator_a, _fake = make_orchestrator(tmp_path)
    result = orchestrator_a.orchestrate("持久化测试", variants=1, max_rounds=1)

    orchestrator_b, _fake_b = make_orchestrator(tmp_path)  # 新实例：内存为空，只能从磁盘读取
    assert orchestrator_b.get_run(result["runId"])["goal"] == "持久化测试"
    assert orchestrator_b.get_run(result["runId"])["candidates"] == result["candidates"]
    summaries = orchestrator_b.list_runs()
    assert summaries and summaries[0]["runId"] == result["runId"]
    assert orchestrator_b.get_run("orch-missing") is None
    assert orchestrator_b.get_run("../escape") is None


def test_orchestrator_handles_patch_rejected_from_llm_and_repairs(tmp_path):
    base = load_example()
    llm = ScriptedLLM(
        [
            {"patch": [{"op": "move", "path": "/name", "from": "/description"}]},
            {"patch": [{"op": "replace", "path": "/name", "value": "修复后的名字"}]},
        ]
    )
    orchestrator, fake = make_orchestrator(tmp_path, llm=llm, initial_scenarios=[base])
    result = orchestrator.orchestrate("改名字", base_scenario_id="scn_inspection_line", variants=1, max_rounds=1)

    assert len(llm.calls) == 2
    assert "不允许的 op" in user_text(llm.calls[1])
    candidate = result["candidates"][0]
    assert candidate["valid"] is True
    assert fake.scenarios[candidate["scenarioId"]]["name"] == "修复后的名字"
    failed_generation = [s for s in result["steps"] if s["stepName"] == "generate_candidate_1"][0]
    assert failed_generation["ok"] is False
    assert "不允许" in failed_generation["error"]


# ---------------------------------------------------------------------------
# 真实 sim 形状 + 审批
# ---------------------------------------------------------------------------


def test_real_sim_run_shape_scores_from_aggregate_and_compacts_candidate_kpis(tmp_path):
    def kpi_fn(scenario, seeds):
        is_variant = "_v2" in str(scenario.get("scenarioId") or "")
        return {
            "throughputUnits": 90.0 if is_variant else 80.0,
            "leadTimeAvgSec": 420.0 if is_variant else 505.0,
            "onTimeRate": 0.95 if is_variant else 0.92,
            "scrapUnits": 2.0 if is_variant else 4.0,
            "averageUtilization": 0.5,
        }

    fake = FakeSim(kpi_fn=kpi_fn, real_run_shape=True)
    orchestrator = ScenarioOrchestrator(
        llm=mock_llm(), sim=fake.make_client(), gate=SchemaGate(), data_dir=tmp_path / "data"
    )
    result = orchestrator.orchestrate("提升检测线产能", variants=2, max_rounds=1)

    primary, variant = result["candidates"]
    assert result["recommendedScenarioId"] == variant["scenarioId"]
    for candidate in (primary, variant):
        assert candidate["valid"] is True
        assert candidate["runId"] and candidate["runId"].startswith("run-")
        # 候选 KPI 是非空标量聚合；stations/warnings 明细不进候选 KPI 卡片
        assert candidate["kpis"]["throughputUnits"] in (80.0, 90.0)
        assert candidate["kpis"]["leadTimeAvgSec"] in (420.0, 505.0)
        assert "stations" not in candidate["kpis"]
        assert "warnings" not in candidate["kpis"]
        assert candidate["score"] > 0

    # OEE 由 fake aggregate 的 stations[].oee 均值 (0.65 + 0.75) / 2 = 0.70 推导；
    # 报废率由 scrapUnits / (throughputUnits + scrapUnits) 推导。
    expected_variant = round(
        100
        * (
            0.35 * 1.0
            + 0.25 * 0.95
            + 0.20 * 0.70
            + 0.10 * 1.0
            + 0.10 * (1.0 - 2.0 / 92.0)
        ),
        2,
    )
    expected_primary = round(
        100
        * (
            0.35 * (80.0 / 90.0)
            + 0.25 * 0.92
            + 0.20 * 0.70
            + 0.10 * (420.0 / 505.0)
            + 0.10 * (1.0 - 4.0 / 84.0)
        ),
        2,
    )
    assert variant["score"] == pytest.approx(expected_variant)
    assert primary["score"] == pytest.approx(expected_primary)
    assert variant["rank"] == 1 and primary["rank"] == 2
    assert result["recommended"]["scenarioId"] == variant["scenarioId"]
    assert result["recommended"]["kpis"] == variant["kpis"]
    assert all(step["ok"] for step in result["steps"])


def test_approve_run_persists_approval_fields_and_is_idempotent(tmp_path):
    orchestrator, _fake = make_orchestrator(tmp_path)
    result = orchestrator.orchestrate("审批测试", variants=1, max_rounds=1)
    run_id = result["runId"]

    assert result["approved"] is False
    assert result["approvedAt"] is None and result["approvedBy"] is None
    trace_path = orchestrator.store.trace_path(run_id)
    persisted_before = json.loads(trace_path.read_text(encoding="utf-8"))
    assert persisted_before["approved"] is False

    summary = orchestrator.approve_run(run_id, "alice")
    assert summary["runId"] == run_id
    assert summary["approved"] is True
    assert summary["approvedBy"] == "alice"
    assert summary["approvedAt"].endswith("Z")
    datetime.strptime(summary["approvedAt"], "%Y-%m-%dT%H:%M:%SZ")

    persisted = json.loads(trace_path.read_text(encoding="utf-8"))
    assert persisted["approved"] is True
    assert persisted["approvedBy"] == "alice"
    assert persisted["approvedAt"] == summary["approvedAt"]
    # 轨迹其余内容保持完整
    assert persisted["candidates"] == result["candidates"]
    assert persisted["steps"] == result["steps"]

    record = orchestrator.get_run(run_id)
    assert record["approved"] is True and record["approvedBy"] == "alice"
    listed = orchestrator.list_runs()
    assert listed[0]["approved"] is True and listed[0]["approvedAt"] == summary["approvedAt"]

    # 幂等：重复审批保留首次审批人与时间
    again = orchestrator.approve_run(run_id, "bob")
    assert again["approvedBy"] == "alice"
    assert again["approvedAt"] == summary["approvedAt"]

    # 新实例仅从磁盘读取时也能看到审批状态
    reloaded, _fake_b = make_orchestrator(tmp_path)
    assert reloaded.get_run(run_id)["approvedBy"] == "alice"

    # 未知 / 非法 runId
    assert orchestrator.approve_run("orch-missing", "alice") is None
    assert orchestrator.approve_run("../escape", "alice") is None

    # 空白审批人回落为 unknown（另一个运行的默认行为）
    second = orchestrator.orchestrate("第二个运行", variants=1, max_rounds=1)
    blank = orchestrator.approve_run(second["runId"], "   ")
    assert blank["approvedBy"] == "unknown"
