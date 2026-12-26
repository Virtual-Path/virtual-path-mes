**English** | [简体中文](README.zh-CN.md)

# mes-dashboard — Dashboard Service

Device monitoring, alarm management, BOM/material/inventory, WebSocket real-time push, OEE/trend statistics.

## Features

### Device Monitoring (`/dashboard`)

- Device CRUD / batch creation / start-stop control (Redis control commands with 5-minute TTL)
- Simulated data ingestion, full device query, real-time status (Kafka `mes-device-data` consumer automatically creates records; re-queries on unique key conflict)
- Device master data includes an access protocol field (`protocol`: `MQTT` / `MODBUS_TCP` / `OPC_UA` / `SECS_GEM` / `HTTP` / custom); the Kafka consumer maps gateway `dataType` values to protocol, and create/update APIs validate and normalize it
- OEE calculation (availability/performance/quality rates, null-value protection), trend statistics (days capped at 1–366)

### Alarm Management (`/alarm`)

- Alarm CRUD, acknowledge (ACK)/resolve (RESOLVE), query by status
- **Real data pipeline**: when a device enters ALARM status, an alarm is created automatically (tiered by temperature:
  >85 critical / >70 warning / otherwise info), and automatically resolved when it returns to normal (SYSTEM); on service startup a
  fallback scan backfills existing alarmed devices, without relying on manually seeded data

### BOM/Materials/Inventory (`/dashboard/bom` `/material` `/inventory`)

- BOM and line item CRUD, BOM validation (material existence + circular reference detection)
- Inventory adjustment: conditional update prevents concurrency issues (`quantity >= |delta|`), transaction trail recorded
- Inventory `available_quantity` is a database generated column (quantity - locked_quantity), read-only

### Real-time Push

- WebSocket `/ws/dashboard`: broadcasts device status every 5 seconds (handshake validates JWT via `?token=`)
- Accessed via the gateway route `/api/ws/**`

### Time-series Storage

- Device telemetry written to InfluxDB (graceful degradation when `INFLUXDB_TOKEN` is not configured), line protocol field escaping
- **Station cycle time ingestion**: when a `mes-device-data` Kafka telemetry record carries a cycle time, the consumer also writes `station_cycle_time,station_id=<stationId> cycle_time=<seconds>` to the `mes_metrics` bucket (`influxdb.bucket` / `influxdb.org`), feeding `/dashboard/sim-calibration` with real measured data. Telemetry contract: metric key `cycleTime` or `cycle_time` (seconds; positive finite number or numeric string) at the top level or inside `data` / `params`; station id from `stationId` / `station_id` (top level, then `data` / `params`) falling back to the message `deviceId` / `deviceCode`. Records without a cycle-time key are untouched; invalid / non-positive values are skipped with a debug log; cycle-time write failures never affect device status updates, `device_telemetry` writes or twin dispatch. Toggle with `mes.influx.cycle-time-enabled` (default `true`). Example message: `{"deviceId":"DEV-001","stationId":"st_20","status":"RUNNING","cycleTime":12.5,"data":{"temperature":48.0}}`

### Parameter Dispatch (`/dashboard/dispatch`)

- Scenario v1 → deterministic device commands: stations in scenario order get a 20-register holding block at `40001 + 20*i` (UInt16):
  `40001+20i` = `floor(mean(cycleTime) * 10)` (unit 0.1 s), `+1` = setup seconds, `+2` = scrap rate in basis points, `+10` = order quantity of orders whose product route visits the station.
  Cycle-time mean: constant=value, uniform=(min+max)/2, triangular=(min+mode+max)/3, normal=mean, lognormal=exp(mu+sigma²/2), exponential=mean, empirical=average of samples.
  Device id = first `device:<id>` station tag → `scenario.metadata.deviceId` → scenario id (fallback `line-mes-01`).
