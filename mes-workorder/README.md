**English** | [简体中文](README.zh-CN.md)

# mes-workorder — Work Order & Scheduling Service

Full work order lifecycle management + APS advanced scheduling (production planning board).

## Features

### Work Order Management (`/workorder`)

- Work order CRUD: create (parameter validation), details, paginated query (status/keyword)
- Status transitions: issue (ISSUED) → start production (IN_PRODUCTION) → complete (COMPLETED) → close (CLOSED)
- Work reporting: `SubmitReportDTO` parameter validation, atomic accumulation of `completed_quantity` (parameterized `{0}` SQL to prevent concurrency races)
- Soft delete + work order number generation `WOyyyyMMddHHmmssNNNN`

### Production Planning Board (`/workorder/planning`)

- Gantt board: device/operation-level tasks + time windows + frozen/released markers
- Automatic scheduling (APS): priority + due date + operation splitting + load balancing + working calendar (mes_shift/mes_work_calendar)
- Drag-and-drop scheduling: change device/change time/resize, with conflict detection (overlap detection + freeze blocking)
- Undo stack: isolated per user (`ConcurrentHashMap<userId, Deque>`, up to 20 steps)
- Freeze/unfreeze, release, change log

## Tech Stack

Spring Boot 3.3.13 · MyBatis-Plus · Druid · Redis · Knife4j

## Port

`8082`

## Core Endpoints

| Method | Path | Description | Permission |
|------|------|------|------|
| GET | `/workorder/page` | Paginated query (size ≤ 100) | workorder:view |
| GET | `/workorder/{id}` | Work order details | workorder:view |
| POST | `/workorder` | Create work order | workorder:create |
| PUT | `/workorder/{id}` | Update work order | workorder:edit |
| POST | `/workorder/{id}/issue` | Issue | workorder:edit |
| POST | `/workorder/{id}/start` | Start production | workorder:edit |
| POST | `/workorder/{id}/report` | Submit work report | workorder:edit |
| DELETE | `/workorder/{id}` | Delete | workorder:delete |
| GET | `/workorder/planning/board` | Planning board data | Bearer |
| POST | `/workorder/planning/auto-plan` | Automatic scheduling | planning:edit |
| POST | `/workorder/planning/move` | Drag adjustment | planning:edit |
| POST | `/workorder/planning/undo` | Undo | planning:edit |
| POST | `/workorder/planning/freeze` | Freeze | planning:edit |
| POST | `/workorder/planning/release` | Release schedule | planning:edit |

## Related Tables

`wo_work_order` · `wo_work_report` · `wo_schedule` · `wo_schedule_log` · `mes_shift` · `mes_work_calendar`

## Related Documentation

- [Database Design](../docs/DATABASE.md)
- [Frontend Pages](../mes-frontend/README.md)

*Last updated: 2026-08-15*
