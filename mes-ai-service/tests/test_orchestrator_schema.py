"""Schema 闸门 + JSON Patch 应用测试（Scenario v1）。"""
import copy
import json
import shutil

import pytest

from src.orchestrator.errors import PatchRejected, SchemaContractError
from src.orchestrator.orchestrator import _FALLBACK_TEMPLATE
from src.orchestrator.schema_gate import (
    REPO_ROOT,
    SchemaGate,
    apply_json_patch,
    format_schema_errors,
    resolve_contracts_dir,
    validate_patch_ops,
)
from tests.orchestrator_fakes import EXAMPLES_DIR, load_example


@pytest.fixture(scope="module")
def gate():
    return SchemaGate()


@pytest.fixture(autouse=True)
def _clear_contracts_env(monkeypatch):
    monkeypatch.delenv("SIM_CONTRACTS_DIR", raising=False)


@pytest.mark.parametrize(
    "name",
    ["scenario-inspection-line.json", "scenario-palletizing.json", "scenario-machining.json"],
)
def test_contract_examples_pass_schema_gate(gate, name):
    scenario = json.loads((EXAMPLES_DIR / name).read_text(encoding="utf-8"))
    assert gate.validate_scenario(scenario) == []
    assert gate.is_valid(scenario) is True


def test_default_contracts_dir_is_derived_from_file_location():
    assert resolve_contracts_dir() == REPO_ROOT / "contracts" / "sim"
    assert SchemaGate().schema_path == REPO_ROOT / "contracts" / "sim" / "schemas" / "scenario.v1.schema.json"


def test_sim_contracts_dir_env_override(tmp_path, monkeypatch):
    target = tmp_path / "custom_contracts"
    (target / "schemas").mkdir(parents=True)
    shutil.copy(REPO_ROOT / "contracts" / "sim" / "schemas" / "scenario.v1.schema.json", target / "schemas")
    monkeypatch.setenv("SIM_CONTRACTS_DIR", str(target))

    custom = SchemaGate()
    assert custom.contracts_dir == target
    assert custom.schema_path == target / "schemas" / "scenario.v1.schema.json"
    assert custom.validate_scenario(load_example()) == []


def test_missing_contracts_dir_raises_clear_error(tmp_path, monkeypatch):
    monkeypatch.setenv("SIM_CONTRACTS_DIR", str(tmp_path / "nope"))
    with pytest.raises(SchemaContractError) as exc:
        SchemaGate()
    assert "Scenario v1 Schema" in str(exc.value)


@pytest.mark.parametrize(
    "mutate, expected_path_fragment",
    [
        (lambda s: s.pop("units"), "units"),
        (lambda s: s.__setitem__("unexpected", True), "Additional properties"),
        (lambda s: s["units"].__setitem__("length", "m"), "units.length"),
        (lambda s: s.__setitem__("scenarioId", "bad id!"), "scenarioId"),
        (lambda s: s["simulation"].__setitem__("seeds", []), "simulation.seeds"),
        (
            lambda s: s["zones"][0]["lines"][0]["stations"][0]["process"].__setitem__(
                "cycleTime", {"dist": "constant"}
            ),
            "cycleTime",
        ),
    ],
)
def test_schema_gate_rejects_invalid_candidates(gate, mutate, expected_path_fragment):
    scenario = load_example()
    mutate(scenario)
    errors = gate.validate_scenario(scenario)
    assert errors, "expected schema violations"
    blob = json.dumps(errors, ensure_ascii=False)
    assert expected_path_fragment in blob or any(
        expected_path_fragment in e["path"] or expected_path_fragment in e["message"] for e in errors
    )
    assert gate.is_valid(scenario) is False
    formatted = format_schema_errors(errors)
    assert formatted.startswith("- ")


def test_non_object_candidates_are_rejected(gate):
    for candidate in ([], "scenario", 42, None):
        errors = gate.validate_scenario(candidate)
        assert errors and errors[0]["path"] == "$"


def test_fallback_mock_template_is_schema_valid(gate):
    assert gate.validate_scenario(_FALLBACK_TEMPLATE) == []


# ---------------- JSON Patch ----------------


def test_apply_patch_add_replace_remove_without_mutating_base(gate):
    base = load_example()
    original = copy.deepcopy(base)
    patch = [
        {"op": "replace", "path": "/name", "value": "升级后的检测线"},
        {"op": "replace", "path": "/description", "value": "AI 生成的描述"},
        {"op": "add", "path": "/simulation/seeds/-", "value": 4},
        {"op": "remove", "path": "/orders/1"},
        {"op": "add", "path": "/zones/0/lines/0/stations/0/tags", "value": ["vision", "quality-gate"]},
    ]

    patched = gate.apply_patch(base, patch)

    assert base == original, "apply_patch 不得修改 base"
    assert patched["name"] == "升级后的检测线"
    assert patched["simulation"]["seeds"] == [1, 2, 3, 4]
    assert len(patched["orders"]) == 1
    assert patched["orders"][0]["id"] == "wo_001"
    assert patched["zones"][0]["lines"][0]["stations"][0]["tags"] == ["vision", "quality-gate"]
    assert gate.validate_scenario(patched) == []


