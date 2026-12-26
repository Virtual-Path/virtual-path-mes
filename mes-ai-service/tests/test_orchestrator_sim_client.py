"""SimClient 测试：路径/方法映射、响应规范化、错误映射与运行轮询。"""
import json

import httpx
import pytest

from src.orchestrator.errors import (
    SimNotFound,
    SimRequestError,
    SimUnavailable,
    SimValidationFailed,
)
from src.orchestrator.sim_client import SimClient
from tests.orchestrator_fakes import FakeSim, load_example


def test_env_base_url_and_timeout_defaults(monkeypatch):
    monkeypatch.setenv("SIM_SERVICE_URL", "http://sim.example:9999/")
    client = SimClient()
    try:
        assert client.base_url == "http://sim.example:9999"
    finally:
        client.close()
    monkeypatch.setenv("SIM_SERVICE_URL", "  ")
    client = SimClient()
    try:
        assert client.base_url == "http://localhost:8090"
    finally:
        client.close()


def test_scenario_crud_and_health_roundtrip_with_fake_sim():
    scenario = load_example("scenario-machining.json")
    fake = FakeSim(initial_scenarios=[scenario])
    with fake.make_client() as client:
        health = client.health()
        assert health["status"] == "UP"

        summaries = client.list_scenarios()
        assert [s["scenarioId"] for s in summaries] == ["scn_machining_cell"]

        fetched = client.get_scenario("scn_machining_cell")
        assert fetched["name"] == scenario["name"]

        created_payload = load_example()
        created_payload["scenarioId"] = "scn_created_1"
        created = client.create_scenario(created_payload)
        assert created["scenarioId"] == "scn_created_1"
        assert "scn_created_1" in fake.scenarios

        updated_payload = dict(created, name="改名后的检测线")
        updated = client.update_scenario("scn_created_1", updated_payload)
        assert updated["name"] == "改名后的检测线"
        assert fake.scenarios["scn_created_1"]["name"] == "改名后的检测线"

    paths = [(r["method"], r["path"]) for r in fake.requests]
    assert ("GET", "/api/v1/health") in paths
    assert ("GET", "/api/v1/scenarios") in paths
    assert ("GET", "/api/v1/scenarios/scn_machining_cell") in paths
    assert ("POST", "/api/v1/scenarios") in paths
    assert ("PUT", "/api/v1/scenarios/scn_created_1") in paths


def test_validate_draft_and_stored_handle_rule_violations():
    scenario = load_example()
    scenario["scenarioId"] = "scn_invalid_rules"
    scenario["name"] = "bad layout"

    def validator(candidate):
        if candidate.get("name") == "bad layout":
            return {
                "valid": False,
                "violations": [
                    {
                        "code": "LAYOUT_FOOTPRINT_OVERLAP",
                        "severity": "error",
                        "entityIds": ["st_20", "st_30"],
                        "message": "Stations overlap.",
                        "fixHint": "Increase spacing.",
                    }
                ],
            }
        return {"valid": True, "violations": []}

    fake = FakeSim(initial_scenarios=[scenario], validator=validator)
    with fake.make_client() as client:
        with pytest.raises(SimValidationFailed) as exc:
            client.validate_draft(scenario)
        assert exc.value.status_code == 422
        assert exc.value.violations[0]["code"] == "LAYOUT_FOOTPRINT_OVERLAP"
        assert exc.value.result["valid"] is False

        # raise_on_invalid=False 返回原始 ValidationResult（供工具/修复循环使用）
        result = client.validate_draft(scenario, raise_on_invalid=False)
        assert result["valid"] is False
        assert result["violations"][0]["fixHint"] == "Increase spacing."

        good = dict(scenario, name="good layout")
        assert client.validate_draft(good)["valid"] is True
        assert client.validate_stored("scn_invalid_rules", raise_on_invalid=False)["valid"] is False
        with pytest.raises(SimValidationFailed):
            client.validate_stored("scn_invalid_rules")

    assert [c["kind"] for c in fake.validation_calls] == ["draft", "draft", "draft", "stored", "stored"]


