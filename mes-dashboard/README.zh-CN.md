[English](README.md) | **简体中文**

# mes-dashboard — 看板服务

设备监控、告警管理、BOM/物料/库存、WebSocket 实时推送、OEE/趋势统计。

## 功能

### 设备监控（`/dashboard`）

- 设备 CRUD / 批量创建 / 启停控制（Redis 控制指令 5 分钟 TTL）
- 模拟数据写入、全量设备查询、实时状态（Kafka `mes-device-data` 消费自动建档，唯一键冲突重查）
- 设备主数据新增接入协议字段（`protocol`：`MQTT` / `MODBUS_TCP` / `OPC_UA` / `SECS_GEM` / `HTTP` / 自定义）；Kafka 消费按网关 `dataType` 映射协议，创建 / 更新接口负责校验与规范化
- OEE 计算（可用率/性能率/质量率，空值防护）、趋势统计（days 1~366 上限）

### 告警管理（`/alarm`）

- 告警 CRUD、确认（ACK）/解决（RESOLVE）、按状态查询
- **真实数据链路**：设备状态进入 ALARM 自动创建告警（按温度分级
  >85 严重 / >70 警告 / 其余提示），恢复正常自动解决（SYSTEM）；服务启动时
  兜底扫描补齐存量告警设备，不依赖手工种子数据

### BOM/物料/库存（`/dashboard/bom` `/material` `/inventory`）

- BOM 与行项 CRUD、BOM 校验（物料存在性 + 循环引用检测）
- 库存调整：条件更新防并发（`quantity >= |delta|`），交易流水留痕
- 库存 `available_quantity` 为数据库生成列（quantity - locked_quantity），只读

### 实时推送

- WebSocket `/ws/dashboard`：5 秒广播设备状态（握手校验 `?token=` JWT）
- 经网关 `/api/ws/**` 路由接入

### 时序存储

- 设备遥测写入 InfluxDB（`INFLUXDB_TOKEN` 未配置时优雅降级），行协议字段转义
- **工位实测节拍写入**：`mes-device-data` Kafka 遥测记录携带节拍时，消费者同时向 `mes_metrics` bucket（`influxdb.bucket` / `influxdb.org`）写入 `station_cycle_time,station_id=<stationId> cycle_time=<秒>`，为 `/dashboard/sim-calibration` 节拍校准提供真实实测数据源。遥测契约：指标键 `cycleTime` 或 `cycle_time`（单位秒，正的有限数值或数值字符串），可位于顶层或 `data` / `params` 子对象；工位 ID 依次取顶层 `stationId` / `station_id`、`data` / `params` 内的 `stationId` / `station_id`，缺失时回退到消息的 `deviceId` / `deviceCode`。未携带节拍键的记录不受影响；非法或非正值跳过并记录 debug 日志；节拍写入失败绝不影响设备状态更新、`device_telemetry` 写入与孪生分发。开关 `mes.influx.cycle-time-enabled`（默认 `true`）。示例消息：`{"deviceId":"DEV-001","stationId":"st_20","status":"RUNNING","cycleTime":12.5,"data":{"temperature":48.0}}`

### 方案下发（`/dashboard/dispatch`）

- Scenario v1 → 确定性设备命令：按场景顺序遍历工位，第 `i` 个工位（0 基）占用 `40001 + 20*i` 起始的 20 个保持寄存器（UInt16）：
  `40001+20i` = `floor(mean(cycleTime) * 10)`（单位 0.1 秒），`+1` = 换型时间（秒），`+2` = 报废率（万分比，0..10000），`+10` = 产品工艺路线经过该工位的订单数量之和。
  周期时间均值：constant=value，uniform=(min+max)/2，triangular=(min+mode+max)/3，normal=mean，lognormal=exp(mu+sigma²/2)，exponential=mean，empirical=样本均值。
  设备 ID 解析：工位 `tags` 中首个 `device:<id>` → `scenario.metadata.deviceId` → 场景 ID（兜底 `line-mes-01`）。
