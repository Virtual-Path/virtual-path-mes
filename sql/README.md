**English** | [简体中文](README.zh-CN.md)

# SQL Scripts

## File List

| File | Purpose |
|------|------|
| `init.sql` | **Authoritative schema + base data**. For a fresh deployment, only this file needs to be imported |
| `V2__add_delete_fields.sql` | Add the `deleted_time` / `deleted_by` columns |
| `V3__init_quality.sql` | Sample data for the quality module (table-creation responsibility has been consolidated into `init.sql`) |
| `V4__permission_enhance.sql` | Permission enhancements: `sys_user.role_id`, `sort` columns |
| `V5__alarm_event.sql` | Alarm event table `dash_alarm_event` |
| `V5_5__fix_unique_constraint.sql` | Change unique keys to `(col, deleted)` composite keys |
| `V6__bom_inventory.sql` | Material / BOM / inventory tables |
| `V6_1__seed_data.sql` | Sample data for materials and BOMs (resolves foreign keys by business unique keys, does not hardcode auto-increment IDs) |
| `V7__ai_chat_history.sql` | AI conversation tables |
| `V8__ai_analysis_history.sql` | AI analysis history table |
| `V9__schema_fix.sql` | User profile fields and `uk_username` rebuild |
| `V10__planning_board.sql` | Scheduling board: `sort_order` column and initial ordering |
| `V10_1__planning_board_demo.sql` | Scheduling board sample data (`schema_migration_marker` ensures it runs only once) |
| `V11__aps_scheduling.sql` | APS scheduling-related tables |
| `V12__planning_permissions.sql` | Scheduling-related menus and permissions |
| `V13__sync_permission_codes.sql` | Permission codes aligned with the frontend (idempotent) |
| `V14__add_device_type.sql` | Device type column |
| `V15__fix_qms_schema_drift.sql` | Fix quality table schema drift caused by older V3 + complete unique keys |
| `V16__user_settings.sql` | Dedicated `sys_user.settings` column (personal settings no longer reuse `avatar`) |
| `V17__fix_alarm_event_level.sql` | Fix the `dash_alarm_event.level` column missing from `init.sql` after older V5 table creation (idempotent) |
| `V18__work_report_audit.sql` | Add `audit_status` / `audit_remark` / `audit_by` / `audit_time` report audit columns to `wo_work_report`; legacy rows default to `APPROVED` (idempotent) |
| `V19__basic_data_fixes.sql` | Add `bom_item.update_time`; normalize legacy Chinese `material_type` values to `RAW/SEMI/FINISHED/SUPPLY`; align status / `reference_type` comments; ensure `schema_migration_marker` exists (idempotent) |
| `V20__work_order_material.sql` | Add `wo_work_order.product_id` / `bom_id` / `finished_stock_posted` with indexes; create `wo_material_issue` for material issue / return totals (idempotent) |
| `V21__security_hardening.sql` | Add `sys_user.token_version`; add `basic:view` / `inventory:view` permissions and built-in role assignments (idempotent) |
| `V22__device_protocol.sql` | Add `dash_device_status.protocol` for the device connectivity source (MQTT / MODBUS_TCP / OPC_UA / SECS_GEM / HTTP / custom; idempotent) |
| `V23__api_tokens.sql` | Create `sys_api_token` for scoped API tokens with hashed secrets, scopes, expiry, revocation and last-used tracking (idempotent) |
| `V24__audit_log.sql` | Create `sys_audit_log` append-only structured audit log (idempotent) |
| `V25__outbox_webhooks.sql` | Create `sys_outbox_event`, `sys_webhook_subscription` and `sys_webhook_delivery` for outbox / signed webhooks (idempotent) |
| `V26__user_permissions.sql` | Create `sys_user_permission` for per-user ALLOW / DENY permission overrides (idempotent) |
| `V27__maintenance_proposals.sql` | Create `ai_maintenance_proposal` for predictive maintenance approval workflow (idempotent) |
| `V28__twin_point_binding.sql` | Create `twin_point_binding` for PLC / telemetry point → 3D twin model property bindings with mapping spec (M5, idempotent) |
| `V29__dispatch_exceptions.sql` | M6: create `dispatch_batch`, `dispatch_command`, `dispatch_whitelist` (parameter dispatch + writable-point whitelist) and `exception_rule`, `exception_case` (exception grading), with demo whitelist rows and four demo rules seeded via `INSERT IGNORE` (idempotent). `V28` is reserved by another milestone |

## Usage

### Fresh Installation

```bash
# For a fresh deployment import only this file — it already contains the final structure of all 40 tables
mysql -uroot -p --default-character-set=utf8mb4 mes_db < sql/init.sql
```

> Note: the command **must include the database name `mes_db`**. Although every script contains `USE mes_db;` internally, specifying it explicitly is safer and makes it easier to reuse in CI.

### Upgrading an Existing Database

For existing deployments, execute migrations in **ascending** version order; do not re-run `init.sql` (it will wipe data):

```bash
for f in $(ls sql/V*.sql | sort -V); do
  echo "==> $f"
  mysql -uroot -p --default-character-set=utf8mb4 mes_db < "$f" || break
done
```

> `sort -V` is **version-number sorting**. Plain `ls sql/V*.sql` yields lexicographic order, which would produce `V10, V10_1, V11, ..., V14, V2, V3, ...` — V10 would run before V2.
> Historically there were also two `V6__*.sql` files (duplicate version numbers); they have now been renamed to `V6__bom_inventory.sql` and `V6_1__seed_data.sql`.

## Idempotency

All migration scripts can be **safely executed repeatedly**. Verified approach:

