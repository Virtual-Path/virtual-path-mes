"""Contract tests for the Virtual Path Sim contracts synced into MES.

The single source of truth is `virtual-path-sim/contracts`. The copies under
`contracts/sim/` are consumed by MES (AI orchestrator / scenario workbench).
When the sibling repository is checked out next to this one, a drift test
asserts the copies are byte-identical to the source.
"""

import copy
import json
from pathlib import Path

import pytest
from jsonschema import Draft202012Validator, FormatChecker
from referencing import Registry, Resource
from referencing.jsonschema import DRAFT202012

ROOT = Path(__file__).resolve().parents[1] / "sim"
SCHEMA_DIR = ROOT / "schemas"
EXAMPLE_DIR = ROOT / "examples"
SIM_REPO_CONTRACTS = Path(__file__).resolve().parents[3] / "virtual-path-sim" / "contracts"

SCHEMA_ID_BASE = "https://virtual-path.github.io/virtual-path-sim/contracts/schemas/"
SCHEMA_FILES = [
    "scenario.v1.schema.json",
    "sim-event.v1.schema.json",
    "validation-result.v1.schema.json",
    "feasibility-report.v1.schema.json",
]
SCENARIO_EXAMPLES = [
    "scenario-inspection-line.json",
    "scenario-palletizing.json",
    "scenario-machining.json",
]


def load_json(path: Path):
    with path.open(encoding="utf-8") as handle:
        return json.load(handle)


def load_schemas():
    return {name: load_json(SCHEMA_DIR / name) for name in SCHEMA_FILES}


def build_validators():
    schemas = load_schemas()
    registry = Registry().with_resources(
        [
            (schema["$id"], Resource.from_contents(schema, default_specification=DRAFT202012))
            for schema in schemas.values()
        ]
    )
    return {
        name: Draft202012Validator(schema, registry=registry, format_checker=FormatChecker())
        for name, schema in schemas.items()
    }


def _set(target, path, value):
    node = target
    for key in path[:-1]:
        node = node[key]
    node[path[-1]] = value


def _delete(target, path):
    node = target
    for key in path[:-1]:
        node = node[key]
    del node[path[-1]]


@pytest.fixture(scope="module")
def validators():
    return build_validators()


@pytest.mark.skipif(
    not SIM_REPO_CONTRACTS.exists(),
    reason="virtual-path-sim sibling repository is not checked out",
)
def test_sim_contract_copies_match_source():
    copied = sorted(p.relative_to(ROOT) for p in ROOT.rglob("*") if p.is_file() and "tests" not in p.parts)
    assert copied, "no synced sim contract files found"
    for relative in copied:
        source = SIM_REPO_CONTRACTS / relative
        assert source.exists(), f"source file missing in virtual-path-sim: {relative}"
        assert (ROOT / relative).read_bytes() == source.read_bytes(), (
            f"synced copy differs from virtual-path-sim/contracts/{relative}; "
            "refresh the copy under virtual-path-mes/contracts/sim"
        )


def test_schemas_are_valid_draft_2020_12():
    for name, schema in load_schemas().items():
        Draft202012Validator.check_schema(schema)
        assert schema["$schema"] == "https://json-schema.org/draft/2020-12/schema"
        assert schema["$id"] == f"{SCHEMA_ID_BASE}{name}"


@pytest.mark.parametrize("name", SCENARIO_EXAMPLES)
def test_scenario_examples_are_valid(validators, name):
    validators["scenario.v1.schema.json"].validate(load_json(EXAMPLE_DIR / name))


def test_sim_event_log_example_is_valid(validators):
    raw = (EXAMPLE_DIR / "sim-events.ndjson").read_text(encoding="utf-8")
    events = [json.loads(line) for line in raw.splitlines() if line.strip()]
    assert events, "sim-events.ndjson must contain at least one event"

    times = [event["t"] for event in events]
    assert times == sorted(times), "simulation event timestamps must be non-decreasing"

    validator = validators["sim-event.v1.schema.json"]
    for event in events:
        validator.validate(event)


@pytest.mark.parametrize("name", ["validation-result.json", "validation-result-valid.json"])
def test_validation_result_examples_are_valid(validators, name):
    validators["validation-result.v1.schema.json"].validate(load_json(EXAMPLE_DIR / name))