- 白名单（`dispatch_whitelist`）：精确地址或尾部通配前缀（`holding:400*`、`holding:*`、`*`），可选数据类型（`*` 表示任意）与启用开关。创建与干跑时都会校验，违规返回 HTTP 400 并列出全部 `设备 地址 (类型)` 组合。`V29__dispatch_exceptions.sql` / `init.sql` 预置了 `line-mes-01` 与 `PLC-01` 的 `holding:*` / `coil:*` 演示白名单，以及随仓库提供的参考场景 ID（`scn_inspection_line`、`scn_machining_cell`）的 `holding:*` 白名单——当工位没有 `device:<id>` 标签且场景未设置 `metadata.deviceId` 时，场景 ID 会作为设备 ID 兜底。
- 状态机：`DRAFT → DRY_RUN → APPROVED → DISPATCHING → COMPLETED | FAILED → ROLLED_BACK`（`ROLLED_BACK` 为终态；允许从 `DRAFT` 直接审批；非法迁移返回 400）。
  审批需要 `X-Approved-By` 请求头或已认证用户；下发仅允许从 `APPROVED` 发起：逐条经可插拔的 `DeviceCommandClient` 调用设备网关 `POST {DEVICE_GATEWAY_URL}/api/commands`，携带确定性幂等键 `dsp-<batchId>-<seq>` 与 `readBack=true`；回读值与目标值按数值/字符串核对，不一致判为失败；全部 `ACKED` 批次才置为 `COMPLETED`，否则 `FAILED`。
  回滚按 `<key>-rb` 幂等键写回原值（未捕获原值时写默认值 `0`）；从未 `ACKED` 的命令直接标记 `ROLLED_BACK` 且不接触设备；回滚部分失败时批次状态保持不变并记录逐条错误，可重试（已回滚命令自动跳过）。
- 每次迁移追加到批次事件日志（`events_json`）、应用日志与 `sys_audit_log`（`DISPATCH_BATCH_*`、`DISPATCH_WHITELIST_*`）。

配置：`DEVICE_GATEWAY_URL` / `mes.device-gateway.command-url`（默认 `http://localhost:5000`）、`DEVICE_GATEWAY_TIMEOUT_MS`（默认 3000 ms）。

### 异常分级（`/dashboard/exception-rules`、`/dashboard/exceptions`）

- 规则（`exception_rule`）按优先级降序评估（数值越大越优先；相同则 id 小者优先），包含谓词 DSL 条件、处置级别 `AUTO_RESOLVE | DEGRADE | MANUAL` 与动作配置 `{"notify":true,"markDegraded":true,"createMaintenanceProposal":false}`。
- 谓词 DSL（纯函数、确定性）：JSON 对象的各字段按 AND 组合。`{"fact": value}` 相等（字符串忽略大小写、数值按数值比较、布尔、数组表示 IN）；`{"factGt"|"factGte"|"factLt"|"factLte": 数值}` 数值比较；`{"factNe": value}`；`{"factIn":[...]}`；`{"factContains":"text"}`；组合器 `all` / `any` / `not`。事实缺失、空条件或非法条件一律不匹配。创建 / 更新规则时校验条件与动作配置。
- `POST /dashboard/exceptions/evaluate` 选择优先级最高且启用的匹配规则（无匹配时兜底 `MANUAL`、`ruleId = null`），创建 `exception_case` 并执行分级动作：
  `AUTO_RESOLVE` → `AUTO_RESOLVED`，处理人 `system`；`DEGRADE` → `DEGRADED`，将设备登记进内存 `DegradedStateRegistry`（`markDegraded:false` 时除外），案例解决时清除；`MANUAL` → 保持 `OPEN` 并始终推送 WebSocket 通知（`AUTO_RESOLVE`/`DEGRADE` 仅在 `notify:true` 时通知）。
- 案例状态迁移：升级 `OPEN → ESCALATED`（推送 WebSocket 通知）；解决 `OPEN | ESCALATED | DEGRADED → RESOLVED`；`AUTO_RESOLVED` / `RESOLVED` 拒绝继续迁移。
- **`createMaintenanceProposal` 动作**：命中规则的 `actionConfig.createMaintenanceProposal=true` 时，评估会为案例 `deviceId` 向 `ai_maintenance_proposal`（`V27`，来源 `exception`）插入一条 `PENDING` 记录（标题 `异常分级维护建议: <案例标题>`，描述以 `source=exception` 开头并包含案例/规则/级别/事实，严重级别 `DEGRADE→HIGH` / `MANUAL→MEDIUM` / `AUTO_RESOLVE→LOW`，`suggested_action` 取 `aiSuggestion`）；若该设备已存在未关闭（`PENDING` 且未删除）的建议，则复用其 id 不重复插入。建议 id 以瞬态字段 `maintenanceProposalId` 返回、追加到 `exception_case.detail`（`maintenanceProposalId=<id>`），并写入 `EXCEPTION_EVALUATE` 审计详情（`maintenanceProposalResult`：`CREATED` / `DUPLICATE` / `SKIPPED` / `FAILED` 及 `maintenanceProposalId`）。审批生成维护工单仍在 `mes-workorder`（`/workorder/maintenance-proposal`）。缺少 `deviceId` 时跳过创建；mapper 异常会记录日志并写入审计（`EXCEPTION_MAINTENANCE_PROPOSAL` `FAILURE`），绝不影响评估请求成功返回。
- `aiSuggestion`：配置了 `AI_SERVICE_URL` 时调用 `POST {AI_SERVICE_URL}/api/v1/predict/device/fault`（携带数值型事实，短超时默认 1500 ms）；任何异常、超时或未配置都会回退到确定性的规则建议文本，AI 故障绝不影响评估请求。
- 通知复用既有 `/ws/dashboard` WebSocket，推送 `{"type":"EXCEPTION","timestamp":...,"data":{...}}`。评估 / 升级 / 解决与规则变更均写入审计（`EXCEPTION_*`）。

