import copy
import json
from pathlib import Path

import pytest
from jsonschema import Draft202012Validator, FormatChecker
from referencing import Registry, Resource
from referencing.jsonschema import DRAFT202012

ROOT = Path(__file__).resolve().parents[1]
SCHEMA_DIR = ROOT / "schemas"
EXAMPLE_DIR = ROOT / "examples"

SCHEMA_FILES = [
    "event-envelope.schema.json",
    "device-telemetry-payload.schema.json",
    "device-status-payload.schema.json",
]


def load_json(path: Path):
    with path.open(encoding="utf-8") as handle:
        return json.load(handle)


def build_validator():
    schemas = {name: load_json(SCHEMA_DIR / name) for name in SCHEMA_FILES}
    registry = Registry().with_resources(
        [
            (schema["$id"], Resource.from_contents(schema, default_specification=DRAFT202012))
            for schema in schemas.values()
        ]
    )
    return Draft202012Validator(
        schemas["event-envelope.schema.json"],
        registry=registry,
        format_checker=FormatChecker(),
    )


@pytest.fixture(scope="module")
def validator():
    return build_validator()


@pytest.fixture(scope="module")
def telemetry_example():
    return load_json(EXAMPLE_DIR / "device-telemetry.json")


@pytest.fixture(scope="module")
def status_example():
    return load_json(EXAMPLE_DIR / "device-status.json")


def test_schemas_are_valid_draft_2020_12():
    for name in SCHEMA_FILES:
        schema = load_json(SCHEMA_DIR / name)
        Draft202012Validator.check_schema(schema)


def test_examples_are_valid(validator, telemetry_example, status_example):
    validator.validate(telemetry_example)
    validator.validate(status_example)


def test_unknown_business_event_allows_generic_payload(validator):
    event = {
        "eventId": "evt-1",
        "eventType": "workorder.updated",
        "schemaVersion": 1,
        "occurredAt": "2026-12-22T08:00:00Z",
        "source": {"system": "erp-connector"},
        "idempotencyKey": "WO-100|2026-12-22T08:00:00Z",
        "payload": {"orderNo": "WO-100", "status": "RELEASED"},
    }
    validator.validate(event)


@pytest.mark.parametrize(
    ("field", "value"),
    [
        ("eventId", ""),
        ("eventType", "DeviceTelemetry"),
        ("eventType", "telemetry"),
        ("schemaVersion", 0),
        ("schemaVersion", "1"),
        ("occurredAt", "2026-12-22 08:00:00"),
        ("idempotencyKey", ""),
        ("correlationId", ""),
        ("source", {}),
        ("source", {"system": "mes-device-gateway", "protocol": "modbus-tcp"}),
    ],
)
def test_envelope_rejects_invalid_fields(validator, telemetry_example, field, value):
    event = copy.deepcopy(telemetry_example)
    event[field] = value
    errors = list(validator.iter_errors(event))
    assert errors, f"expected validation error for {field}={value!r}"


def test_envelope_rejects_unknown_top_level_field(validator, telemetry_example):
    event = copy.deepcopy(telemetry_example)
    event["unknownField"] = True
    assert list(validator.iter_errors(event))


def test_telemetry_payload_rejects_invalid_metrics(validator, telemetry_example):
    for payload in (
        {},
        {"temperature": "hot"},
        {"temperature": -101},
        {"temperature": 501},
        {"speed": -1},
        {"pressure": -0.1},
        {"power": -1},
    ):
        event = copy.deepcopy(telemetry_example)
        event["payload"] = payload
        assert list(validator.iter_errors(event)), f"expected validation error for payload {payload!r}"


def test_telemetry_payload_allows_additional_primitive_metrics(validator, telemetry_example):
    event = copy.deepcopy(telemetry_example)
    event["payload"] = {"temperature": 45.6, "vibration": 0.12, "mode": "AUTO", "running": 1}
    validator.validate(event)


def test_status_payload_rejects_invalid_status_and_fields(validator, status_example):
    bad_status = copy.deepcopy(status_example)
    bad_status["payload"]["status"] = "RUNNING"
    assert list(validator.iter_errors(bad_status))

    extra_field = copy.deepcopy(status_example)
    extra_field["payload"]["unexpected"] = True
    assert list(validator.iter_errors(extra_field))

    bad_time = copy.deepcopy(status_example)
    bad_time["payload"]["heartbeatTime"] = "not-a-timestamp"
    assert list(validator.iter_errors(bad_time))


def test_example_files_are_listed_in_contract_readme():
    readme = (ROOT / "README.md").read_text(encoding="utf-8")
    for name in (
        "schemas/event-envelope.schema.json",
        "schemas/device-telemetry-payload.schema.json",
        "schemas/device-status-payload.schema.json",
        "examples/device-telemetry.json",
        "examples/device-status.json",
        "tests/test_contracts.py",
    ):
        assert name in readme
