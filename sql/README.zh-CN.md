[English](README.md) | **简体中文**

# SQL 脚本

## 文件清单

| 文件 | 作用 |
|------|------|
| `init.sql` | **权威 schema + 基础数据**。全新部署只需导入这一个文件 |
| `V2__add_delete_fields.sql` | 补 `deleted_time` / `deleted_by` 字段 |
| `V3__init_quality.sql` | 质量模块示例数据（建表职责已收敛到 `init.sql`） |
| `V4__permission_enhance.sql` | 权限增强：`sys_user.role_id`、`sort` 字段 |
| `V5__alarm_event.sql` | 告警事件表 `dash_alarm_event` |
| `V5_5__fix_unique_constraint.sql` | 唯一键改为 `(col, deleted)` 复合键 |
| `V6__bom_inventory.sql` | 物料 / BOM / 库存表 |
| `V6_1__seed_data.sql` | 物料与 BOM 示例数据（按业务唯一键解析外键，不写死自增 ID） |
| `V7__ai_chat_history.sql` | AI 会话表 |
| `V8__ai_analysis_history.sql` | AI 分析历史表 |
| `V9__schema_fix.sql` | 用户档案字段与 `uk_username` 重建 |
| `V10__planning_board.sql` | 排产看板：`sort_order` 字段与初始排序 |
| `V10_1__planning_board_demo.sql` | 排产看板示例数据（`schema_migration_marker` 保证只执行一次） |
| `V11__aps_scheduling.sql` | APS 排程相关表 |
| `V12__planning_permissions.sql` | 排产相关菜单与权限 |
| `V13__sync_permission_codes.sql` | 权限码与前端对齐（幂等） |
| `V14__add_device_type.sql` | 设备类型字段 |
| `V15__fix_qms_schema_drift.sql` | 修复旧版 V3 造成的质量表结构漂移 + 补齐唯一键 |
| `V16__user_settings.sql` | `sys_user.settings` 独立列（个人设置不再复用 `avatar`） |
| `V17__fix_alarm_event_level.sql` | 修复旧版 V5 建表后 `init.sql` 漏掉的 `dash_alarm_event.level` 列（幂等） |
| `V18__work_report_audit.sql` | `wo_work_report` 新增 `audit_status` / `audit_remark` / `audit_by` / `audit_time` 报工审核字段，历史记录默认 `APPROVED`（幂等） |
| `V19__basic_data_fixes.sql` | 新增 `bom_item.update_time`；将旧中文 `material_type` 规范为 `RAW/SEMI/FINISHED/SUPPLY`；对齐状态与 `reference_type` 注释；确保 `schema_migration_marker` 存在（幂等） |
| `V20__work_order_material.sql` | 为 `wo_work_order` 新增 `product_id` / `bom_id` / `finished_stock_posted` 及索引；创建 `wo_material_issue` 记录工单领料 / 退料汇总（幂等） |
| `V21__security_hardening.sql` | 新增 `sys_user.token_version`；新增 `basic:view` / `inventory:view` 权限及内置角色分配（幂等） |
| `V22__device_protocol.sql` | 为 `dash_device_status` 新增 `protocol` 字段记录设备接入协议（MQTT / MODBUS_TCP / OPC_UA / SECS_GEM / HTTP / 自定义；幂等） |
| `V23__api_tokens.sql` | 创建 `sys_api_token` 表支持限定范围的 API 令牌（哈希存储、scopes、过期、吊销、最近使用时间；幂等） |
| `V24__audit_log.sql` | 创建 `sys_audit_log` 只追加结构化审计日志表（幂等） |
| `V25__outbox_webhooks.sql` | 创建 `sys_outbox_event`、`sys_webhook_subscription`、`sys_webhook_delivery` 支持 Outbox / 签名 Webhook（幂等） |
| `V26__user_permissions.sql` | 创建 `sys_user_permission` 支持按用户 ALLOW / DENY 权限覆盖（幂等） |
| `V27__maintenance_proposals.sql` | 创建 `ai_maintenance_proposal` 支持预测性维护审批流程（幂等） |
| `V28__twin_point_binding.sql` | 创建 `twin_point_binding` 支持 PLC / 遥测点位 → 3D 孪生模型属性绑定与映射配置（M5，幂等） |
| `V29__dispatch_exceptions.sql` | M6：创建 `dispatch_batch`、`dispatch_command`、`dispatch_whitelist`（方案下发 + 可写点白名单）与 `exception_rule`、`exception_case`（异常分级），并以 `INSERT IGNORE` 预置演示白名单与 4 条演示规则（幂等）。`V28` 由其他里程碑占用 |

