[English](README.md) | **简体中文**

# mes-device-gateway — 设备数据网关（.NET）

设备连接层：在 MQTT 消息接入之外，内置 Modbus TCP、OPC UA、SECS/GEM 工业协议适配器，统一转发到 Kafka 供 mes-dashboard 消费。

## 职责

- 订阅 EMQX MQTT Broker 的设备遥测/告警主题（`mes/device/+/data`、`mes/device/+/status`）
- 通过可配置的工业协议适配器轮询现场设备：
  - **Modbus TCP** — 功能码 01/02/03/04，支持 UInt16 / Int16 / UInt32 / Int32 / Float32、缩放 / 偏移 / 字序交换
  - **OPC UA** — 官方 OPC Foundation 客户端，支持 NodeId 读取、可选用户名密码与 Sign / SignAndEncrypt 安全模式
  - **SECS/GEM（HSMS-SS）** — 支持 Active / Passive 模式、Select / Linktest 握手、S1F3 / S1F4 状态变量轮询
- 解析设备报文并转发到 Kafka（`mes-device-data` 等主题）供 mes-dashboard 消费
- 将设备在线心跳写入 Redis（Redis 不可用时自动降级）
- 在 `5000` 端口暴露健康检查与适配器状态接口
- 通过 `appsettings.json` 配置（可用 `Gateway__*` 环境变量覆盖；兼容历史 `MES_Gateway__*` 前缀）

## 技术栈

.NET 8 · MQTTnet · Confluent.Kafka · OPC Foundation UA-.NETStandard · System.Text.Json

## 端口

`5000`（健康检查、适配器状态与辅助接口）

| 接口 | 说明 |
| --- | --- |
| `GET /health` | 就绪探针（MQTT / Kafka / 进程） |
| `GET /health/live` | 存活探针 |
| `GET /api/adapters` | 已配置工业协议适配器的运行状态（不含凭据） |

## 快速开始

```bash
cd mes-device-gateway/src/MesDeviceGateway
dotnet run          # 或 make dotnet-gateway
```

前提：EMQX（1883）与 Kafka（9092）已运行（`npm run dev` 启动本地全套，或 `make docker` 仅启动基础设施）。EMQX 已强制认证（禁止匿名），网关必须提供 `mes-gateway` 凭据。

## 配置（appsettings.json / Gateway__* 环境变量）

```jsonc
{
  "Gateway": {
    "MqttServer": "localhost",
    "MqttPort": 1883,
    "MqttUsername": "mes-gateway",   // 本地由 scripts/dev.mjs 注入；可通过 Gateway__MqttUsername 覆盖
    "MqttPassword": "",              // 无默认值；通过 Gateway__MqttPassword 注入（与 MQTT_GATEWAY_PASSWORD 相同）
    "KafkaBootstrapServers": "localhost:9092",
    "AdapterConfigFile": "",         // 可选：复用模板 JSON 文件路径
    "Adapters": []                   // 内联 Modbus TCP / OPC UA / SECS/GEM 适配器
  }
}
```

> MQTT 凭据不再提供默认值，Broker 已拒绝匿名连接。生产环境通过
> `Gateway__MqttUsername=mes-gateway` 与 `Gateway__MqttPassword=<MQTT_GATEWAY_PASSWORD>`（或 `MES_Gateway__*`）注入；本地 `npm run dev` 会自动映射 `MQTT_GATEWAY_PASSWORD`。该账号仅允许订阅 `mes/device/+/data` 与 `mes/device/+/status`。

## 工业协议适配器

适配器为可选功能，模板中默认禁用。每个适配器按自身周期轮询一台设备，并复用与 MQTT 遥测相同的清洗 / 去重 / Kafka 管道；单台不可达 PLC 不会阻塞 MQTT 接入或其他适配器。

### 配置模板

可复用模板位于 [`templates/`](templates/README.zh-CN.md)：

- `templates/modbus-tcp-plc.json` — PLC 保持寄存器 / 线圈映射
- `templates/opc-ua-cell.json` — OPC UA 单元 NodeId 映射
- `templates/secs-gem-tool.json` — SECS/GEM 设备 SVID 映射
- `templates/mixed-line.json` — Modbus TCP + OPC UA + SECS/GEM 混合产线
- `templates/local-wpf-simulator.json` — 连接 WPF 模拟器 Modbus TCP / HSMS 端点的本地测试配置

两种使用方式：

