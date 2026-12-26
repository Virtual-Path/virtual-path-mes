[English](INTEGRATION_ARCHITECTURE.md) | **简体中文**

# 集成架构与模块化方案

> 状态：**草案，待评审** · 最后更新：2026-12-22
>
> 实现说明：Phase 1 契约抽取与统一事件信封 Schema 已完成 —— `MesDeviceGateway.Contracts`、`MesDeviceGateway.Adapters.ModbusTcp`、`MesDeviceGateway.Adapters.OpcUa`、`MesDeviceGateway.Adapters.SecsGem` 已拆分为独立项目；`contracts/` 提供 JSON Schema 事件/负载契约与 pytest 校验；配置模板与 `/api/adapters` 行为保持不变。
>
> 相关文档：[设备连接指南](DEVICE_CONNECTIVITY.zh-CN.md) · [集成契约](../contracts/README.zh-CN.md) · [路线图](ROADMAP.zh-CN.md) · [开发指南](DEVELOPMENT.zh-CN.md) · [部署文档](DEPLOYMENT.zh-CN.md)

本文档定义 Virtual Path MES 集成层模块化的准备工作与目标架构：南向现场设备协议、北向业务系统连接器以及共享集成契约。

---

## 1. 目标与非目标

### 目标

- 让每个集成模块可以独立配置、测试和部署。
- 将协议 / SDK 细节封装在稳定契约之后，业务服务不直接依赖厂商库或连接器数据库。
- 提供统一的事件信封，以及身份、版本、幂等、时间、错误和审计的一致语义。
- 在拆分模块的同时保持现有设备网关行为、配置模板和 API 兼容。
- 在接入 ERP / WMS / PLM / SCADA 连接器之前建立安全、可观测性与 CI 基线。

### 非目标（第一阶段模块化）

- 运行时动态加载不受信任的第三方 DLL。
- 重写现有 Java 业务服务或更换默认技术栈（Spring Boot 3.3.13 + Spring Cloud 2023.0.6）。
- 一次性实现全部北向连接器。
- 替换 MQTT、Kafka、Redis 或 InfluxDB。

---

## 2. 当前集成资产盘点

| 领域 | 当前实现 | 位置 | 说明 |
| --- | --- | --- | --- |
| MQTT 接入 | EMQX 订阅并将遥测/状态转发到 Kafka | `mes-device-gateway/src/MesDeviceGateway` | `mes-gateway` 认证账号，ACL 限定主题 |
| Modbus TCP | 功能码 01/02/03/04 主站轮询，缩放 / 偏移 / 字序交换 | `mes-device-gateway` | Phase 0 内置于网关宿主 |
| OPC UA | 官方 OPC Foundation 客户端，NodeId 读取，可选安全模式 | `mes-device-gateway` | Phase 0 内置于网关宿主 |
| SECS/GEM | HSMS-SS Active/Passive、Select/Linktest、S1F3/S1F4 轮询 | `mes-device-gateway` | Phase 0 内置于网关宿主 |
| 共享二进制编解码 | SECS-II 编解码、HSMS 帧编解码 | `mes-device-gateway/src/MesDeviceProtocols` | 已是独立项目 |
| 设备网关契约 | `AdapterConfig`、`IDeviceProtocolAdapter`、遥测/状态 DTO | `mes-device-gateway` | Phase 1 抽取到 `MesDeviceGateway.Contracts` |
| 设备模拟器 | WPF 模拟器 + 抽取的 `MesDeviceSimulator.Core` | `mes-device-simulator-wpf` | 提供 HTTP/MQTT 以及本地 Modbus TCP、HSMS-SS 端点 |
| 设备协议字段 | `dash_device_status.protocol`（`V22`） | `mes-dashboard`、`mes-frontend` | 存储 `MQTT` / `MODBUS_TCP` / `OPC_UA` / `SECS_GEM` / `HTTP` / 自定义 |
| 遥测管道 | `DataCleanseService` -> Kafka `mes-device-data` / `mes-alarm-event` | `mes-device-gateway`、`mes-dashboard` | MQTT 与工业适配器共用 |
| 业务 API | 经 Spring Cloud Gateway 的 JWT REST API + 限定范围 `mes_pat_` API 令牌 | `mes-gateway`、Java 服务 | API 令牌（`V23`）、OpenAPI 聚合、统一审计日志 |
| 对外事件推送 | 事务型 Outbox + 签名 Webhook 投递（`V25`） | `mes-auth`、`mes-common` | `workorder.*` 事件、重试/DEAD、重放界面；详见 `docs/WEBHOOKS.zh-CN.md` |
| AI 提供商 | 可插拔智谱AI / OpenAI 兼容 / Ollama / mock 提供商 | `mes-ai-service` | 预测性维护、知识库界面、指标与评估工具已交付；详见 `docs/AI_OPERATIONS.zh-CN.md` |

