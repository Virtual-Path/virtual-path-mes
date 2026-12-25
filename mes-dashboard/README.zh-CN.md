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
| GET/POST/PUT/DELETE | `/dashboard/twin/bindings` / `/{id}`（及 `POST /dashboard/twin/bindings/test`） | 点位 → 孪生模型绑定 CRUD 与映射试算 | 查询/试算 planning:view；写 planning:edit |
| POST | `/dashboard/sim-calibration/fit` | 拟合实测节拍并给出建议分布（对比仿真方案当前工位 cycleTime） | planning:view |
| POST | `/dashboard/sim-calibration/apply` | 审批后回写工位 cycleTime 到仿真方案并记录审计 | planning:edit |
| WS | `/ws/dashboard?token=` | 实时广播（原有 5 秒 `{overview, devices}` + 批量 `twin.point.update`） | JWT |

## 相关数据表

`dash_device_status` · `dash_production_stats` · `dash_oee_data` · `dash_alarm_event` · `bom` · `bom_item` · `material` · `inventory` · `inventory_transaction` · `twin_point_binding`

## 相关文档

- [数据库设计](../docs/DATABASE.zh-CN.md)
- [AI 助手（设备健康/报表解读工具）](../mes-ai-service/README.zh-CN.md)

*最后更新: 2026-12-25*

---

## 新增能力

- **生产报表钻取**：`GET /dashboard/report/production?dimension=day|shift|workstation|workOrder|product`；班次按 `mes_shift` 时间段分组，产品按型号/名称分组。
- **BOM 版本对比**：`GET /dashboard/bom/compare?leftId=&rightId=` 返回物料级新增/减少/用量变化/未变化明细与汇总计数。
- **可观测性**：暴露 `/actuator/prometheus` 供内网抓取；包含 Micrometer OpenTelemetry 链路桥接。
- **M5 配置**：`SIM_SERVICE_URL`（或 `sim.base-url`；Docker 开发环境为 `http://mes-sim:8090`）以及可选的 `sim.connect-timeout-ms` / `sim.read-timeout-ms`；节拍校准读取 `INFLUXDB_URL` / `INFLUXDB_TOKEN` / `INFLUXDB_ORG` / `INFLUXDB_BUCKET`（InfluxDB 未配置时优雅禁用）。
- **M5 遥测来源**：实测节拍读取 measurement `station_cycle_time`、tag `station_id`、field `cycle_time`（秒，非负）。拟合的 `from`/`to` 支持 ISO-8601 瞬时时间、带偏移量的时间、UTC 本地时间、纯日期（`to` 含当天）与毫秒时间戳。