- Whitelist (`dispatch_whitelist`): exact addresses or trailing-wildcard prefixes (`holding:400*`, `holding:*`, `*`), optional data type (`*` = any), enabled flag. Enforced on create and again on dry-run; violations return HTTP 400 listing every `device address (type)` pair. `V29__dispatch_exceptions.sql` / `init.sql` seed enabled `holding:*` / `coil:*` demo rows for `line-mes-01` and `PLC-01` plus `holding:*` rows for the shipped reference scenario ids (`scn_inspection_line`, `scn_machining_cell`), which become the device id when a station has no `device:<id>` tag and the scenario sets no `metadata.deviceId`.
- Lifecycle: `DRAFT → DRY_RUN → APPROVED → DISPATCHING → COMPLETED | FAILED → ROLLED_BACK` (`ROLLED_BACK` is terminal; approve is also allowed straight from `DRAFT`; invalid transitions return 400).
  Approve requires `X-Approved-By` or an authenticated user. Dispatch is only allowed from `APPROVED`: each command is sent to the device gateway `POST {DEVICE_GATEWAY_URL}/api/commands` through the pluggable `DeviceCommandClient` with deterministic `dsp-<batchId>-<seq>` idempotency keys and `readBack=true`; the returned read-back value is compared numerically/string-wise with the target value and a mismatch fails the command. The batch is `COMPLETED` only when every command is `ACKED`, otherwise `FAILED`.
  Rollback rewrites previous values (or `0` when no previous value was captured) with `<key>-rb` keys; commands that were never `ACKED` are marked `ROLLED_BACK` without device contact; a failed rollback keeps the batch status and records per-command errors so it can be retried (already rolled back commands are skipped).
- Every transition is appended to the batch event log (`events_json`), the application log and `sys_audit_log` (`DISPATCH_BATCH_*`, `DISPATCH_WHITELIST_*`).

Configuration: `DEVICE_GATEWAY_URL` / `mes.device-gateway.command-url` (default `http://localhost:5000`), `DEVICE_GATEWAY_TIMEOUT_MS` (default 3000 ms).

### Exception Grading (`/dashboard/exception-rules`, `/dashboard/exceptions`)

- Rules (`exception_rule`) are ordered by priority descending (higher number wins; ties → lower id) and carry a predicate DSL condition, a level `AUTO_RESOLVE | DEGRADE | MANUAL` and action flags `{"notify":true,"markDegraded":true,"createMaintenanceProposal":false}`.
- Predicate DSL (pure, deterministic): fields of a JSON object are ANDed. `{"fact": value}` equality (case-insensitive strings, numeric-aware, booleans, arrays = IN); `{"factGt"|"factGte"|"factLt"|"factLte": number}` numeric comparison; `{"factNe": value}`; `{"factIn":[...]}`; `{"factContains":"text"}`; combinators `all` / `any` / `not`. Missing facts, empty or malformed conditions never match. Rules are validated on create/update.
- `POST /dashboard/exceptions/evaluate` selects the highest-priority enabled matching rule (otherwise fallback `MANUAL` with `ruleId = null`), creates an `exception_case` and executes the graded action:
  `AUTO_RESOLVE` → `AUTO_RESOLVED`, handled by `system`; `DEGRADE` → `DEGRADED`, device registered in the in-memory `DegradedStateRegistry` (unless `markDegraded:false`) and cleared when the case is resolved; `MANUAL` → stays `OPEN` and always pushes a WebSocket notification (notify defaults to true; `AUTO_RESOLVE`/`DEGRADE` notify only when `notify:true`).
- Case transitions: escalate `OPEN → ESCALATED` (pushes a WebSocket notification); resolve `OPEN | ESCALATED | DEGRADED → RESOLVED`; `AUTO_RESOLVED`/`RESOLVED` reject further transitions.
- **`createMaintenanceProposal` action**: when the matched rule sets `actionConfig.createMaintenanceProposal=true`, evaluate inserts a `PENDING` row into `ai_maintenance_proposal` (`V27`, source `exception`: title `异常分级维护建议: <case title>`, description starts with `source=exception` plus case/rule/level/facts, severity `DEGRADE→HIGH` / `MANUAL→MEDIUM` / `AUTO_RESOLVE→LOW`, `suggested_action` = `aiSuggestion`) for the case `deviceId` — unless an open (`PENDING`, not deleted) proposal already exists for that device, in which case the existing id is reused and nothing is inserted. The proposal id is returned as transient `maintenanceProposalId` on the case, appended to `exception_case.detail` (`maintenanceProposalId=<id>`), and recorded in the `EXCEPTION_EVALUATE` audit detail (`maintenanceProposalResult`: `CREATED` / `DUPLICATE` / `SKIPPED` / `FAILED` plus `maintenanceProposalId`). Approval into a maintenance work order stays in `mes-workorder` (`/workorder/maintenance-proposal`). Missing `deviceId` skips creation; mapper failures are logged and audited (`EXCEPTION_MAINTENANCE_PROPOSAL` `FAILURE`) without ever failing the evaluate request.
- `aiSuggestion`: when `AI_SERVICE_URL` is configured, calls `POST {AI_SERVICE_URL}/api/v1/predict/device/fault` with numeric facts and a short timeout (default 1500 ms); on any error, timeout or blank configuration it falls back to deterministic rule-based text. AI problems never fail the request.
- Notifications are pushed on the existing `/ws/dashboard` WebSocket as `{"type":"EXCEPTION","timestamp":...,"data":{...}}`. Every evaluate/escalate/resolve and rule change is audited (`EXCEPTION_*`).