---

## 3. 目标架构

```mermaid
flowchart LR
    subgraph South["南向 / OT"]
        DEV["PLC · CNC · 传感器 · SECS/GEM 设备"]
        SIM["WPF / 无头模拟器"]
    end

    subgraph Connectors["连接器模块"]
        MQTT["MQTT 连接器"]
        MB["Adapters.ModbusTcp"]
        UA["Adapters.OpcUa"]
        SECS["Adapters.SecsGem"]
        NORTH["北向连接器<br/>ERP · WMS · PLM · SCADA（后续）"]
    end

    subgraph Runtime["集成运行时"]
        GW["设备网关宿主 :5000"]
        INT["集成 Worker / 服务（可选）"]
        CLEAN["DataCleanseService<br/>校验 · 去重 · 心跳"]
        CONTRACT["Contracts<br/>信封 · Schema · 幂等"]
    end

    subgraph Platform["MES 平台"]
        K["Kafka"]
        API["Spring Cloud Gateway :9090"]
        SVC["Java 业务服务"]
        OBS["日志 · /api/adapters · 指标 · 审计"]
    end

    DEV --> MQTT & MB & UA & SECS
    SIM --> MQTT & MB & SECS
    MQTT & MB & UA & SECS --> GW
    GW --> CLEAN --> K --> SVC
    NORTH <--> INT
    INT <--> K
    INT <--> API
    CONTRACT -.-> GW
    CONTRACT -.-> INT
    GW & INT --> OBS
```

### 分层模型

1. **契约层** — 共享适配器接口、配置模型、统一事件信封、Schema、校验辅助和版本规则。
2. **连接器层** — 每个协议或外部系统一个项目（后续可为可选容器 / Worker）。连接器负责协议 SDK、映射和连接生命周期，不直接写业务服务数据库。
3. **运行时层** — 网关 / 集成宿主负责配置加载、依赖注入 / 组装、生命周期监督、重试、背压、健康检查与状态接口。
4. **治理层** — 模板、配置校验、密钥注入、权限、审计、契约测试、文档与兼容策略。

### 模块化路径

先采用**仓库内模块项目 + 配置驱动注册**（Phase 1）。当某个连接器存在重型或冲突 SDK 依赖、独立发布节奏或更强隔离需求时，再拆为**独立连接器进程 / 容器**。动态 DLL 插件加载在出现明确需求并具备签名包与版本管理机制后再评估。

---

## 4. 统一集成契约

### 4.1 事件信封（草案）

外部连接器与未来事件消费者应使用带版本的信封。现有设备网关消息结构保持向后兼容，可在内部映射为该信封。

```json
{
  "eventId": "uuid",
  "eventType": "device.telemetry",
  "schemaVersion": 1,
  "occurredAt": "2026-12-22T08:00:00Z",
  "source": {
    "system": "mes-device-gateway",
    "protocol": "MODBUS_TCP",
    "siteId": "plant-1",
    "deviceId": "DEV-PLC-001"
  },
  "correlationId": "uuid",
  "idempotencyKey": "DEV-PLC-001|1766390400000|sha256",
  "payload": {
    "temperature": 45.6,
    "speed": 1200
  }
}
```

约定：

- `eventType` 使用点分隔的领域与动作（`device.telemetry`、`device.status`、`alarm.created`、`workorder.updated`、`quality.inspected`、`inventory.changed`）。
- 同一主版本内 `schemaVersion` 只做向后兼容扩展；破坏性变更需要新版本并双写过渡。
- `occurredAt` 使用 UTC ISO-8601。无时区的设备报文时间戳由网关按一致规则解释并以 UTC 存储。
- 同一源事件的 `idempotencyKey` 必须确定且可复现；消费者重复收到相同 key 时应幂等忽略。
- `correlationId` 贯穿 HTTP 调用、Kafka 消息头/消息体与日志。
- 单位在契约中明确（`temperature` °C、`speed` rpm、`pressure` MPa、`power` kW）或随指标元数据携带。

### 4.2 设备适配器契约