def test_http_400_validation_failure_maps_to_sim_validation_failed():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            400,
            json={
                "error": "VALIDATION_FAILED",
                "message": "Scenario payload violates the Scenario v1 schema constraints.",
                "details": ["units.length: must be mm", "scenarioId: pattern mismatch"],
            },
        )

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    with pytest.raises(SimValidationFailed) as exc:
        client.validate_draft({"anything": True})
    assert exc.value.status_code == 422
    assert exc.value.upstream_status == 400
    messages = [v["message"] for v in exc.value.violations]
    assert "units.length: must be mm" in messages
    assert "scenarioId: pattern mismatch" in messages


def test_http_404_maps_to_sim_not_found():
    fake = FakeSim()
    with fake.make_client() as client:
        with pytest.raises(SimNotFound) as exc:
            client.get_scenario("scn_missing")
        assert exc.value.status_code == 404
        assert "scn_missing" in str(exc.value)

        with pytest.raises(SimNotFound):
            client.run_simulation("scn_missing")

        with pytest.raises(SimNotFound):
            client.get_run("run-missing")


def test_http_409_maps_to_sim_request_error():
    scenario = load_example()
    fake = FakeSim(initial_scenarios=[scenario])
    with fake.make_client() as client:
        with pytest.raises(SimRequestError) as exc:
            client.create_scenario(scenario)
    assert exc.value.status_code == 502
    assert exc.value.upstream_status == 409


@pytest.mark.parametrize(
    "outcome",
    [
        httpx.Response(500, json={"error": "INTERNAL_ERROR", "message": "Unexpected server error."}),
        httpx.Response(503, text="service unavailable"),
        httpx.Response(200, text="<html>not json</html>"),
    ],
)
def test_5xx_and_non_json_map_to_sim_unavailable(outcome):
    def handler(request: httpx.Request) -> httpx.Response:
        return outcome

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    with pytest.raises(SimUnavailable) as exc:
        client.health()
    assert exc.value.status_code == 503


@pytest.mark.parametrize(
    "error_factory",
    [
        lambda request: httpx.ConnectError("connection refused", request=request),
        lambda request: httpx.ReadTimeout("timed out", request=request),
        lambda request: httpx.RemoteProtocolError("broken pipe", request=request),
    ],
)
def test_transport_errors_map_to_sim_unavailable(error_factory):
    def handler(request: httpx.Request) -> httpx.Response:
        raise error_factory(request)

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    with pytest.raises(SimUnavailable) as exc:
        client.health()
    assert exc.value.status_code == 503
    assert "仿真服务" in str(exc.value)


def test_run_simulation_returns_immediate_kpis_without_polling():
    scenario = load_example()
    fake = FakeSim(initial_scenarios=[scenario])
    with fake.make_client() as client:
        run = client.run_simulation("scn_inspection_line", seeds=[7, 8], detail="full")
        assert run["runId"] == "run-0001"
        assert run["status"] == "COMPLETED"
        assert "throughput" in run["kpis"]
        # 已有 KPI，不应再轮询 GET /sim-runs/{runId}
        assert not any(r["method"] == "GET" and r["path"].startswith("/api/v1/sim-runs/") for r in fake.requests)

    submitted = fake.requests_for("POST", "/api/v1/sim-runs")[0]["body"]
    assert submitted == {"scenarioId": "scn_inspection_line", "seeds": [7, 8], "detail": "full"}


