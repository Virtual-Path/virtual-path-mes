**English** | [简体中文](README.zh-CN.md)

# Integration Contracts

Cross-language JSON Schema contracts and examples for Virtual Path MES integrations. See the [Integration Architecture](../docs/INTEGRATION_ARCHITECTURE.md) for the full design and versioning policy.

## Contents

| Path | Description |
| --- | --- |
| `schemas/event-envelope.schema.json` | Canonical event envelope (Draft 2020-12) |
| `schemas/device-telemetry-payload.schema.json` | Telemetry payload for `device.telemetry` events |
| `schemas/device-status-payload.schema.json` | Status payload for `device.status` events |
| `examples/device-telemetry.json` | Valid telemetry event example |
| `examples/device-status.json` | Valid status event example |
| `tests/test_contracts.py` | Schema and example contract tests |

### Virtual Path Sim contract copies

Copies of the `virtual-path-sim` contract schemas and fixtures consumed by MES (AI orchestrator and scenario workbench) live under `sim/`:

| Path | Description |
| --- | --- |
| `sim/schemas/scenario.v1.schema.json` | Whole-plant scenario v1 (zones → lines → stations, products, orders, shifts, aisles, connections, simulation) |
| `sim/schemas/sim-event.v1.schema.json` | Simulation event log line (NDJSON) |
| `sim/schemas/validation-result.v1.schema.json` | Deterministic rule validation result |
| `sim/schemas/feasibility-report.v1.schema.json` | Vision quality feasibility report |
| `sim/examples/` | Example scenarios, event log, validation results and feasibility report |
| `tests/test_sim_contracts.py` | Contract tests for the synced copies plus a drift check against the sibling `virtual-path-sim` repository |

The single source of truth is `virtual-path-sim/contracts` — refresh these copies from there instead of editing them in place.

## Envelope Fields

| Field | Required | Description |
| --- | --- | --- |
| `eventId` | yes | Unique event identifier (UUID recommended) |
| `eventType` | yes | Dot-separated domain action, e.g. `device.telemetry`, `workorder.updated` |
| `schemaVersion` | yes | Major payload schema version (integer >= 1) |
| `occurredAt` | yes | UTC ISO-8601 timestamp |
| `source` | yes | Producer metadata: `system` (required), optional `protocol`, `siteId`, `deviceId`, `connectorId` |
| `correlationId` | optional | Trace identifier propagated across HTTP, Kafka and logs |
| `idempotencyKey` | yes | Deterministic key for consumer-side deduplication |
| `payload` | yes | Event payload validated against the registered payload schema |

Known event types are validated against their payload schemas (`device.telemetry`, `device.status`); new event types must add a payload schema and contract test before use.

## Versioning Rules

- Additive changes (new optional fields) may stay in the same major `schemaVersion`.
- Removing fields, changing types/units/enums or changing semantics requires a new `schemaVersion` and a dual-publish migration window.
- `protocol` uses the same normalized codes as `dash_device_status.protocol` (`MQTT`, `MODBUS_TCP`, `OPC_UA`, `SECS_GEM`, `HTTP`, custom `A-Z0-9_`).
- Consumers must ignore unknown payload fields gracefully unless the schema explicitly sets `additionalProperties: false`.

## Validation

Install the test dependency and run:

```bash
pip install jsonschema==4.26.0
python -m pytest contracts/tests -q
```

The test suite validates the Draft 2020-12 schemas, both example files and negative cases (missing fields, invalid event types/timestamps, out-of-range metrics, invalid status enums and unknown envelope fields).

## Adding a New Contract

1. Add a payload schema under `schemas/` with a stable `$id` (`https://virtual-path.github.io/virtual-path-mes/schemas/<name>.schema.json`).
2. Wire the new `eventType` conditional branch into `schemas/event-envelope.schema.json`.
3. Add at least one valid example under `examples/` and positive/negative tests in `tests/test_contracts.py`.
4. Update this README pair and the Integration Architecture document.