`MesDeviceGateway.Contracts` 负责：

- `IDeviceProtocolAdapter`（`ConnectAsync`、`PollAsync`、`DisposeAsync`、`IsConnected`）
- `AdapterConfig` 及各协议配置项
- `DeviceDataMessage` / `DeviceStatusMessage` DTO

适配器模块负责：

- 协议客户端 / 编解码实现
- 协议专属校验规则
- 指标解码与缩放
- 可选能力元数据（协议键、支持的指标类型、配置 Schema）

网关宿主负责：

- 配置加载（`Gateway:Adapters`、`Gateway:AdapterConfigFile`）
- 校验编排与状态注册
- 重连 / 退避监督
- `DataCleanseService` / Redis 心跳 / Kafka 生产者
- `/health`、`/api/adapters`

### 4.3 错误、重试与幂等约定

- 连接器故障相互隔离：单个适配器失败不会阻塞其他适配器或 MQTT 接入。
- 重试采用有界指数退避；请求必须设置明确超时。
- Kafka 消费者使用消费组、至少一次投递，并通过幂等键去重；失败记录在有限重试后进入死信主题。
- HTTP 连接器使用超时 + 带幂等键的重试；写操作需要显式确认与审计。
- 返回给用户的错误遵循现有 `Result` 信封（`code`、`message`、`data`），不得泄露堆栈、密钥或 SQL。

---

## 5. 模块边界与仓库结构

Phase 1 设备网关目标结构：

```text
mes-device-gateway/
├── src/MesDeviceGateway/                    # 宿主：配置、监督、健康检查、状态
├── src/MesDeviceGateway.Contracts/          # 适配器契约、配置模型、DTO
├── src/MesDeviceGateway.Adapters.ModbusTcp/
├── src/MesDeviceGateway.Adapters.OpcUa/
├── src/MesDeviceGateway.Adapters.SecsGem/
├── src/MesDeviceProtocols/                  # 共享二进制编解码
├── templates/                               # 可复用配置模板
└── tests/MesDeviceGateway.Tests/            # 适配器、配置、契约测试
```

未来北向集成（Phase 1 之后）可作为独立 Maven 模块或独立 Worker，例如 `mes-integration`：

```text
mes-integration/
├── contracts/                               # 事件信封 Schema、映射模型
├── connectors/
│   ├── erp/                                 # ERP 连接器模块
│   ├── wms/                                 # WMS 连接器模块
│   └── webhook/                             # 出站 Webhook 投递
└── runtime/                                 # 调度、重试、DLQ、审计
```

边界规则：

- 连接器只能依赖 `Contracts` 与共享编解码库，不能依赖其他连接器。
- 业务服务提供稳定 API 或消费 Kafka 事件；连接器不得直接读写业务表。
- 每个连接器独立配置，启动时校验，并使用密钥引用而非内联凭据。
- 每个连接器必须配套模板、测试与双语文档。

---

## 6. 配置与密钥

- 保持 `Gateway:Adapters` / `Gateway:AdapterConfigFile` 与现有模板兼容。
- 每个适配器条目包含唯一 `Id`、`Protocol`、`DeviceId`、轮询/超时参数及协议配置。
- 通过 `Gateway__Adapters__<index>__<path>`（或 `MES_Gateway__*`）进行环境变量覆盖；未来连接器应在各自配置根下沿用同样的层级约定。
- 密钥（OPC UA 密码、ERP 凭据、API Token）通过环境变量、Docker secrets 或 `dotnet user-secrets` / 密钥管理服务注入，绝不提交到 JSON 文件。
- 启动校验必须快速失败并给出明确字段路径；可选的非法适配器只跳过自身并记录可操作的错误日志。

---

## 7. 安全与合规基线

- OT/IT 网络分段：只暴露必要的网关 / 连接器端口；MQTT 1883 默认绑定回环地址，除非局域网设备接入并启用 TLS / 防火墙控制。
- 生产环境优先使用 OPC UA `Sign` / `SignAndEncrypt` 并信任证书；仅在隔离评估网络使用 `None`。
- 连接器默认只读轮询；写入 / 控制命令需要显式权限、确认与审计。
- 在外部系统调用 MES API 前引入限定范围的 API Token / 服务账号，支持过期、吊销与最小权限。
- 记录连接器配置变更、人工命令与外部写操作的审计事件。
- 审查第三方 SDK 许可证与漏洞（OPC UA .NET Standard、MQTTnet、Confluent.Kafka、未来 ERP/WMS SDK）；CI 保持依赖扫描与 SBOM。
- 错误与日志脱敏，不暴露凭据或原始堆栈。