配置：`AI_SERVICE_URL` / `mes.ai.url`（留空则仅使用规则建议）、`AI_TIMEOUT_MS`（默认 1500 ms）。

### 整厂孪生点位绑定与节拍校准（M5）

- **点位绑定**（`/dashboard/twin/bindings`）：CRUD + dry-run `POST /test`，把 PLC/遥测点位（`holding:40001`、`db:1:0`、`mqtt:speed`、普通键）映射到 3D 孪生模型实例（`modelInstanceId`，`property`：`state` / `runState` / `speed` / `temperature` / `utilization` …），映射配置支持 `scale`、`offset`、`enumMap` / `enumDefault`、`bitIndex`、`min` / `max`、`trueValue` / `falseValue`，`valueType` 支持 `number` / `boolean` / `string` / `enum`；`deviceId="*"` 匹配任意设备。查询/试算需 `planning:view`，写操作需 `planning:edit`
- **运行时分发**：`mes-device-data` Kafka 消费者保留原有设备状态 / 告警 / InfluxDB 遥测链路，并额外从内存快照（绑定 CRUD 后按版本号失效重载）解析启用中的绑定 → 映射原始点位值 → 经 `/ws/dashboard` 广播一条批量 `twin.point.update` 消息：`{ type: "twin.point.update", deviceId, ts, updates: [{ modelInstanceId, property, value, deviceId, rawValue, ts }] }`。单个绑定/推送失败相互隔离，不影响遥测主链路；无绑定时不推送任何消息
- **节拍校准**（`/dashboard/sim-calibration`）：`POST /fit` 从 InfluxDB 读取工位实测节拍（measurement `station_cycle_time`、tag `station_id`、field `cycle_time`，单位秒；可选 `window` 如 `60s` / `5m`，按窗口求均值），计算 count / mean / 样本标准差 / min / max / p50 / p95，并给出 `empirical`（< 30 样本）/ `constant`（零方差）/ `normal` 建议分布，同时与仿真方案当前工位 `process.cycleTime` 对比（仿真服务不可用时容错降级）。`POST /apply` 必须显式 `approved=true`，校验 Scenario v1 分布后对仿真服务 `GET`/`PUT /api/v1/scenarios/{id}`（`SIM_SERVICE_URL` → `sim.base-url`，默认 `http://localhost:8090`）替换该工位 `process.cycleTime`，并写入审计（`sim.calibration.apply`）

## 技术栈

Spring Boot 3.3.13 · MyBatis-Plus · WebSocket · Kafka · InfluxDB 2.x · Knife4j

## 端口

`8085`

## 核心接口

