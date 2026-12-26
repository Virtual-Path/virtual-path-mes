[English](DEVICE_CONNECTIVITY.md) | **简体中文**

# 设备连接与工业协议适配器指南

本文档说明 Virtual Path MES 的设备连接层：.NET 8 设备网关如何接入 MQTT 遥测、如何通过内置工业协议适配器轮询 PLC / 传感器 / 工艺设备，以及如何使用 WPF 模拟器在本地完成端到端测试。

相关文档：

- [mes-device-gateway README](../mes-device-gateway/README.zh-CN.md)
- [集成架构方案](INTEGRATION_ARCHITECTURE.zh-CN.md)
- [边缘网关配置模板](../mes-device-gateway/templates/README.zh-CN.md)
- [WPF 设备模拟器](../mes-device-simulator-wpf/README.zh-CN.md)
- [部署文档](DEPLOYMENT.zh-CN.md) · [开发指南](DEVELOPMENT.zh-CN.md)

---

## 1. 架构

```mermaid
flowchart LR
    subgraph Field["现场设备"]
        MQTT["MQTT 设备 / WPF 模拟器"]
        MB["Modbus TCP PLC / 远程 I/O"]
        UA["OPC UA 服务器 / 单元控制器"]
        SECS["SECS/GEM 设备（HSMS-SS）"]
    end

    subgraph GW[".NET 8 设备网关 :5000"]
        MQTTC["MqttConsumerService"]
        ADAPT["IndustrialAdapterHostedService<br/>Modbus TCP · OPC UA · SECS-GEM"]
        CLEAN["DataCleanseService<br/>校验 · 去重 · 心跳"]
        KAFKA["KafkaProducerService"]
        STATUS["GET /api/adapters"]
    end

    subgraph Platform["平台"]
        K["Kafka<br/>mes-device-data · mes-alarm-event"]
        D["mes-dashboard"]
        REDIS[("Redis 心跳")]
    end

    MQTT --> MQTTC --> CLEAN
    MB --> ADAPT
    UA --> ADAPT
    SECS --> ADAPT
    ADAPT --> CLEAN
    CLEAN --> REDIS
    CLEAN --> KAFKA --> K
    K --> D
    ADAPT -. 状态 .-> STATUS
```

核心特性：

- **可插拔适配器** — 每个适配器实现 `IDeviceProtocolAdapter`（`ConnectAsync`、`PollAsync`、`DisposeAsync`），由 `ProtocolAdapterFactory` 创建。
- **相互隔离** — 每个适配器运行在独立后台循环中并拥有独立重连退避；单台不可达 PLC 不会阻塞 MQTT 接入或其他适配器。
- **统一管道** — 适配器遥测转换为与 MQTT 相同的 `DeviceDataMessage` 结构，统一经过 `DataCleanseService`（校验、去重、Redis 心跳）与 `KafkaProducerService`。
- **按需启用** — 仅当适配器出现在 `Gateway:Adapters` 或通过 `Gateway:AdapterConfigFile` 加载时才会启动；模板默认 `"Enabled": false`。
- **可观测性** — `GET http://localhost:5000/api/adapters` 返回每个已配置适配器的连接状态、成功 / 失败次数、最近成功时间与最近错误（不含凭据）。
- **设备协议字段** — 看板服务将遥测来源保存到 `dash_device_status.protocol`（`MQTT`、`MODBUS_TCP`、`OPC_UA`、`SECS_GEM`、`HTTP` 或自定义编码）。网关适配器的 `dataType`（`modbus-tcp`、`opc-ua`、`secs-gem`）会自动映射，设备监控页显示协议徽标并支持在设备主数据弹窗中修改接入协议。

---

## 2. 支持的协议

