**English** | [简体中文](README.zh-CN.md)

# mes-workorder — Work Order & Scheduling Service

Full work order lifecycle management + APS advanced scheduling (production planning board).

## Features

### Work Order Management (`/workorder`)

- Work order CRUD: create (parameter validation; auto-numbered or manually entered unique order number), details, paginated query (status/keyword)
- Status transitions: issue (ISSUED) → start production (IN_PRODUCTION) → complete (COMPLETED) → close (CLOSED)
- Work reporting: `SubmitReportDTO` parameter validation; configurable approval flow keeps reports `PENDING` until approved/rejected (rejections store a reason), and `completed_quantity` is accumulated atomically only for approved reports (parameterized `{0}` SQL prevents concurrency races); reaching the planned quantity auto-completes the work order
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
| GET | `/workorder/{id}/reports` | Work reports of a work order | workorder:view |
| POST | `/workorder` | Create work order | workorder:create |
| PUT | `/workorder/{id}` | Update work order | workorder:edit |
| POST | `/workorder/{id}/issue` | Issue | workorder:edit |
| POST | `/workorder/{id}/start` | Start production | workorder:edit |
| POST | `/workorder/{id}/complete` | Complete | workorder:edit |
| POST | `/workorder/{id}/close` | Close | workorder:edit |
| POST | `/workorder/report` | Submit work report | workorder:edit |
| GET | `/workorder/report/pending` | Pending report approval queue | workorder:view |
| POST | `/workorder/report/{id}/approve` | Approve work report | workorder:edit |
| POST | `/workorder/report/{id}/reject` | Reject work report (optional `remark`) | workorder:edit |
| DELETE | `/workorder/{id}` | Delete | workorder:delete |
| GET | `/workorder/planning/board` | Planning board data | planning:view |
| POST | `/workorder/planning/save-order` | Save manual drag order | planning:edit |
| POST | `/workorder/planning/auto-plan` | Automatic scheduling | planning:edit |
| POST | `/workorder/planning/move` | Drag adjustment | planning:edit |
| POST | `/workorder/planning/unassign` | Unassign schedule | planning:edit |
| POST | `/workorder/planning/undo` | Undo | planning:edit |
| POST | `/workorder/planning/freeze` | Freeze | planning:edit |
| POST | `/workorder/planning/unfreeze` | Unfreeze | planning:edit |
| POST | `/workorder/planning/release` | Release schedule | planning:edit |
| DELETE | `/workorder/planning/logs` | Clear change logs | planning:edit |
| GET | `/workorder/{id}/materials` | BOM requirements, issued/returned and remaining quantities | workorder:view |
| POST | `/workorder/{id}/materials/issue` | Issue materials (deduct stock) | workorder:edit |
| POST | `/workorder/{id}/materials/return` | Return materials (restore stock) | workorder:edit |
| GET | `/workorder/shift/list` | Shift list | basic:view |
| POST/PUT/DELETE | `/workorder/shift*` | Shift CRUD | ADMIN/MANAGER |
| GET | `/workorder/calendar/list` | Work calendar list | basic:view |
| POST/PUT/DELETE | `/workorder/calendar*` | Work calendar CRUD | ADMIN/MANAGER |

## Related Tables

`wo_work_order` · `wo_work_report` · `wo_schedule` · `wo_schedule_log` · `mes_shift` · `mes_work_calendar`

## Related Documentation

- [Database Design](../docs/DATABASE.md)
- [Frontend Pages](../mes-frontend/README.md)

*Last updated: 2026-12-22*

---

## Additional Capabilities

- **Batch actions**: `POST /workorder/batch` with `{ids, action}` where action is `ISSUE`, `START`, `COMPLETE` or `CLOSE`; returns success/failed counts and per-id errors.
- **Predictive maintenance proposals**: `/workorder/maintenance-proposal` list/create/approve/reject; approving automatically creates a maintenance work order and links `work_order_id` (`ai_maintenance_proposal`, `V27`).
- **Outbox events**: work order create/issue/start/complete/close and report submission publish canonical events via `OutboxService` for webhook delivery.
- **Audit**: maintenance proposal create/approve/reject actions are written to `sys_audit_log`.
