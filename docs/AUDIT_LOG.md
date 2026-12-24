**English** | [简体中文](AUDIT_LOG.zh-CN.md)

# Structured Audit Log

Virtual Path MES records security-sensitive operations in the append-only `sys_audit_log` table (`#102`) and emits matching structured `AUDIT` logger lines.

## Schema and retention

| Field | Description |
| --- | --- |
| `id` | Auto-increment primary key |
| `actor_user_id` / `actor_name` / `actor_type` | Actor identity; `actor_type` is `USER`, `API_TOKEN`, `SYSTEM` or `ANONYMOUS` |
| `action` | Dot-separated action code, for example `auth.login`, `api_token.create`, `webhook.delivery.replay` |
| `resource_type` / `resource_id` | Target resource and identifier |
| `result` | `SUCCESS`, `FAILURE`, `DENIED` or `PENDING` |
| `correlation_id` / `ip_address` | Optional correlation identifier and source IP |
| `detail` | Sanitized JSON metadata; secrets, passwords and raw tokens are never recorded |
| `create_time` | Event timestamp |

Rows are append-only through the application (no update/delete endpoints). Retention defaults to 180 days (`mes.audit.retention-days`); a scheduled job (`AuditRetentionJob`) removes rows older than the window daily at 03:15 (`mes.audit.retention-cron`). Set `retention-days=0` to disable automatic purge.

## Actions recorded

- Authentication: `auth.login` (password / OIDC success, failure and denial reasons), `auth.logout`, `auth.password.change`.
- Admin user management: `user.create`, `user.update`, `user.delete`, `user.role.assign`, `user.permissions.update`.
- API tokens: `api_token.create`, `api_token.revoke`, `api_token.use` (Java services) and structured AI usage logs.
- Audit and webhooks: `webhook.subscription.create/update/delete/rotate_secret`, `webhook.delivery.replay`, `webhook.test.enqueue`.
- Predictive maintenance: `maintenance.proposal.create/approve/reject`.
- AI service: `ai.write.request` / `ai.write.execute` (human-confirmed write tools), `ai.kb.ingest`, `ai.kb.delete`.

## Query and export API

Administrator JWT required (`ADMIN` + `user:manage`).

| Method | Path | Description |
| --- | --- | --- |
| GET | `/api/auth/audit-log/page` | Paginated query with filters `action`, `actorUserId`, `actorType`, `resourceType`, `resourceId`, `result`, `startTime`, `endTime`, `keyword`, `current`, `size` |
| GET | `/api/auth/audit-log/export` | Export matching rows as UTF-8 CSV (max 5000 rows); spreadsheet formula injection is neutralized |

Times in query parameters use ISO local date-time format (`2026-12-24T00:00:00`).

## Admin UI

Administrators can open **System -> Audit Logs** (`/audit-log`): filters by action, actor, actor type, result and time range; view sanitized JSON details; export CSV. The page is read-only and never exposes secret values.

## Verification steps

1. Log in, create/revoke an API token, edit a user permission override, replay a webhook delivery.
2. Confirm corresponding rows in `sys_audit_log` and the `AUDIT` logger output.
3. Confirm failed database audit inserts do not break the business request (warning logged instead).
4. Run `GET /api/auth/audit-log/export` and verify the CSV opens safely in a spreadsheet.