| 协议 | 配置键 | 传输 | 已实现范围 | 主要限制 |
| --- | --- | --- | --- | --- |
| MQTT（原有） | — | EMQX 1883 | `mes/device/+/data`、`mes/device/+/status` | 需要 `mes-gateway` 凭据与 EMQX ACL |
| Modbus TCP | `modbus-tcp` | TCP 502（可配置） | 功能码 01 线圈、02 离散输入、03 保持寄存器、04 输入寄存器；UInt16 / Int16 / UInt32 / Int32 / Float32；缩放 / 偏移 / 字序交换 | 仅主站 / 客户端；暂不支持 Modbus RTU 串口与写入 |
| OPC UA | `opc-ua` | TCP 4840（可配置） | 通过官方 OPC Foundation 客户端读取 NodeId；匿名或用户名密码；None / Sign / SignAndEncrypt | 仅只读轮询；生产环境 PKI 证书需人工配置 |
| SECS/GEM | `secs-gem` | HSMS-SS over TCP 5000（可配置） | Active / Passive 模式、Select / Linktest、S1F3 / S1F4 状态轮询 | 暂未实现 S6F11 事件报告、报警、配方与完整 GEM Host 功能 |

---

## 3. 快速开始

### 3.1 使用可复用模板文件

```bash
cd mes-device-gateway/src/MesDeviceGateway
Gateway__AdapterConfigFile="../../templates/local-wpf-simulator.json" dotnet run
```

相对路径先按进程工作目录解析，再按应用目录解析；加载的适配器会追加到内联 `Gateway:Adapters`。

### 3.2 在 appsettings.json 中内联配置

```jsonc
{
  "Gateway": {
    "Adapters": [
      {
        "Id": "modbus-line1-plc",
        "Protocol": "modbus-tcp",
        "Enabled": true,
        "DeviceId": "DEV-PLC-001",
        "DeviceName": "Line 1 Main PLC",
        "PollIntervalMs": 2000,
        "TimeoutMs": 2000,
        "ModbusTcp": {
          "Host": "192.168.1.10",
          "Port": 502,
          "UnitId": 1,
          "RegisterType": "HoldingRegister",
          "Metrics": [
            { "Name": "temperature", "Address": "40001", "DataType": "Int16", "Scale": 0.1 },
            { "Name": "speed", "Address": "40002", "DataType": "UInt16" }
          ]
        }
      }
    ]
  }
}
```

### 3.3 环境变量覆盖

任意字段均可通过 `Gateway__Adapters__<index>__<path>` 覆盖（兼容历史 `MES_Gateway__*` 前缀）：

```bash
Gateway__Adapters__0__Enabled=true
Gateway__Adapters__0__ModbusTcp__Host=192.168.1.10
Gateway__Adapters__0__OpcUa__Password=change-me
```

> 请勿把密钥写入 JSON 文件或提交到版本库，应使用环境变量、Docker secrets 或 `dotnet user-secrets`。

---

## 4. 配置参考

### 4.1 AdapterConfig（通用）

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `Id` | string | 必填 | 适配器唯一标识，用于日志与 `/api/adapters` |
| `Protocol` | string | 必填 | `modbus-tcp`、`opc-ua` 或 `secs-gem` |
| `Enabled` | bool | `true` | 模板中为 `false`；设为 `true` 才会启动轮询 |
| `DeviceId` | string | 必填 | 写入 Kafka 的 MES 设备编码（1–32 位字母、数字、`_`、`-`） |
| `DeviceName` | string | `""` | 可选显示名称，用于日志 / 文档 |
| `PollIntervalMs` | int | `2000` | 轮询周期（毫秒，最小 100） |
| `TimeoutMs` | int | `2000` | 连接 / 请求超时（毫秒，最小 100） |
| `ModbusTcp` | object | — | `Protocol` 为 `modbus-tcp` 时必填 |
| `OpcUa` | object | — | `Protocol` 为 `opc-ua` 时必填 |
| `SecsGem` | object | — | `Protocol` 为 `secs-gem` 时必填 |

与适配器相关的网关级字段：

| 字段 | 说明 |
| --- | --- |
| `Gateway:AdapterConfigFile` | 可选：模板 JSON 文件路径（数组或 `{ "Adapters": [...] }`） |
| `Gateway:Adapters` | 内联适配器数组 |
| `Gateway:ChannelBufferSize` | 共享 Kafka 生产者 / MQTT 缓冲区大小 |
| `Gateway:DedupRetentionSeconds` | 适配器与 MQTT 遥测的去重窗口 |