Configuration: `AI_SERVICE_URL` / `mes.ai.url` (blank = rule-based suggestion only), `AI_TIMEOUT_MS` (default 1500 ms).

### Plant Twin Point Binding & Calibration (M5)

- **Point bindings** (`/dashboard/twin/bindings`): CRUD + dry-run `POST /test` mapping PLC/telemetry points (`holding:40001`, `db:1:0`, `mqtt:speed`, plain keys) to 3D twin model instances (`modelInstanceId`, `property`: `state` / `runState` / `speed` / `temperature` / `utilization` …) with a mapping spec (`scale`, `offset`, `enumMap` / `enumDefault`, `bitIndex`, `min` / `max`, `trueValue` / `falseValue`; `valueType`: `number` / `boolean` / `string` / `enum`). `deviceId="*"` matches any device. Read/test requires `planning:view`; writes require `planning:edit`
- **Runtime dispatcher**: the `mes-device-data` Kafka consumer keeps its device status / alarm / InfluxDB telemetry flow and additionally resolves enabled bindings from an in-memory snapshot (revision-invalidated on binding CRUD) → maps raw point values → broadcasts one batched `twin.point.update` message over `/ws/dashboard`: `{ type: "twin.point.update", deviceId, ts, updates: [{ modelInstanceId, property, value, deviceId, rawValue, ts }] }`. Binding/publish failures are isolated and never break telemetry ingestion; when no binding matches nothing is published
- **Cycle-time calibration** (`/dashboard/sim-calibration`): `POST /fit` reads measured station cycle times from InfluxDB (`station_cycle_time`, tag `station_id`, field `cycle_time` in seconds; optional `window` such as `60s` / `5m` averages per window bucket), computes count / mean / sample stdDev / min / max / p50 / p95 and suggests `empirical` (< 30 samples), `constant` (zero variance) or `normal`, and compares with the current sim scenario station `process.cycleTime` (tolerant when sim is unreachable). `POST /apply` requires `approved=true`, validates the Scenario v1 distribution, calls `GET`/`PUT /api/v1/scenarios/{id}` on sim (`SIM_SERVICE_URL` → `sim.base-url`, default `http://localhost:8090`) to replace the station's `process.cycleTime`, and records an audit line (`sim.calibration.apply`)

## Tech Stack

Spring Boot 3.3.13 · MyBatis-Plus · WebSocket · Kafka · InfluxDB 2.x · Knife4j

## Port

`8085`

## Core Endpoints