def test_patch_inserts_into_array_with_index():
    patched = gate_apply(
        {"items": ["a", "c"], "meta": {"~key/with~escape": 1}},
        [{"op": "add", "path": "/items/1", "value": "b"}],
    )
    assert patched["items"] == ["a", "b", "c"]

    patched = gate_apply(
        {"meta": {"~key/with~escape": 1}},
        [
            {"op": "replace", "path": "/meta/~0key~1with~0escape", "value": 2},
            {"op": "add", "path": "/meta/new~1slash", "value": True},
        ],
    )
    assert patched["meta"]["~key/with~escape"] == 2
    assert patched["meta"]["new/slash"] is True


def gate_apply(base, patch):
    return apply_json_patch(base, patch)


def test_patch_unknown_field_is_rejected_by_schema_gate(gate):
    base = load_example()
    patched, schema_errors, patch_errors = gate.validate_patch(
        base, [{"op": "add", "path": "/evilField", "value": "x"}]
    )
    assert patch_errors == []
    assert patched is not None and patched["evilField"] == "x"
    assert schema_errors, "Schema additionalProperties=false 必须拒绝未知字段"
    assert any("Additional properties" in e["message"] for e in schema_errors)


def test_patch_removing_required_field_fails_schema_gate(gate):
    base = load_example()
    patched, schema_errors, patch_errors = gate.validate_patch(base, [{"op": "remove", "path": "/units"}])
    assert patch_errors == []
    assert patched is not None and "units" not in patched
    assert schema_errors
    assert any("units" in e["message"] or "required" in e["message"].lower() for e in schema_errors)


@pytest.mark.parametrize("op", ["move", "copy", "test"])
def test_patch_disallowed_ops_are_rejected(gate, op):
    base = load_example()
    patch = [{"op": op, "path": "/name", "value": "x", "from": "/description"}]
    assert validate_patch_ops(patch)
    with pytest.raises(PatchRejected) as exc:
        gate.apply_patch(base, patch)
    assert any("不允许的 op" in err for err in exc.value.errors)

    patched, schema_errors, patch_errors = gate.validate_patch(base, patch)
    assert patched is None and schema_errors == []
    assert any("不允许的 op" in err for err in patch_errors)


@pytest.mark.parametrize(
    "patch, expected_fragment",
    [
        ("not-a-list", "操作数组"),
        ([], "不能为空"),
        (["string-op"], "必须是对象"),
        ([{"op": "replace", "path": "/name"}], "缺少 value"),
        ([{"op": "add", "path": "/x", "value": 1, "from": "/y"}], "不允许的字段"),
        ([{"op": "replace", "path": "name", "value": "x"}], "JSON Pointer"),
        ([{"op": "replace", "path": "", "value": {}}], "JSON Pointer"),
        ([{"op": "replace", "path": "/missing", "value": "x"}], "不存在"),
        ([{"op": "remove", "path": "/missing"}], "不存在"),
        ([{"op": "replace", "path": "/orders/99/qty", "value": 1}], "越界"),
        ([{"op": "add", "path": "/orders/abc/qty", "value": 1}], "下标非法"),
        ([{"op": "replace", "path": "/a~2b", "value": 1}], "转义非法"),
        ([{"op": "add", "path": "/name/child", "value": "x"}], "无法在 str 上应用"),
        ([{"op": "replace", "path": "/name/child", "value": "x"}], "无法在 str 上应用"),
    ],
)
def test_invalid_patch_structures_and_paths_are_rejected(gate, patch, expected_fragment):
    base = load_example()
    patched, schema_errors, patch_errors = gate.validate_patch(base, patch)
    assert patched is None and schema_errors == []
    assert patch_errors
    assert any(expected_fragment in err for err in patch_errors), patch_errors

    with pytest.raises(PatchRejected) as exc:
        gate.apply_patch(base, patch)
    assert any(expected_fragment in err for err in exc.value.errors), exc.value.errors
    assert base == load_example(), "失败的 patch 不得修改 base"


def test_patch_array_delete_and_append_on_plain_document():
    doc = {"list": [1, 2, 3]}
    assert apply_json_patch(doc, [{"op": "remove", "path": "/list/1"}]) == {"list": [1, 3]}
    assert apply_json_patch(doc, [{"op": "replace", "path": "/list/2", "value": 9}]) == {"list": [1, 2, 9]}
    assert apply_json_patch(doc, [{"op": "add", "path": "/list/-", "value": 4}]) == {"list": [1, 2, 3, 4]}
    assert doc == {"list": [1, 2, 3]}, "apply_json_patch 不得修改输入"