| 方法 | 路径 | 说明 | 权限 |
|------|------|------|------|
| GET | `/dashboard/devices` | 全量设备状态 | dashboard |
| POST | `/dashboard/device` | 创建设备 | device:control |
| PUT | `/dashboard/device` | 更新设备 | device:control |
| DELETE | `/dashboard/device/{code}` | 删除设备 | device:control |
| POST | `/dashboard/device/{id}/start` | 启动设备 | device:control |
| POST | `/dashboard/device/simulate` | 模拟数据 | device:control |
| GET | `/dashboard/overview` | 总览统计 | dashboard |
| GET | `/dashboard/trend?days=7` | 趋势数据 | dashboard |
| GET | `/dashboard/device/{code}/history` | 设备历史遥测 | device:view |
| GET | `/dashboard/report/production` | 生产报表 | report:view |
| GET/POST/DELETE | `/alarm*` | 告警查询/创建/确认/解决 | 查询 device:view；写 ADMIN/MANAGER |
| GET/POST/PUT/DELETE | `/dashboard/bom*` | BOM 管理 | 查询 basic:view；写 ADMIN/MANAGER |
| GET/POST/PUT/DELETE | `/dashboard/material*` | 物料管理 | 查询 basic:view；写 ADMIN/MANAGER |
| GET | `/dashboard/inventory/**` | 库存总览/列表/流水 | inventory:view |
| POST | `/dashboard/inventory` / `/dashboard/inventory/adjust` | 库存初始化/调整 | ADMIN/MANAGER（且具备 inventory:view） |
| GET/POST/PUT/DELETE | `/dashboard/production-line*` / `/dashboard/workstation*` | 生产线/工位主数据 | 查询 basic:view；写 ADMIN/MANAGER |
| POST/GET | `/dashboard/dispatch/batches` · `/dashboard/dispatch/batches/{id}` | 创建（DRAFT）/ 列表 / 详情（下发批次） | 查询 `planning:view`；创建 `planning:edit` |
| POST | `/dashboard/dispatch/batches/{id}/dry-run` · `/approve` · `/dispatch` · `/rollback` | 批次生命周期迁移 | `planning:edit` |
| GET/POST/PUT/PATCH/DELETE | `/dashboard/dispatch/whitelist*` | 可写点白名单 CRUD + `PATCH /{id}/enabled?enabled=` | 查询 `planning:view`；写 `planning:edit` |
| GET/POST/PUT/DELETE | `/dashboard/exception-rules*` | 异常分级规则 | 查询 `device:view`；写 `device:control` |
| POST | `/dashboard/exceptions/evaluate` | 事实评估 → 案例 + 分级动作 + AI 建议 | `device:control` |
| GET | `/dashboard/exceptions` · `/exceptions/{id}` · `/exceptions/degraded` | 案例（`?status=&level=`）、详情、降级设备 | `device:view` |
| POST | `/dashboard/exceptions/{id}/resolve` · `/escalate` | 案例解决 / 升级 | `device:control` |
| GET/POST/PUT/DELETE | `/dashboard/twin/bindings` / `/{id}`（及 `POST /dashboard/twin/bindings/test`） | 点位 → 孪生模型绑定 CRUD 与映射试算 | 查询/试算 planning:view；写 planning:edit |
| POST | `/dashboard/sim-calibration/fit` | 拟合实测节拍并给出建议分布（对比仿真方案当前工位 cycleTime） | planning:view |
| POST | `/dashboard/sim-calibration/apply` | 审批后回写工位 cycleTime 到仿真方案并记录审计 | planning:edit |
| WS | `/ws/dashboard?token=` | 实时广播（原有 5 秒 `{overview, devices}` + 批量 `twin.point.update`） | JWT |

## 相关数据表

`dash_device_status` · `dash_production_stats` · `dash_oee_data` · `dash_alarm_event` · `bom` · `bom_item` · `material` · `inventory` · `inventory_transaction` · `dispatch_batch` · `dispatch_command` · `dispatch_whitelist` · `exception_rule` · `exception_case` · `ai_maintenance_proposal` · `twin_point_binding`

## 相关文档

- [数据库设计](../docs/DATABASE.zh-CN.md)
- [AI 助手（设备健康/报表解读工具）](../mes-ai-service/README.zh-CN.md)

*最后更新: 2026-12-25*

---

## 新增能力

- **生产报表钻取**：`GET /dashboard/report/production?dimension=day|shift|workstation|workOrder|product`；班次按 `mes_shift` 时间段分组，产品按型号/名称分组。
- **BOM 版本对比**：`GET /dashboard/bom/compare?leftId=&rightId=` 返回物料级新增/减少/用量变化/未变化明细与汇总计数。
- **可观测性**：暴露 `/actuator/prometheus` 供内网抓取；包含 Micrometer OpenTelemetry 链路桥接。
- **M5 配置**：`SIM_SERVICE_URL`（或 `sim.base-url`；Docker 开发环境为 `http://mes-sim:8090`）以及可选的 `sim.connect-timeout-ms` / `sim.read-timeout-ms`；节拍校准读取 `INFLUXDB_URL` / `INFLUXDB_TOKEN` / `INFLUXDB_ORG` / `INFLUXDB_BUCKET`（InfluxDB 未配置时优雅禁用）；遥测节拍写入由 `mes.influx.cycle-time-enabled` 控制（默认 `true`）。
- **M5 遥测来源**：实测节拍读取 measurement `station_cycle_time`、tag `station_id`、field `cycle_time`（秒，非负）。拟合的 `from`/`to` 支持 ISO-8601 瞬时时间、带偏移量的时间、UTC 本地时间、纯日期（`to` 含当天）与毫秒时间戳。`mes-device-data` Kafka 消费者会从携带 `cycleTime` / `cycle_time` 的遥测记录写入该 measurement（见上方「时序存储」）。