def test_run_simulation_polls_until_terminal_and_kpis_present():
    calls = {"post": 0, "get": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        if request.method == "POST" and request.url.path == "/api/v1/sim-runs":
            calls["post"] += 1
            return httpx.Response(202, json={"runId": "run-async-1", "status": "QUEUED"})
        if request.method == "GET" and request.url.path == "/api/v1/sim-runs/run-async-1":
            calls["get"] += 1
            if calls["get"] == 1:
                return httpx.Response(200, json={"runId": "run-async-1", "status": "RUNNING"})
            return httpx.Response(
                200,
                json={"data": {"runId": "run-async-1", "status": "COMPLETED", "kpis": {"throughput": 42.5}}},
            )
        return httpx.Response(404, json={"error": "NOT_FOUND", "message": "nope"})

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    run = client.run_simulation("scn_x", poll_interval=0, timeout=2.0)
    assert run["runId"] == "run-async-1"
    assert run["status"] == "COMPLETED"
    assert run["kpis"] == {"throughput": 42.5}
    assert calls == {"post": 1, "get": 2}


def test_run_simulation_without_wait_returns_submission():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(202, json={"id": "run-77", "state": "RUNNING"})

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    run = client.run_simulation("scn_x", wait=False)
    assert run["runId"] == "run-77"
    assert run["status"] == "RUNNING"
    assert run["kpis"] == {}


def test_get_run_normalizes_wrapped_payload_and_result_kpis():
    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(
            200,
            json={"data": {"runId": "run-9", "status": "COMPLETED"}, "result": {"kpis": {"oee": 0.8}}},
        )

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    run = client.get_run("run-9")
    assert run["runId"] == "run-9"
    assert run["status"] == "COMPLETED"
    assert run["kpis"] == {"oee": 0.8}


def test_compare_runs_and_snapshots_use_contract_paths_and_bodies():
    scenario = load_example()
    fake = FakeSim(initial_scenarios=[scenario])
    with fake.make_client() as client:
        run_a = client.run_simulation("scn_inspection_line", seeds=[1])
        run_b = client.run_simulation("scn_inspection_line", seeds=[2])
        comparison = client.compare_runs([run_a["runId"], run_b["runId"]])
        assert comparison["runIds"] == [run_a["runId"], run_b["runId"]]
        assert len(fake.comparisons) == 1

        snapshot = client.create_snapshot("scn_inspection_line", "AI 检测线", [run_a["runId"]])
        assert snapshot["scenarioId"] == "scn_inspection_line"
        assert snapshot["label"] == "AI 检测线"
        assert snapshot["runIds"] == [run_a["runId"]]
        assert client.list_snapshots("scn_inspection_line")[0]["snapshotId"] == snapshot["snapshotId"]

    comparison_body = fake.requests_for("POST", "/api/v1/comparisons")[0]["body"]
    assert comparison_body == {"runIds": [run_a["runId"], run_b["runId"]]}
    snapshot_body = fake.requests_for("POST", "/api/v1/scenarios/scn_inspection_line/snapshots")[0]["body"]
    assert snapshot_body == {"label": "AI 检测线", "runIds": [run_a["runId"]]}


def test_run_simulation_times_out_polling_and_flags_result():
    def handler(request: httpx.Request) -> httpx.Response:
        if request.method == "POST":
            return httpx.Response(202, json={"runId": "run-slow", "status": "RUNNING"})
        return httpx.Response(200, json={"runId": "run-slow", "status": "RUNNING"})

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    run = client.run_simulation("scn_x", poll_interval=0, timeout=0.0)
    assert run.get("pollTimedOut") is True
    assert run["status"] == "RUNNING"


def real_sim_run_record(run_id: str = "run_0123456789abcdef") -> dict:
    """真实 virtual-path-sim SimRunRecord 形状：kpis 为逐种子列表，aggregate 为标量聚合。"""
    return {
        "runId": run_id,
        "scenarioId": "scn_inspection_line",
        "status": "COMPLETED",
        "createdAt": "2026-12-25T14:00:00.000Z",
        "detail": "standard",
        "seeds": [101, 102],
        "kpis": [
            {
                "scenarioId": "scn_inspection_line",
                "seed": 101,
                "detail": "standard",
                "horizonSec": 28800.0,
                "warmupSec": 1800.0,
                "throughputUnits": 40,
                "leadTimeAvgSec": 492.6,
                "leadTimeP95Sec": 905.0,
                "onTimeRate": 1.0,
                "ordersCompleted": 1,
                "ordersOnTime": 1,
                "scrapUnits": 0,
                "averageUtilization": 0.02,
                "maximumUtilization": 0.034,
                "stations": [{"stationId": "st_10", "utilization": 0.1, "oee": 0.1}],
                "bottlenecks": [],
                "warnings": [],
                "eventCount": 3217,
            },
            {
                "scenarioId": "scn_inspection_line",
                "seed": 102,
                "detail": "standard",
                "horizonSec": 28800.0,
                "warmupSec": 1800.0,
                "throughputUnits": 42,
                "leadTimeAvgSec": 480.0,
                "leadTimeP95Sec": 880.0,
                "onTimeRate": 1.0,
                "ordersCompleted": 1,
                "ordersOnTime": 1,
                "scrapUnits": 1,
                "averageUtilization": 0.021,
                "maximumUtilization": 0.035,
                "stations": [{"stationId": "st_10", "utilization": 0.11, "oee": 0.11}],
                "bottlenecks": [],
                "warnings": [],
                "eventCount": 3211,
            },
        ],
        "aggregate": {
            "seedCount": 2,
            "throughputUnits": 41.0,
            "leadTimeAvgSec": 486.3,
            "leadTimeP95Sec": 892.5,
            "onTimeRate": 1.0,
            "ordersCompleted": 1.0,
            "ordersOnTime": 1.0,
            "scrapUnits": 0.5,
            "averageUtilization": 0.0205,
            "maximumUtilization": 0.0345,
            "stations": [{"stationId": "st_10", "utilization": 0.105, "oee": 0.105}],
            "warnings": [],
        },
        "eventLogRefs": [
            {
                "seed": 101,
                "events": 3217,
                "file": "events-101.ndjson",
                "href": f"/api/v1/sim-runs/{run_id}/events?seed=101",
            },
            {
                "seed": 102,
                "events": 3211,
                "file": "events-102.ndjson",
                "href": f"/api/v1/sim-runs/{run_id}/events?seed=102",
            },
        ],
    }


def test_real_sim_run_record_uses_aggregate_as_kpi_bag():
    record = real_sim_run_record()
    calls = []

    def handler(request: httpx.Request) -> httpx.Response:
        calls.append((request.method, request.url.path))
        if request.method == "POST" and request.url.path == "/api/v1/sim-runs":
            return httpx.Response(201, json=record)
        if request.method == "GET" and request.url.path == f"/api/v1/sim-runs/{record['runId']}":
            return httpx.Response(200, json=record)
        return httpx.Response(404, json={"error": "NOT_FOUND", "message": "nope"})

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    run = client.run_simulation("scn_inspection_line", seeds=[101, 102])
    assert run["runId"] == record["runId"]
    assert run["status"] == "COMPLETED"
    # kpis 列表是逐种子明细，不能当成 KPI 字典；编排器使用 aggregate
    assert run["kpis"] == record["aggregate"]
    assert run["kpis"]["throughputUnits"] == 41.0
    assert run["aggregate"]["stations"][0]["oee"] == 0.105
    # 状态 COMPLETED 且已有聚合 KPI：无需轮询
    assert calls == [("POST", "/api/v1/sim-runs")]

    fetched = client.get_run(record["runId"])
    assert fetched["kpis"] == record["aggregate"]
    assert fetched["seeds"] == [101, 102]


def test_get_run_without_aggregate_does_not_treat_per_seed_list_as_kpis():
    record = {
        "runId": "run_list_only",
        "status": "RUNNING",
        "kpis": [{"scenarioId": "scn_x", "seed": 1, "throughputUnits": 10}],
    }

    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(200, json=record)

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    run = client.get_run("run_list_only")
    assert run["kpis"] == {}


def test_http_422_scenario_invalid_extracts_nested_validation_violations():
    payload = {
        "error": "SCENARIO_INVALID",
        "message": "Scenario failed deterministic rule validation.",
        "details": ["ROUTE_UNKNOWN_STATION: Product p_A route references unknown station 'st_missing'."],
        "validation": {
            "schemaVersion": "1.0",
            "scenarioId": "scn_bad",
            "valid": False,
            "violations": [
                {
                    "code": "ROUTE_UNKNOWN_STATION",
                    "severity": "error",
                    "entityIds": ["p_A", "st_missing"],
                    "message": "Product p_A route references unknown station 'st_missing' at position 1.",
                    "fixHint": "Use an existing station id in the route of product p_A or add station st_missing to a line.",
                }
            ],
            "summary": {"errors": 1, "warnings": 0, "infos": 0},
        },
    }

    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(422, json=payload)

    client = SimClient(base_url="http://sim.test", transport=httpx.MockTransport(handler))
    with pytest.raises(SimValidationFailed) as exc:
        client.create_scenario({"scenarioId": "scn_bad"})
    assert exc.value.status_code == 422
    assert exc.value.upstream_status == 422
    assert [v["code"] for v in exc.value.violations] == ["ROUTE_UNKNOWN_STATION"]
    assert exc.value.violations[0]["entityIds"] == ["p_A", "st_missing"]
    assert exc.value.violations[0]["fixHint"].startswith("Use an existing station id")
    assert exc.value.result is None