### 4.2 ModbusTcp

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `Host` | string | `127.0.0.1` | PLC / 网关 IP 或主机名 |
| `Port` | int | `502` | Modbus TCP 端口 |
| `UnitId` | byte | `1` | Modbus 单元 / 从站 ID |
| `RegisterType` | string | `HoldingRegister` | 默认区域：`HoldingRegister`、`InputRegister`、`Coil`、`DiscreteInput` |
| `Metrics` | array | 必填 | 指标映射 |

`ModbusTcp.Metrics[]`：

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `Name` | string | 必填 | 遥测键名（如 `temperature`、`speed`、`pressure`、`power`） |
| `Address` | string | 必填 | 地址（格式见下表） |
| `DataType` | string | `UInt16` | `UInt16`、`Int16`、`UInt32`、`Int32`、`Float32`（线圈 / 离散输入读取时忽略） |
| `SwapWords` | bool | `false` | 32 位值交换两个 16 位字序 |
| `Scale` | double | `1` | 数值 = raw × `Scale` + `Offset` |
| `Offset` | double | `0` | 线性偏移 |
| `Unit` | string | `""` | 文档单位（不会作为独立字段发送） |

地址格式：

| 格式 | 示例 | 含义 |
| --- | --- | --- |
| 0 基偏移 | `0`、`12` | 适配器 `RegisterType` 区域内的偏移 |
| 前缀 | `HR:0`、`IR:10`、`COIL:2`、`DI:3` | 显式区域 + 偏移（覆盖 `RegisterType`） |
| 5 位参考地址 | `40001`、`30001`、`10001`、`00001` | 保持寄存器 0、输入寄存器 0、离散输入 0、线圈 0 |

32 位数值占用连续两个寄存器；`SwapWords: true` 用于低字在前的 PLC 布局，将第二个寄存器作为高字。

### 4.3 OpcUa

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `EndpointUrl` | string | 必填 | `opc.tcp://host:port` 端点 |
| `SecurityMode` | string | `None` | `None`、`Sign` 或 `SignAndEncrypt` |
| `SecurityPolicy` | string | `None` | `None` 或策略名 / URI：`Basic128Rsa15`、`Basic256`、`Basic256Sha256`、`Aes128_Sha256_RsaOaep`、`Aes256_Sha256_RsaPss`，或完整 `http://opcfoundation.org/UA/SecurityPolicy#...` URI |
| `Username` | string | `""` | 可选用户名 |
| `Password` | string | `""` | 可选密码（通过环境变量 / user-secrets 注入） |
| `ApplicationName` | string | `Virtual Path MES Device Gateway` | OPC UA 会话应用名 |
| `SessionTimeoutMs` | int | `30000` | 会话超时 |
| `Metrics` | array | 必填 | NodeId 映射 |

`OpcUa.Metrics[]`：`Name`（必填）、`NodeId`（必填，如 `ns=2;s=Cell1.CNC.Temperature`）、`Scale`、`Offset`、`Unit`。

行为说明：

- 每次轮询通过一次批量 `Read` 读取所有 NodeId；状态码异常或非数值的 NodeId 会被跳过。
- 仅当没有任何有效数值时本次轮询才判定失败，并进入适配器重连 / 退避循环。
- 网关在 `<temp>/virtual-path-mes/device-gateway/pki/`（`own`、`issuer`、`trusted`、`rejected`）维护客户端证书。评估场景启用 `AutoAcceptUntrustedCertificates`；生产环境请显式配置并信任证书，使用 `Sign` / `SignAndEncrypt`。
- `SecurityMode` 为 `Sign` 或 `SignAndEncrypt` 时，`SecurityPolicy` 不能为 `None`。

### 4.4 SecsGem

| 字段 | 类型 | 默认值 | 说明 |
| --- | --- | --- | --- |
| `Host` | string | `127.0.0.1` | 设备 IP / 主机名（Active）或监听地址（Passive） |
| `Port` | int | `5000` | HSMS TCP 端口 |
| `SessionId` | ushort | `0` | HSMS 会话 ID / SECS 设备 ID |
| `Mode` | string | `Active` | `Active`（网关连接设备）或 `Passive`（网关监听） |
| `T3Ms` | int | `45000` | SECS T3 回复超时配置 |
| `T5Ms` | int | `10000` | HSMS 连接 / Select 超时 |
| `T6Ms` | int | `5000` | HSMS 控制事务超时配置 |
| `Metrics` | array | 必填 | SVID 映射 |