1. 将适配器对象复制到 `appsettings.json` 的 `Gateway:Adapters`（或通过 `Gateway__Adapters__0__*` 环境变量绑定）。
2. 将 `Gateway:AdapterConfigFile`（`Gateway__AdapterConfigFile`）指向模板文件。相对路径先按进程工作目录解析，再按应用目录解析；加载结果会追加到内联 `Adapters`。

修改主机 / 寄存器 / NodeId / SVID 映射后，将 `"Enabled"` 设为 `true`。请勿把凭据写入 JSON 文件，应通过 `Gateway__Adapters__0__OpcUa__Password` 等环境变量或 user-secrets 注入。

### Modbus TCP 说明

- 地址格式：配合 `RegisterType` 的 0 基偏移、显式前缀（`HR:0`、`IR:10`、`COIL:2`、`DI:3`）或 5 位参考地址（`40001`、`30001`、`10001`、`00001`）。
- `DataType`：`UInt16`、`Int16`、`UInt32`、`Int32`、`Float32`；`SwapWords` 用于低字在前的 PLC 布局。
- 线圈 / 离散输入读取输出数值 `0` / `1`。

### OPC UA 说明

- `EndpointUrl` 必须为 `opc.tcp://`；`SecurityMode` 支持 `None`、`Sign`、`SignAndEncrypt`。
- 网关在系统临时目录 `virtual-path-mes/device-gateway/pki` 维护自身应用证书，并在评估场景自动信任证书；生产环境请显式配置并信任证书。
- 非数值或状态码异常的 NodeId 会被跳过；仅当没有任何有效数值时才判定本次轮询失败。

### SECS/GEM 说明

- 支持 HSMS-SS `Active`（网关连接设备）与 `Passive`（网关监听设备连接）模式。
- 当前基线范围：Select / Linktest、S1F3 / S1F4 状态轮询，WPF 模拟器端点支持 S1F1 -> S1F2。事件驱动的 S6F11 采集与完整 GEM Host 功能暂未实现。
- 请求超时使用适配器 `TimeoutMs`；`T3Ms` / `T5Ms` / `T6Ms` 作为设备调优配置项保留。

## 目录结构

```
src/MesDeviceGateway/                    # 宿主：服务组装、健康检查、状态接口、配置校验
├── Program.cs
├── Config/                              # 网关配置
├── Protocols/                           # 适配器加载器、校验器、工厂
├── Services/                            # MQTT、Kafka、清洗、心跳、适配器宿主
└── appsettings.json
src/MesDeviceGateway.Contracts/          # 适配器契约、配置模型、遥测 DTO
src/MesDeviceGateway.Adapters.ModbusTcp/ # Modbus TCP 客户端与适配器
src/MesDeviceGateway.Adapters.OpcUa/     # OPC UA 适配器
src/MesDeviceGateway.Adapters.SecsGem/   # HSMS-SS / SECS-II 适配器
src/MesDeviceProtocols/                  # 共享 SECS-II 编解码与 HSMS 帧编解码
templates/                               # 可复用边缘网关配置模板
tests/MesDeviceGateway.Tests/            # 协议、配置与模板测试
```

## 测试

```bash
dotnet test mes-device-gateway/MesDeviceGateway.sln
```

覆盖 Modbus 地址解析与假服务器轮询、SECS-II 编解码与假 HSMS S1F3/S1F4 轮询、配置校验、模板校验与 OPC UA 数值转换。

## 相关文档

- [设备连接指南](../docs/DEVICE_CONNECTIVITY.zh-CN.md)
- [集成架构方案](../docs/INTEGRATION_ARCHITECTURE.zh-CN.md)
- [适配器模板](templates/README.zh-CN.md)
- [设备模拟器](../mes-device-simulator-wpf/README.zh-CN.md)
- [部署文档](../docs/DEPLOYMENT.zh-CN.md)
- [开发指南](../docs/DEVELOPMENT.zh-CN.md)

*最后更新: 2026-12-22*

---

## 示例适配器插件

`src/MesDeviceGateway.Adapters.Sample` 是 `IDeviceProtocolAdapter` 的参考实现（协议键 `sample`），产生确定性的正弦波遥测数据。可复制该工程作为新协议模板，在 `AdapterConfigValidator` 与 `ProtocolAdapterFactory` 中注册协议，并参考默认禁用的 `templates/sample-adapter.json` 配置示例；测试位于 `tests/MesDeviceGateway.Tests/SampleAdapterTests.cs`。