def test_feasibility_report_example_is_valid(validators):
    validators["feasibility-report.v1.schema.json"].validate(
        load_json(EXAMPLE_DIR / "feasibility-report.json")
    )


SCENARIO_INVALID_CASES = [
    pytest.param(lambda s: _delete(s, ["units"]), id="missing-units"),
    pytest.param(lambda s: _set(s, ["units", "length"], "m"), id="wrong-length-unit"),
    pytest.param(lambda s: _set(s, ["units", "upAxis"], "Z"), id="wrong-up-axis"),
    pytest.param(lambda s: s.__setitem__("extra", True), id="unknown-top-level-field"),
    pytest.param(lambda s: _set(s, ["scenarioId"], "bad id!"), id="bad-scenario-id"),
    pytest.param(
        lambda s: _set(s, ["zones", 0, "lines", 0, "stations", 0, "modelId"], "eq.bad@1.2"),
        id="bad-model-id",
    ),
    pytest.param(
        lambda s: _set(
            s,
            ["zones", 0, "lines", 0, "stations", 0, "process", "cycleTime"],
            {"dist": "constant"},
        ),
        id="cycle-time-missing-value",
    ),
    pytest.param(
        lambda s: _set(
            s,
            ["zones", 0, "lines", 0, "stations", 0, "process", "cycleTime"],
            {"dist": "triangular", "min": 10, "mode": 15, "max": 30, "value": 1},
        ),
        id="cycle-time-extra-field",
    ),
    pytest.param(lambda s: _set(s, ["simulation", "seeds"], []), id="empty-seeds"),
    pytest.param(lambda s: _set(s, ["orders", 0, "qty"], 0), id="zero-quantity-order"),
    pytest.param(
        lambda s: _set(
            s, ["zones", 0, "lines", 0, "stations", 0, "process", "scrapRate"], 1.5
        ),
        id="scrap-rate-above-one",
    ),
]


@pytest.mark.parametrize("mutate", SCENARIO_INVALID_CASES)
def test_scenario_rejects_invalid_mutations(validators, mutate):
    scenario = load_json(EXAMPLE_DIR / "scenario-inspection-line.json")
    mutate(scenario)
    errors = list(validators["scenario.v1.schema.json"].iter_errors(scenario))
    assert errors, "expected a schema violation"


def test_validation_result_rejects_valid_true_with_error(validators):
    result = {
        "schemaVersion": "1.0",
        "valid": True,
        "violations": [{"code": "ANY_RULE", "severity": "error", "message": "boom"}],
    }
    errors = list(validators["validation-result.v1.schema.json"].iter_errors(result))
    assert errors, "valid=true must reject error-severity violations"


def test_validation_result_allows_warnings_when_valid(validators):
    result = {
        "schemaVersion": "1.0",
        "valid": True,
        "violations": [
            {"code": "CAPACITY_TIGHT", "severity": "warning", "message": "Utilization above 90%."}
        ],
    }
    validators["validation-result.v1.schema.json"].validate(result)


def test_sim_event_rejects_state_without_machine_state_type(validators):
    event = {"t": 1, "type": "machine.state", "entityId": "st_10", "entityType": "machine"}
    errors = list(validators["sim-event.v1.schema.json"].iter_errors(event))
    assert errors, "machine.state events must carry state"


FEASIBILITY_INVALID_CASES = [
    pytest.param(lambda r: r.__setitem__("detectionRate", 1.2), id="detection-rate-out-of-range"),
    pytest.param(lambda r: r.__setitem__("falsePositiveRate", -0.1), id="false-positive-negative"),
    pytest.param(lambda r: r.pop("algorithmProfile"), id="missing-algorithm-profile"),
    pytest.param(
        lambda r: r.__setitem__("generatedAt", "2026-12-25 08:00:00"), id="invalid-timestamp"
    ),
]


@pytest.mark.parametrize("mutate", FEASIBILITY_INVALID_CASES)
def test_feasibility_report_rejects_invalid_mutations(validators, mutate):
    report = copy.deepcopy(load_json(EXAMPLE_DIR / "feasibility-report.json"))
    mutate(report)
    errors = list(validators["feasibility-report.v1.schema.json"].iter_errors(report))
    assert errors, "expected a schema violation"