---

## 8. 可观测性与运维

- 结构化日志包含 `connectorId`、`protocol`、`deviceId` 与 `correlationId`。
- 现有 `GET /api/adapters` 作为基线状态接口；后续扩展每连接器健康、最近成功/失败时间、错误计数与积压。
- 健康接口区分存活与就绪；未启用的可选连接器不应导致整个网关不健康。
- 跟踪吞吐、丢弃/失败数、重连次数与队列深度；后续阶段引入 OpenTelemetry 链路/指标与 Prometheus/Grafana 示例。
- 优雅停机：停止轮询、排空有界队列、刷新 Kafka、关闭协议会话。

---

## 9. 测试与 CI 策略

| 层级 | 必需检查 |
| --- | --- |
| 契约 / Schema | JSON Schema 校验、序列化兼容、信封版本测试 |
| 适配器模块 | 编解码/解码器单测、假服务器/客户端测试、配置校验测试 |
| 网关宿主 | 配置加载、模板校验、状态注册、重连/退避行为 |
| 模拟器 | 核心引擎测试 + 针对 Modbus TCP / HSMS 端点的端到端适配器测试 |
| 集成 | 跨服务连接器行为使用 Compose 冒烟 profile（Kafka/EMQX/MySQL） |
| 前端 | lint、类型检查、单测与生产构建 |
| 文档 | 双语配对、语言切换与本地链接检查（`npm run docs:check`） |

CI 必须在每次变更时运行 .NET 网关与模拟器核心测试（`Device gateway & simulator core tests` 任务），并保留现有后端/前端/AI/文档检查。

---

## 10. 分阶段计划

| 阶段 | 交付物 | 退出标准 |
| --- | --- | --- |
| **Phase 0：准备** | 本架构文档、集成盘点、契约草案、开放决策评审 | 范围与模块边界确认；创建待办 Issues |
| **Phase 1：契约抽取** | `MesDeviceGateway.Contracts` 项目；适配器拆分为独立项目；宿主引用模块；测试与模板保持通过 | 网关构建/测试通过；配置模板不变；`/api/adapters` 行为保持 |
| **Phase 2：集成基础能力（已交付）** | 限定范围 API Token、审计日志基础、Outbox/Webhook 投递、统一事件 Schema 测试 | 外部系统可安全认证、审计并接收签名事件 |
| **Phase 3：首个北向连接器（待实现）** | 一个 ERP/WMS/SCADA 连接器，含映射模板、重试/幂等、审计与测试 | 在 Compose/模拟器环境完成端到端同步验证 |
| **Phase 4：运行时隔离与可观测性** | 可选连接器容器/Worker、指标/链路、DLQ 监控、部署示例 | 连接器可独立部署升级并配套运维手册 |

---

## 11. 待确认决策

Phase 2/3 之前需要确认：

1. **优先集成对象** — 继续优先设备协议（已在进行），还是优先具体北向系统（ERP / WMS / PLM / SCADA / QMS / Webhook）？
2. **连接器技术栈与归属** — 外部连接器采用 Java Spring Boot、.NET Worker 还是 Python；每个连接器由谁维护？
3. **只读还是写操作** — 哪些集成允许创建/更新业务数据或向设备下发控制命令？
4. **部署目标** — 单工厂 Docker Compose、边缘节点、多工厂还是 Kubernetes/Helm？
5. **插件模型** — 是否接受先做仓库内模块项目 + 配置驱动注册，仅在需要时拆出独立进程连接器？
6. **身份与合规** — OIDC/SSO 提供商、API Token 要求、审计保留、数据驻留与第三方 SDK 约束。

---

## 12. 近期行动

1. 评审并确认本文档与第 11 节开放决策。
2. ~~完成 Phase 1：抽取 `MesDeviceGateway.Contracts`，将 Modbus TCP / OPC UA / SECS-GEM 适配器拆分为独立项目。~~ 已于 2026-12-22 完成，配置模板与测试保持通过。
3. ~~起草统一事件信封 JSON Schema 并添加契约测试。~~ 已于 2026-12-23 在 `contracts/` 完成（事件信封、设备遥测/状态负载 Schema、示例与 18 个 pytest 契约测试，并接入 CI）。
4. 将 Phase 2/3 交付项拆分为关联路线图 Issue #75、#77 的 GitHub Issues。