`SecsGem.Metrics[]`：`Name`（必填）、`Svid`（必填，> 0）、`Scale`、`Offset`、`Unit`。

协议基线范围：

- HSMS-SS Active / Passive 连接与 Select / Linktest 握手。
- S1F3（Selected Equipment Status Request）-> S1F4（Selected Equipment Status Data）轮询。所有 SVID 在 16 位内时按 U2 编码，否则按 U4 编码。
- S1F4 值支持 ASCII、Binary、Boolean 与数值型 SECS-II 项；非数值项会被跳过，仅当没有数值时判定失败。
- 暂未实现：S6F11 事件报告、S2F17/S2F41 命令、报警、配方、Trace 数据与完整 GEM Host 功能。如需事件驱动采集，请扩展 `HsmsGemClient` / `SecsGemAdapter`。

---

## 5. 可复用模板

| 模板 | 协议 | 说明 |
| --- | --- | --- |
| `modbus-tcp-plc.json` | Modbus TCP | 保持寄存器 40001–40004 + 运行线圈 00001 |
| `opc-ua-cell.json` | OPC UA | `ns=2;s=Cell1.CNC.*` NodeId，`SecurityMode: None` |
| `secs-gem-tool.json` | SECS/GEM | Active 模式，SVID 1001–1004 |
| `mixed-line.json` | 混合 | 同一文件包含 Modbus TCP + OPC UA + SECS/GEM 适配器 |
| `local-wpf-simulator.json` | 本地测试 | Modbus TCP `127.0.0.1:1502` + HSMS-SS `127.0.0.1:5000` |

所有模板默认 `"Enabled": false`。复制粘贴与环境变量覆盖示例见 [templates/README.zh-CN.md](../mes-device-gateway/templates/README.zh-CN.md)。

---

## 6. 使用 WPF 模拟器进行本地端到端测试

WPF 模拟器提供本地协议端点，将模拟设备暴露给网关适配器：

1. 启动 WPF 模拟器并连接后端，勾选设备并开始模拟。
2. 在「协议模拟（边缘网关测试）」面板勾选 **Modbus TCP 从站**（默认 `1502`）和/或 **SECS/GEM HSMS 被动端**（默认 `5000`），点击「应用协议模拟」。界面顶部 `EN` / `中文` 按钮可随时切换模拟器中英文。
3. 使用本地模板启动网关：

   ```bash
   cd mes-device-gateway/src/MesDeviceGateway
   Gateway__AdapterConfigFile="../../templates/local-wpf-simulator.json" dotnet run
   ```

   在模板中启用两个适配器（或通过 `Gateway__Adapters__0__Enabled=true` / `Gateway__Adapters__1__Enabled=true` 覆盖）。
4. 检查状态：

   ```bash
   curl http://localhost:5000/api/adapters
   ```

5. 确认遥测进入 Kafka / 看板；设备 `DEV-SIM-MB-001` 与 `DEV-SIM-SECS-001` 应自动更新。

### WPF 模拟器映射

| 协议 | 映射 |
| --- | --- |
| Modbus TCP | 单元 ID 1 = 第一台模拟设备、2 = 第二台……；保持寄存器 `0` 温度×10（Int16）、`1` 转速、`2` 压力×100、`3` 功率×10；线圈 `0` = 运行中（`ONLINE`） |
| HSMS-SS | 第一台模拟设备 SVID `1001` 温度×10、`1002` 转速、`1003` 压力×100、`1004` 功率×10 |

WPF 模拟器不包含 OPC UA 服务器模拟；OPC UA 适配器请连接真实控制器或 OPC UA 示例服务器测试。

---

## 7. 新增协议适配器

