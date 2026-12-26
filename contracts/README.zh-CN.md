[English](README.md) | **简体中文**

# 集成契约

Virtual Path MES 集成层跨语言 JSON Schema 契约与示例。完整设计与版本策略见 [集成架构方案](../docs/INTEGRATION_ARCHITECTURE.zh-CN.md)。

## 目录内容

| 路径 | 说明 |
| --- | --- |
| `schemas/event-envelope.schema.json` | 统一事件信封（Draft 2020-12） |
| `schemas/device-telemetry-payload.schema.json` | `device.telemetry` 事件的遥测负载 |
| `schemas/device-status-payload.schema.json` | `device.status` 事件的状态负载 |
| `examples/device-telemetry.json` | 合法遥测事件示例 |
| `examples/device-status.json` | 合法状态事件示例 |
| `tests/test_contracts.py` | Schema 与示例契约测试 |

### Virtual Path Sim 契约副本

MES（AI 编排器与方案工作台）消费的 `virtual-path-sim` 契约 Schema 与 fixture 副本位于 `sim/`：

| 路径 | 说明 |
| --- | --- |
| `sim/schemas/scenario.v1.schema.json` | 整厂方案 v1（区域 → 产线 → 工位、产品、工单、班次、通道、连接、仿真参数） |
| `sim/schemas/sim-event.v1.schema.json` | 仿真事件日志单行（NDJSON） |
| `sim/schemas/validation-result.v1.schema.json` | 确定性规则校验结果 |
| `sim/schemas/feasibility-report.v1.schema.json` | Vision 质量可行性报告 |
| `sim/examples/` | 示例方案、事件日志、校验结果与可行性报告 |
| `tests/test_sim_contracts.py` | 副本契约测试，并在同级存在 `virtual-path-sim` 仓库时校验与源的字节一致性 |

单一来源为 `virtual-path-sim/contracts`，刷新时从源仓库重新同步，不要就地修改副本。

## 信封字段

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `eventId` | 是 | 事件唯一标识（建议 UUID） |
| `eventType` | 是 | 点分隔的领域动作，如 `device.telemetry`、`workorder.updated` |
| `schemaVersion` | 是 | 负载主版本号（整数 >= 1） |
| `occurredAt` | 是 | UTC ISO-8601 时间戳 |
| `source` | 是 | 生产方元数据：`system`（必填），可选 `protocol`、`siteId`、`deviceId`、`connectorId` |
| `correlationId` | 否 | 贯穿 HTTP、Kafka 与日志的追踪标识 |
| `idempotencyKey` | 是 | 消费方去重使用的确定性幂等键 |
| `payload` | 是 | 按已注册负载 Schema 校验的事件内容 |

已知事件类型按对应负载 Schema 校验（`device.telemetry`、`device.status`）；新增事件类型必须先补充负载 Schema 与契约测试。

## 版本规则

- 追加可选字段等向后兼容变更可保持同一主版本 `schemaVersion`。
- 删除字段、修改类型/单位/枚举或改变语义必须提升 `schemaVersion` 并安排双写迁移窗口。
- `protocol` 使用与 `dash_device_status.protocol` 一致的规范编码（`MQTT`、`MODBUS_TCP`、`OPC_UA`、`SECS_GEM`、`HTTP` 或自定义 `A-Z0-9_`）。
- 除非 Schema 显式设置 `additionalProperties: false`，消费方应忽略未知负载字段。

## 验证方式

安装测试依赖后执行：

```bash
pip install jsonschema==4.26.0
python -m pytest contracts/tests -q
```

测试套件校验 Draft 2020-12 Schema、两个示例文件以及负向用例（缺少字段、非法事件类型/时间戳、越界指标、非法状态枚举与未知信封字段）。

## 新增契约流程

1. 在 `schemas/` 下新增负载 Schema，并使用稳定 `$id`（`https://virtual-path.github.io/virtual-path-mes/schemas/<name>.schema.json`）。
2. 在 `schemas/event-envelope.schema.json` 中接入新 `eventType` 条件分支。
3. 在 `examples/` 下补充至少一个合法示例，并在 `tests/test_contracts.py` 中补充正向/负向测试。
4. 同步更新本 README 双语版本与集成架构文档。