| Method | Path | Description | Permission |
|------|------|------|------|
| GET | `/dashboard/devices` | All device statuses | dashboard |
| POST | `/dashboard/device` | Create device | device:control |
| PUT | `/dashboard/device` | Update device | device:control |
| DELETE | `/dashboard/device/{code}` | Delete device | device:control |
| POST | `/dashboard/device/{id}/start` | Start device | device:control |
| POST | `/dashboard/device/simulate` | Simulate data | device:control |
| GET | `/dashboard/overview` | Overview statistics | dashboard |
| GET | `/dashboard/trend?days=7` | Trend data | dashboard |
| GET | `/dashboard/device/{code}/history` | Historical device telemetry | device:view |
| GET | `/dashboard/report/production` | Production report | report:view |
| GET/POST/DELETE | `/alarm*` | Alarm query/create/acknowledge/resolve | Read: device:view; writes: ADMIN/MANAGER |
| GET/POST/PUT/DELETE | `/dashboard/bom*` | BOM management | Read: basic:view; writes: ADMIN/MANAGER |
| GET/POST/PUT/DELETE | `/dashboard/material*` | Material management | Read: basic:view; writes: ADMIN/MANAGER |
| GET | `/dashboard/inventory/**` | Inventory overview/list/transactions | inventory:view |
| POST | `/dashboard/inventory` / `/dashboard/inventory/adjust` | Inventory create/adjustment | ADMIN/MANAGER (plus inventory:view) |
| GET/POST/PUT/DELETE | `/dashboard/production-line*` / `/dashboard/workstation*` | Production line / workstation master data | Read: basic:view; writes: ADMIN/MANAGER |
| POST/GET | `/dashboard/dispatch/batches` · `/dashboard/dispatch/batches/{id}` | Create (DRAFT) / list / detail dispatch batches | Read: `planning:view`; create: `planning:edit` |
| POST | `/dashboard/dispatch/batches/{id}/dry-run` · `/approve` · `/dispatch` · `/rollback` | Batch lifecycle transitions | `planning:edit` |
| GET/POST/PUT/PATCH/DELETE | `/dashboard/dispatch/whitelist*` | Writable-point whitelist CRUD + `PATCH /{id}/enabled?enabled=` | Read: `planning:view`; writes: `planning:edit` |
| GET/POST/PUT/DELETE | `/dashboard/exception-rules*` | Exception grading rules | Read: `device:view`; writes: `device:control` |
| POST | `/dashboard/exceptions/evaluate` | Evaluate facts → case + graded action + AI suggestion | `device:control` |
| GET | `/dashboard/exceptions` · `/exceptions/{id}` · `/exceptions/degraded` | Cases (`?status=&level=`), detail, degraded devices | `device:view` |
| POST | `/dashboard/exceptions/{id}/resolve` · `/escalate` | Case resolution / escalation | `device:control` |
| GET/POST/PUT/DELETE | `/dashboard/twin/bindings` / `/{id}` (+ `POST /dashboard/twin/bindings/test`) | Point → twin model bindings CRUD & dry-run mapping | Read/test: planning:view; writes: planning:edit |
| POST | `/dashboard/sim-calibration/fit` | Fit measured cycle times → suggested distribution vs current sim station cycleTime | planning:view |
| POST | `/dashboard/sim-calibration/apply` | Approved write-back of station cycleTime to sim + audit record | planning:edit |
| WS | `/ws/dashboard?token=` | Real-time broadcast (legacy 5s `{overview, devices}` + batched `twin.point.update`) | JWT |

## Related Tables

`dash_device_status` · `dash_production_stats` · `dash_oee_data` · `dash_alarm_event` · `bom` · `bom_item` · `material` · `inventory` · `inventory_transaction` · `dispatch_batch` · `dispatch_command` · `dispatch_whitelist` · `exception_rule` · `exception_case` · `ai_maintenance_proposal` · `twin_point_binding`

## Related Documentation

- [Database Design](../docs/DATABASE.md)
- [AI Assistant (device health/report interpretation tools)](../mes-ai-service/README.md)

*Last updated: 2026-12-25*

---

## Additional Capabilities

- **Production report drill-down**: `GET /dashboard/report/production?dimension=day|shift|workstation|workOrder|product`; shift grouping uses `mes_shift` ranges and product grouping uses product model/name.
- **BOM version comparison**: `GET /dashboard/bom/compare?leftId=&rightId=` returns material-level added/removed/changed/unchanged rows and summary counts.
- **Observability**: `/actuator/prometheus` exposed for internal scraping; Micrometer OpenTelemetry tracing bridge included.
- **M5 configuration**: `SIM_SERVICE_URL` (or `sim.base-url`; Docker dev: `http://mes-sim:8090`) and optional `sim.connect-timeout-ms` / `sim.read-timeout-ms`; calibration reads `INFLUXDB_URL` / `INFLUXDB_TOKEN` / `INFLUXDB_ORG` / `INFLUXDB_BUCKET` (gracefully disabled when InfluxDB is not configured); telemetry cycle-time writes are controlled by `mes.influx.cycle-time-enabled` (default `true`).
- **M5 telemetry source**: measured cycle times are read from measurement `station_cycle_time`, tag `station_id`, field `cycle_time` (seconds, non-negative). Calibration `from`/`to` accept ISO-8601 instants, offset datetimes, UTC local datetimes, date-only values (whole day for `to`) and epoch milliseconds. The `mes-device-data` Kafka consumer populates this measurement from telemetry records carrying `cycleTime` / `cycle_time` (see Time-series Storage above).