1. 在 `AdapterConfig`（`mes-device-gateway/src/MesDeviceGateway/Config/AdapterConfig.cs`）中新增协议配置项。
2. 在 `Protocols/` 下实现 `IDeviceProtocolAdapter`（`ConnectAsync`、`PollAsync`、`DisposeAsync`）。
3. 在 `AdapterConfigValidator` 中补充校验，并在 `ProtocolAdapterFactory` 中增加协议分支。
4. 通过 `IndustrialAdapterHostedService` 复用 `DataCleanseService` / `KafkaProducerService`；不要在适配器内直接写 Kafka。
5. 在 `mes-device-gateway/templates/` 添加模板，同步更新中英文文档，并补充测试（编解码 / 假服务器 / 模板校验）。
6. 当网关与模拟器都需要共享二进制编解码时，将其放入 `MesDeviceProtocols`。

`IndustrialAdapterHostedService` 统一处理所有适配器的重连退避、状态注册与日志。

---

## 8. 安全检查清单

- OPC UA 密码及其他密钥通过环境变量、Docker secrets 或 `dotnet user-secrets` 注入，切勿提交到模板或 appsettings 文件。
- MQTT 1883 默认仅绑定 `127.0.0.1`，除非局域网设备接入并启用 TLS / 防火墙控制。
- 生产环境优先使用 OPC UA `Sign` / `SignAndEncrypt` 并信任证书；仅在隔离评估网络中使用 `None`。
- 将 PLC、OPC UA 服务器与 HSMS 设备部署在分段的 OT 网络中，仅暴露网关主机与轮询所需端口。
- 网关适配器为只读轮询客户端，不写寄存器、不调用 OPC UA 方法、不发送 SECS 命令。
- `GET /api/adapters` 仅暴露运行状态（不含主机、凭据或报文）；请在网络层保护网关管理端口。

---

## 9. 故障排查

| 现象 | 可能原因 | 处理方式 |
| --- | --- | --- |
| `/api/adapters` 为空 | 未加载适配器或 `Enabled: false` | 检查 `Gateway:Adapters` / `Gateway:AdapterConfigFile` 并启用适配器 |
| 日志出现 `Skipping invalid adapter ...` | 校验失败（缺少指标、地址 / NodeId / URL 错误） | 查看错误列表；使用 `dotnet test` 或模板校验测试检查 |
| Modbus 返回 `Illegal Data Address`（0x02） | 地址、区域或单元 ID 错误 | 核对 5 位参考地址与 0 基偏移、`RegisterType` / `UnitId` |
| Modbus 超时 | 防火墙、IP / 端口错误、PLC 不可达 | 检查 TCP 连通性；调整 `TimeoutMs` 与 `PollIntervalMs` |
| Modbus 32 位数值异常 | 字序不匹配 | 切换 `SwapWords` 并确认 `DataType` |
| OPC UA 连接失败 | 端点 URL、安全模式 / 策略不匹配、证书不受信任 | 检查 `opc.tcp://` URL、服务器端点列表、`SecurityMode` / `SecurityPolicy` 与证书信任 |
| OPC UA 读取无数据 | NodeId 错误或值非数值 | 检查 NodeId 语法与服务器状态码，可使用 OPC UA 客户端验证 |
| SECS/GEM Select 被拒绝 / 超时 | 端口错误、Active/Passive 不匹配、会话 ID 冲突 | 确认设备 HSMS 模式与 `Mode` / `SessionId`；检查防火墙与 `T5Ms` |
| SECS/GEM 轮询无数据 | SVID 不匹配或 S1F4 值非数值 | 对照设备状态变量列表检查配置的 `Svid` |
| 网关健康但无适配器数据 | 适配器已连接但轮询失败或 Kafka 入队超时 | 查看 `/api/adapters` 的失败计数 / `LastError` 与网关日志 |

常用命令：

```bash
# 网关与共享协议测试
dotnet test mes-device-gateway/MesDeviceGateway.sln

# 模拟器核心与端到端适配器测试
dotnet test mes-device-simulator-wpf/MesDeviceSimulator.Core.Tests/MesDeviceSimulator.Core.Tests.csproj

# 网关健康与适配器状态
curl http://localhost:5000/health
curl http://localhost:5000/api/adapters
```
