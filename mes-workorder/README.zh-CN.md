[English](README.md) | **简体中文**

# mes-workorder — 工单与排产服务

工单全生命周期管理 + APS 高级排产（生产调度看板）。

## 功能

### 工单管理（`/workorder`）

- 工单 CRUD：创建（参数校验；支持自动编号或手动填写唯一工单号）、详情、分页查询（状态/关键字）
- 状态流转：下发（ISSUED）→ 开始生产（IN_PRODUCTION）→ 完成（COMPLETED）→ 关闭（CLOSED）
- 报工：`SubmitReportDTO` 参数校验；可配置报工审核流程，待审核记录为 `PENDING`，审核通过后才原子累加 `completed_quantity`（`{0}` 参数化 SQL 防并发竞态），驳回可填写原因；达到计划数量自动结单
- 软删除 + 工单号 `WOyyyyMMddHHmmssNNNN` 生成

### 生产调度看板（`/workorder/planning`）

- 甘特看板：设备/工序级任务 + 时间窗口 + 冻结/已下发标记
- 自动排程（APS）：优先级 + 交期 + 工序拆分 + 负载均衡 + 工作日历（mes_shift/mes_work_calendar）
- 拖拽排产：换设备/改时间/拉伸，冲突检测（重叠检测 + 冻结拦截）
- 撤销栈：按用户隔离（`ConcurrentHashMap<userId, Deque>`，最多 20 步）
- 冻结/解冻、下发、变更日志

## 技术栈

Spring Boot 3.3.13 · MyBatis-Plus · Druid · Redis · Knife4j

## 端口

`8082`

## 核心接口

| 方法 | 路径 | 说明 | 权限 |
|------|------|------|------|
| GET | `/workorder/page` | 分页查询（size ≤ 100） | workorder:view |
| GET | `/workorder/{id}` | 工单详情 | workorder:view |
| GET | `/workorder/{id}/reports` | 工单报工记录 | workorder:view |
| POST | `/workorder` | 创建工单 | workorder:create |
| PUT | `/workorder/{id}` | 更新工单 | workorder:edit |
| POST | `/workorder/{id}/issue` | 下发 | workorder:edit |
| POST | `/workorder/{id}/start` | 开始生产 | workorder:edit |
| POST | `/workorder/{id}/complete` | 完成工单 | workorder:edit |
| POST | `/workorder/{id}/close` | 关闭工单 | workorder:edit |
| POST | `/workorder/report` | 提交报工 | workorder:edit |
| GET | `/workorder/report/pending` | 待审核报工列表 | workorder:view |
| POST | `/workorder/report/{id}/approve` | 审核通过报工 | workorder:edit |
| POST | `/workorder/report/{id}/reject` | 审核驳回报工（可选 `remark`） | workorder:edit |
| DELETE | `/workorder/{id}` | 删除 | workorder:delete |
| GET | `/workorder/planning/board` | 排产看板数据 | planning:view |
| POST | `/workorder/planning/save-order` | 保存拖拽排序 | planning:edit |
| POST | `/workorder/planning/auto-plan` | 自动排程 | planning:edit |
| POST | `/workorder/planning/move` | 拖拽调整 | planning:edit |
| POST | `/workorder/planning/unassign` | 撤回收工排产 | planning:edit |
| POST | `/workorder/planning/undo` | 撤销 | planning:edit |
| POST | `/workorder/planning/freeze` | 冻结 | planning:edit |
| POST | `/workorder/planning/unfreeze` | 解除冻结 | planning:edit |
| POST | `/workorder/planning/release` | 下发排产 | planning:edit |
| DELETE | `/workorder/planning/logs` | 清空变更日志 | planning:edit |
| GET | `/workorder/{id}/materials` | BOM 需求、已领/已退与剩余数量 | workorder:view |
| POST | `/workorder/{id}/materials/issue` | 领料（扣减库存） | workorder:edit |
| POST | `/workorder/{id}/materials/return` | 退料（回补库存） | workorder:edit |
| GET | `/workorder/shift/list` | 班次列表 | basic:view |
| POST/PUT/DELETE | `/workorder/shift*` | 班次 CRUD | ADMIN/MANAGER |
| GET | `/workorder/calendar/list` | 工作日历列表 | basic:view |
| POST/PUT/DELETE | `/workorder/calendar*` | 工作日历 CRUD | ADMIN/MANAGER |

## 相关数据表

`wo_work_order` · `wo_work_report` · `wo_schedule` · `wo_schedule_log` · `mes_shift` · `mes_work_calendar`

## 相关文档

- [数据库设计](../docs/DATABASE.zh-CN.md)
- [前端页面](../mes-frontend/README.zh-CN.md)

*最后更新: 2026-12-22*

---

## 新增能力

- **批量操作**：`POST /workorder/batch`，请求 `{ids, action}`，action 支持 `ISSUE`、`START`、`COMPLETE`、`CLOSE`；返回成功/失败数量与逐项错误。
- **预测性维护建议**：`/workorder/maintenance-proposal` 查询/创建/审批/驳回；审批通过自动创建维护工单并回填 `work_order_id`（`ai_maintenance_proposal`，`V27`）。
- **Outbox 事件**：工单创建/下达/开始/完成/关闭及报工提交通过 `OutboxService` 发布规范事件，用于 Webhook 投递。
- **审计**：维护建议创建/审批/驳回写入 `sys_audit_log`。