## 使用方式

### 全新安装

```bash
# 全新部署只导这一个文件——它已包含全部 40 张表的最终结构
mysql -uroot -p --default-character-set=utf8mb4 mes_db < sql/init.sql
```

> 注意：命令中**必须带数据库名 `mes_db`**。虽然每个脚本内部都有 `USE mes_db;`，
> 但显式指定更稳妥，也便于在 CI 中复用。

### 旧库升级

已有部署请按版本号**升序**执行迁移，不要重跑 `init.sql`（会清空数据）：

```bash
for f in $(ls sql/V*.sql | sort -V); do
  echo "==> $f"
  mysql -uroot -p --default-character-set=utf8mb4 mes_db < "$f" || break
done
```

> `sort -V` 是**版本号排序**。直接 `ls sql/V*.sql` 得到的是字典序，
> 结果会是 `V10, V10_1, V11, ..., V14, V2, V3, ...`——V10 会先于 V2 执行。
> 历史上还存在两个 `V6__*.sql`（重复版本号），现已重命名为 `V6__bom_inventory.sql`
> 与 `V6_1__seed_data.sql`。

## 幂等性

所有迁移脚本均可**安全重复执行**。已验证的方式：

```bash
# 连续执行两遍，第二遍必须 0 ERROR 且行数不变
for i in 1 2; do
  for f in $(ls sql/V*.sql | sort -V); do
    mysql -uroot -p --default-character-set=utf8mb4 mes_db < "$f"
  done
done
```

| 脚本 | 幂等实现方式 |
|------|--------------|
| `V2` / `V4` / `V9` | 存储过程先检测列/索引是否存在，存在则跳过 |
| `V3` | 仅示例数据，`NOT EXISTS` 守卫；**不再 DROP TABLE** |
| `V5_5` / `V15` | `ensure_unique` 过程比对列序列，相同则跳过 |
| `V6_1` | `INSERT ... WHERE NOT EXISTS` 防重复（`bom_item` 无唯一键）+ 外键按 `material_code` / `bom_code` 子查询解析 |
| `V10` | 仅处理 `sort_order` 为 0/NULL 的行，**不覆盖已有排产顺序** |
| `V10_1` | `schema_migration_marker` 标记只执行一次，不再覆盖用户手动调整的排产时间 |
| `V12` / `V13` / `V16` | `NOT EXISTS`/存在性检测，重复执行安全 |
| `V14` / `V17` | 检测 `information_schema` 列是否存在，存在则跳过 |
| `V18` | 存储过程按列检测，已有审计列时跳过；历史记录统一标记为 `APPROVED` |
| `V19` | 存储过程仅在缺失时新增 `bom_item.update_time`；`material_type` 仅映射旧中文值，之后执行为空操作；注释幂等重设；`schema_migration_marker` 使用 `CREATE TABLE IF NOT EXISTS` + `INSERT IGNORE` |
| `V20` | 存储过程仅在缺失时新增工单产品 / BOM / 完工入库列与索引；`wo_material_issue` 使用 `CREATE TABLE IF NOT EXISTS` + `INSERT IGNORE` 标记 |
| `V21` | 存储过程仅在缺失时新增 `sys_user.token_version`；`INSERT IGNORE` + `NOT EXISTS` 补齐 `basic:view` / `inventory:view` 权限及角色分配；`schema_migration_marker` 使用 `INSERT IGNORE` |
| `V22` | 检测 `information_schema` 中 `dash_device_status.protocol` 是否存在，存在则跳过；`schema_migration_marker` 使用 `INSERT IGNORE` |
| `V23` | `sys_api_token` 使用 `CREATE TABLE IF NOT EXISTS`；`schema_migration_marker` 使用 `CREATE TABLE IF NOT EXISTS` + `INSERT IGNORE` |
| `V24` / `V25` / `V26` / `V27` / `V28` / `V29` | 新表均使用 `CREATE TABLE IF NOT EXISTS`；种子数据与标记使用 `INSERT IGNORE`（唯一键 / 显式主键） |

