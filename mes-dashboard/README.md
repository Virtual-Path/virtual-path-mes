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
| GET/POST/PUT/DELETE | `/dashboard/twin/bindings` / `/{id}` (+ `POST /dashboard/twin/bindings/test`) | Point → twin model bindings CRUD & dry-run mapping | Read/test: planning:view; writes: planning:edit |
| POST | `/dashboard/sim-calibration/fit` | Fit measured cycle times → suggested distribution vs current sim station cycleTime | planning:view |
| POST | `/dashboard/sim-calibration/apply` | Approved write-back of station cycleTime to sim + audit record | planning:edit |
| WS | `/ws/dashboard?token=` | Real-time broadcast (legacy 5s `{overview, devices}` + batched `twin.point.update`) | JWT |

## Related Tables

`dash_device_status` · `dash_production_stats` · `dash_oee_data` · `dash_alarm_event` · `bom` · `bom_item` · `material` · `inventory` · `inventory_transaction` · `twin_point_binding`

## Related Documentation

- [Database Design](../docs/DATABASE.md)
- [AI Assistant (device health/report interpretation tools)](../mes-ai-service/README.md)

*Last updated: 2026-12-25*

---

## Additional Capabilities

- **Production report drill-down**: `GET /dashboard/report/production?dimension=day|shift|workstation|workOrder|product`; shift grouping uses `mes_shift` ranges and product grouping uses product model/name.
- **BOM version comparison**: `GET /dashboard/bom/compare?leftId=&rightId=` returns material-level added/removed/changed/unchanged rows and summary counts.
- **Observability**: `/actuator/prometheus` exposed for internal scraping; Micrometer OpenTelemetry tracing bridge included.
- **M5 configuration**: `SIM_SERVICE_URL` (or `sim.base-url`; Docker dev: `http://mes-sim:8090`) and optional `sim.connect-timeout-ms` / `sim.read-timeout-ms`; calibration reads `INFLUXDB_URL` / `INFLUXDB_TOKEN` / `INFLUXDB_ORG` / `INFLUXDB_BUCKET` (gracefully disabled when InfluxDB is not configured).
- **M5 telemetry source**: measured cycle times are read from measurement `station_cycle_time`, tag `station_id`, field `cycle_time` (seconds, non-negative). Calibration `from`/`to` accept ISO-8601 instants, offset datetimes, UTC local datetimes, date-only values (whole day for `to`) and epoch milliseconds.
