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

### Parameter Dispatch (`/dashboard/dispatch`)

- Scenario v1 → deterministic device commands: stations in scenario order get a 20-register holding block at `40001 + 20*i` (UInt16):
  `40001+20i` = `floor(mean(cycleTime) * 10)` (unit 0.1 s), `+1` = setup seconds, `+2` = scrap rate in basis points, `+10` = order quantity of orders whose product route visits the station.
  Cycle-time mean: constant=value, uniform=(min+max)/2, triangular=(min+mode+max)/3, normal=mean, lognormal=exp(mu+sigma²/2), exponential=mean, empirical=average of samples.
  Device id = first `device:<id>` station tag → `scenario.metadata.deviceId` → scenario id (fallback `line-mes-01`).
- Whitelist (`dispatch_whitelist`): exact addresses or trailing-wildcard prefixes (`holding:400*`, `holding:*`, `*`), optional data type (`*` = any), enabled flag. Enforced on create and again on dry-run; violations return HTTP 400 listing every `device address (type)` pair.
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
- `aiSuggestion`: when `AI_SERVICE_URL` is configured, calls `POST {AI_SERVICE_URL}/api/v1/predict/device/fault` with numeric facts and a short timeout (default 1500 ms); on any error, timeout or blank configuration it falls back to deterministic rule-based text. AI problems never fail the request.
- Notifications are pushed on the existing `/ws/dashboard` WebSocket as `{"type":"EXCEPTION","timestamp":...,"data":{...}}`. Every evaluate/escalate/resolve and rule change is audited (`EXCEPTION_*`).

Configuration: `AI_SERVICE_URL` / `mes.ai.url` (blank = rule-based suggestion only), `AI_TIMEOUT_MS` (default 1500 ms).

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
| WS | `/ws/dashboard?token=` | Real-time broadcast | JWT |
| POST/GET | `/dashboard/dispatch/batches` · `/dashboard/dispatch/batches/{id}` | Create (DRAFT) / list / detail dispatch batches | Read: `planning:view`; create: `planning:edit` |
| POST | `/dashboard/dispatch/batches/{id}/dry-run` · `/approve` · `/dispatch` · `/rollback` | Batch lifecycle transitions | `planning:edit` |
| GET/POST/PUT/PATCH/DELETE | `/dashboard/dispatch/whitelist*` | Writable-point whitelist CRUD + `PATCH /{id}/enabled?enabled=` | Read: `planning:view`; writes: `planning:edit` |
| GET/POST/PUT/DELETE | `/dashboard/exception-rules*` | Exception grading rules | Read: `device:view`; writes: `device:control` |
| POST | `/dashboard/exceptions/evaluate` | Evaluate facts → case + graded action + AI suggestion | `device:control` |
| GET | `/dashboard/exceptions` · `/exceptions/{id}` · `/exceptions/degraded` | Cases (`?status=&level=`), detail, degraded devices | `device:view` |
| POST | `/dashboard/exceptions/{id}/resolve` · `/escalate` | Case resolution / escalation | `device:control` |

## Related Tables

`dash_device_status` · `dash_production_stats` · `dash_oee_data` · `dash_alarm_event` · `bom` · `bom_item` · `material` · `inventory` · `inventory_transaction` · `dispatch_batch` · `dispatch_command` · `dispatch_whitelist` · `exception_rule` · `exception_case`

## Related Documentation

- [Database Design](../docs/DATABASE.md)
- [AI Assistant (device health/report interpretation tools)](../mes-ai-service/README.md)

*Last updated: 2026-12-22*

---

## Additional Capabilities

- **Production report drill-down**: `GET /dashboard/report/production?dimension=day|shift|workstation|workOrder|product`; shift grouping uses `mes_shift` ranges and product grouping uses product model/name.
- **BOM version comparison**: `GET /dashboard/bom/compare?leftId=&rightId=` returns material-level added/removed/changed/unchanged rows and summary counts.
- **Observability**: `/actuator/prometheus` exposed for internal scraping; Micrometer OpenTelemetry tracing bridge included.