> **关于 `V10_1`**：早期版本每次执行都会重排全部工单的计划时间，重跑会覆盖用户已排好的生产顺序；现已加标记表保护。`init.sql` 含 `DROP TABLE IF EXISTS`，仅用于**全新部署**，旧库请按序执行 `V*.sql`。

> **关于 `V10`**：早期版本会无条件按 `planned_start_time` 重算所有工单的
> `sort_order`，而该字段是 APS 排产看板的实时调度顺序，重跑会**静默清空用户
> 已排好的生产顺序**。现已改为只初始化「从未排过产」的行。

## schema 一致性保证

`init.sql` 与迁移链保持同步，已在 MySQL 8.0.33 上验证：全新导入 `init.sql` 与「旧版 `init.sql` + `V2 ~ V27` 升级链」两条路径最终的表结构、列定义与索引（`information_schema.COLUMNS` / `STATISTICS` / `TABLES`）在全部 39 张表（513 列、142 个索引）上完全一致（含 `sys_user.settings`、`sys_user.token_version`、`dash_alarm_event.level`、`dash_device_status.protocol`、`wo_work_report.audit_*`、`bom_item.update_time`、`wo_work_order.product_id` / `bom_id` / `finished_stock_posted`、`wo_material_issue`、`sys_api_token`、`sys_audit_log`、`sys_outbox_event`、`sys_webhook_subscription`、`sys_webhook_delivery`、`sys_user_permission`、`ai_maintenance_proposal` 与 `schema_migration_marker`）。
`V28__twin_point_binding.sql`（M5）新增 `twin_point_binding`，并已合并进 `init.sql`（40 张表）；`V29__dispatch_exceptions.sql`（M6）以幂等迁移提供 `dispatch_batch`、`dispatch_command`、`dispatch_whitelist`、`exception_rule`、`exception_case`（合计 45 张表），下次刷新 `init.sql` 快照时再合并，并在 MySQL 8.0.33 可用时重跑两条路径的 `information_schema` 对比。
本地开发也可直接执行 `npm run dev:db -- migrate`（按版本号自然排序、幂等）或 `npm run dev`（全新库自动执行 `init.sql` + 全部迁移）。

修改表结构时的正确流程：

1. 新增一个 `V<n>__*.sql` 迁移；
2. 同步更新 `init.sql`（结构变更 + 必要种子数据），使其与迁移后的最终结构一致；
3. 准备两个空库对比：一个全新导入 `init.sql`，另一个导入旧版 `init.sql` 后按序执行全部 `V*.sql`；
4. 对比 `information_schema.COLUMNS` / `STATISTICS` / `TABLES`，确认两条路径完全一致。

历史上曾出现过三类漂移，均已修复，勿回退：

- `uk_order_no` / `uk_template_code` / `uk_device_code` 在两条路径下分别是单列与复合键；
- `uk_template_parameter` / `uk_work_report` 只在升级路径存在；
- `sys_role_permission` 完全没有唯一约束。