```bash
# Run twice consecutively; the second run must produce 0 ERROR and leave row counts unchanged
for i in 1 2; do
  for f in $(ls sql/V*.sql | sort -V); do
    mysql -uroot -p --default-character-set=utf8mb4 mes_db < "$f"
  done
done
```

| Script | Idempotency Implementation |
|------|--------------|
| `V2` / `V4` / `V9` | Stored procedures first check whether the column/index exists, and skip if it does |
| `V3` | Sample data only, guarded by `NOT EXISTS`; **no longer DROP TABLE** |
| `V5_5` / `V15` | The `ensure_unique` procedure compares the column sequence and skips if identical |
| `V6_1` | `INSERT ... WHERE NOT EXISTS` prevents duplicates (`bom_item` has no unique key) + foreign keys resolved by subqueries on `material_code` / `bom_code` |
| `V10` | Only processes rows whose `sort_order` is 0/NULL, **does not overwrite existing scheduling order** |
| `V10_1` | The `schema_migration_marker` marker ensures it runs only once, no longer overwriting scheduling times manually adjusted by users |
| `V12` / `V13` / `V16` | `NOT EXISTS`/existence checks; safe to re-run |
| `V14` / `V17` | Checks `information_schema` for the column and skips if already present |
| `V18` | Stored procedure checks each column and skips existing audit columns; legacy reports are marked `APPROVED` |
| `V19` | Stored procedure adds `bom_item.update_time` only when missing; `material_type` update maps legacy Chinese values and is a no-op afterwards; comments are re-applied idempotently; `schema_migration_marker` uses `CREATE TABLE IF NOT EXISTS` + `INSERT IGNORE` |
| `V20` | Stored procedures add missing work-order product / BOM / finished-posting columns and indexes and skip existing ones; `wo_material_issue` uses `CREATE TABLE IF NOT EXISTS` + `INSERT IGNORE` marker |
| `V21` | Stored procedure adds `sys_user.token_version` only when missing; `INSERT IGNORE` + `NOT EXISTS` seed `basic:view` / `inventory:view` permissions and role assignments; `schema_migration_marker` uses `INSERT IGNORE` |
| `V22` | Checks `information_schema` for `dash_device_status.protocol` and skips when present; `schema_migration_marker` uses `INSERT IGNORE` |
| `V23` | `sys_api_token` uses `CREATE TABLE IF NOT EXISTS`; `schema_migration_marker` uses `CREATE TABLE IF NOT EXISTS` + `INSERT IGNORE` |
| `V24` / `V25` / `V26` / `V27` / `V28` / `V29` | New tables use `CREATE TABLE IF NOT EXISTS`; seed rows and markers use `INSERT IGNORE` (unique keys / explicit ids) |

> **About `V10_1`**: Early versions rescheduled the planned times of all work orders on every execution, so re-running would overwrite the production order already scheduled by users; a marker table guard has now been added. `init.sql` contains `DROP TABLE IF EXISTS` and is only for **fresh deployments**; for existing databases, execute `V*.sql` in order.

> **About `V10`**: Early versions unconditionally recalculated `sort_order` for all work orders based on `planned_start_time`, but this field is the real-time dispatch order on the APS scheduling board, so re-running would **silently clear the production order already scheduled by users**. It has now been changed to only initialize rows that have "never been scheduled".

## Schema Consistency Guarantee

`init.sql` is maintained in sync with the migration chain and was verified on MySQL 8.0.33: a fresh import of `init.sql` and the upgrade path "previous `init.sql` + `V2 ~ V27`" produce identical structures, columns and indexes (`information_schema.COLUMNS` / `STATISTICS` / `TABLES`) across 39 tables (513 columns, 142 indexes), including `sys_user.settings`, `sys_user.token_version`, `dash_alarm_event.level`, `dash_device_status.protocol`, `wo_work_report.audit_*`, `bom_item.update_time`, `wo_work_order.product_id` / `bom_id` / `finished_stock_posted`, `wo_material_issue`, `sys_api_token`, `sys_audit_log`, `sys_outbox_event`, `sys_webhook_subscription`, `sys_webhook_delivery`, `sys_user_permission`, `ai_maintenance_proposal` and `schema_migration_marker`.
`V28__twin_point_binding.sql` (M5) adds `twin_point_binding` and is already folded into `init.sql` (40 tables). `V29__dispatch_exceptions.sql` (M6) delivers `dispatch_batch`, `dispatch_command`, `dispatch_whitelist`, `exception_rule` and `exception_case` (45 tables in total) as an idempotent migration; fold it into the next `init.sql` snapshot and re-run the two-path `information_schema` comparison when MySQL 8.0.33 is available.
For local development you can also directly run `npm run dev:db -- migrate` (natural version-number sorting, idempotent) or `npm run dev` (a fresh database automatically executes `init.sql` + all migrations).

Correct workflow when modifying table structures:

1. Add a new `V<n>__*.sql` migration;
2. Update `init.sql` (schema and required seed data) to match the final migrated structure;
3. Verify two fresh databases: one imported from `init.sql`, one from the previous `init.sql` plus all `V*.sql` migrations in order;
4. Compare `information_schema.COLUMNS` / `STATISTICS` / `TABLES` and confirm both paths are completely identical.

Three types of drift have occurred historically, all of which have been fixed; do not regress them:

- `uk_order_no` / `uk_template_code` / `uk_device_code` are single-column keys on one path and composite keys on the other;
- `uk_template_parameter` / `uk_work_report` only exist on the upgrade path;
- `sys_role_permission` has no unique constraint at all.
