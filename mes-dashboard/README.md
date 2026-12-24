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

## Related Tables

`dash_device_status` · `dash_production_stats` · `dash_oee_data` · `dash_alarm_event` · `bom` · `bom_item` · `material` · `inventory` · `inventory_transaction`

## Related Documentation

- [Database Design](../docs/DATABASE.md)
- [AI Assistant (device health/report interpretation tools)](../mes-ai-service/README.md)

*Last updated: 2026-12-22*

---

## Additional Capabilities

- **Production report drill-down**: `GET /dashboard/report/production?dimension=day|shift|workstation|workOrder|product`; shift grouping uses `mes_shift` ranges and product grouping uses product model/name.
- **BOM version comparison**: `GET /dashboard/bom/compare?leftId=&rightId=` returns material-level added/removed/changed/unchanged rows and summary counts.
- **Observability**: `/actuator/prometheus` exposed for internal scraping; Micrometer OpenTelemetry tracing bridge included.
