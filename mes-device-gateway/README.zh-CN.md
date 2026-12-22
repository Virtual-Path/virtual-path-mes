[English](README.md) | **简体中文**

# mes-device-gateway — 设备数据网关（.NET）

MQTT 消息接入 → Kafka 转发的设备数据通道。

## 职责

- 订阅 EMQX MQTT Broker 的设备遥测/告警主题
- 解析设备报文，转发到 Kafka（`mes-device-data` 等主题）供 mes-dashboard 消费
- 配置通过 `appsettings.json`（环境变量 `Gateway__*` 可覆盖；同时兼容历史 `MES_Gateway__*` 前缀）

## 技术栈

.NET 8 · MQTTnet · Confluent.Kafka

## 端口

`5000`（健康检查等辅助端点）

## 快速开始

```bash
cd mes-device-gateway/src/MesDeviceGateway
dotnet run          # 或 make dotnet-gateway
```

前置：EMQX（1883）与 Kafka（9092）已启动（`npm run dev` 可一键启动本地全套环境，或 `make docker` 仅启动基础设施）。EMQX 现已强制认证（禁止匿名），设备网关必须提供 `mes-gateway` 凭据。

## 配置（appsettings.json / 环境变量 Gateway__*）

```jsonc
{
  "Gateway": {
    "MqttServer": "localhost",
    "MqttPort": 1883,
    "MqttUsername": "mes-gateway",   // 本地由 scripts/dev.mjs 注入；可通过 Gateway__MqttUsername 覆盖
    "MqttPassword": "",              // 无默认值；通过 Gateway__MqttPassword 注入（与 MQTT_GATEWAY_PASSWORD 相同）
    "KafkaBootstrapServers": "localhost:9092"
  }
}
```

> MQTT 凭据不再内置默认值，且 Broker 已拒绝匿名连接。生产环境必须通过
> `Gateway__MqttUsername=mes-gateway` 与 `Gateway__MqttPassword=<MQTT_GATEWAY_PASSWORD>`（或 `MES_Gateway__*`）注入；本地 `npm run dev` 会自动把 `MQTT_GATEWAY_PASSWORD` 映射为 `Gateway__MqttPassword`。该账号仅允许订阅 `mes/device/+/data` 与 `mes/device/+/status`。

## 目录结构

```
src/MesDeviceGateway/
├── Program.cs       # 服务装配与启动
├── appsettings.json # 配置
├── Mqtt/            # MQTT 订阅与报文解析
└── Kafka/           # Kafka 生产者
```

## 相关文档

- [设备模拟器](../mes-device-simulator-wpf/README.zh-CN.md)
- [开发指南](../docs/DEVELOPMENT.zh-CN.md)

*最后更新: 2026-12-22*
