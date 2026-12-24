[English](AUDIT_LOG.md) | **简体中文**

# 结构化审计日志

Virtual Path MES 将安全敏感操作记录到只追加的 `sys_audit_log` 表（`#102`），同时输出对应的结构化 `AUDIT` 日志行。

## 表结构与保留策略

| 字段 | 说明 |
| --- | --- |
| `id` | 自增主键 |
| `actor_user_id` / `actor_name` / `actor_type` | 操作者身份；`actor_type` 为 `USER`、`API_TOKEN`、`SYSTEM` 或 `ANONYMOUS` |
| `action` | 点分动作码，例如 `auth.login`、`api_token.create`、`webhook.delivery.replay` |
| `resource_type` / `resource_id` | 目标资源类型与标识 |
| `result` | `SUCCESS`、`FAILURE`、`DENIED` 或 `PENDING` |
| `correlation_id` / `ip_address` | 可选关联 ID 与来源 IP |
| `detail` | 脱敏 JSON 元数据；绝不记录密钥、密码和明文令牌 |
| `create_time` | 事件时间 |

应用层不提供更新 / 删除接口（只追加）。默认保留 180 天（`mes.audit.retention-days`）；`AuditRetentionJob` 每天 03:15 清理超期记录（`mes.audit.retention-cron`），设置 `retention-days=0` 可关闭自动清理。

## 记录的动作

- 认证：`auth.login`（密码 / OIDC 成功、失败与拒绝原因）、`auth.logout`、`auth.password.change`。
- 管理员用户管理：`user.create`、`user.update`、`user.delete`、`user.role.assign`、`user.permissions.update`。
- API 令牌：`api_token.create`、`api_token.revoke`、`api_token.use`（Java 服务）以及 AI 使用日志。
- 审计与 Webhook：`webhook.subscription.create/update/delete/rotate_secret`、`webhook.delivery.replay`、`webhook.test.enqueue`。
- 预测性维护：`maintenance.proposal.create/approve/reject`。
- AI 服务：`ai.write.request` / `ai.write.execute`（人工确认的写工具）、`ai.kb.ingest`、`ai.kb.delete`。

## 查询与导出 API

需要管理员 JWT（`ADMIN` + `user:manage`）。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/auth/audit-log/page` | 分页查询，支持 `action`、`actorUserId`、`actorType`、`resourceType`、`resourceId`、`result`、`startTime`、`endTime`、`keyword`、`current`、`size` |
| GET | `/api/auth/audit-log/export` | 导出匹配记录为 UTF-8 CSV（最多 5000 行），并对电子表格公式注入做安全处理 |

查询时间参数使用 ISO 本地日期时间格式（`2026-12-24T00:00:00`）。

## 管理界面

管理员打开 **系统管理 → 审计日志**（`/audit-log`）：可按动作、操作者、操作者类型、结果和时间范围筛选，查看脱敏 JSON 详情并导出 CSV；页面只读，不暴露任何密钥。

## 验证步骤

1. 登录、创建 / 吊销 API 令牌、修改用户权限覆盖策略、重放 Webhook 投递。
2. 确认 `sys_audit_log` 中存在对应记录，且日志中输出 `AUDIT` 行。
3. 确认数据库审计写入失败时不会阻断业务请求（仅记录告警）。
4. 调用 `GET /api/auth/audit-log/export` 并确认 CSV 可在电子表格中安全打开。
