**English** | [简体中文](README.zh-CN.md)

# mes-device-gateway — Device Data Gateway (.NET)

Device data channel: MQTT message ingestion → Kafka forwarding.

## Responsibilities

- Subscribe to device telemetry/alarm topics from the EMQX MQTT broker
- Parse device payloads and forward them to Kafka (`mes-device-data` and other topics) for mes-dashboard consumption
- Configured via `appsettings.json` (overridable with `Gateway__*` environment variables; legacy `MES_Gateway__*` prefix is also supported)

## Tech Stack

.NET 8 · MQTTnet · Confluent.Kafka

## Port

`5000` (health check and other auxiliary endpoints)

## Quick Start

```bash
cd mes-device-gateway/src/MesDeviceGateway
dotnet run          # or make dotnet-gateway
```

Prerequisites: EMQX (1883) and Kafka (9092) are running (`npm run dev` starts the local stack, or `make docker` starts infrastructure only). EMQX now requires authentication (no anonymous access), so the gateway must provide the `mes-gateway` credentials.

## Configuration (appsettings.json / Gateway__* environment variables)

```jsonc
{
  "Gateway": {
    "MqttServer": "localhost",
    "MqttPort": 1883,
    "MqttUsername": "mes-gateway",   // Injected locally by scripts/dev.mjs; override via Gateway__MqttUsername
    "MqttPassword": "",              // No default; injected via Gateway__MqttPassword (same value as MQTT_GATEWAY_PASSWORD)
    "KafkaBootstrapServers": "localhost:9092"
  }
}
```

> MQTT credentials no longer have built-in defaults and anonymous access is rejected by the broker. In production inject
> `Gateway__MqttUsername=mes-gateway` and `Gateway__MqttPassword=<MQTT_GATEWAY_PASSWORD>` (or `MES_Gateway__*`); local `npm run dev` maps `MQTT_GATEWAY_PASSWORD` automatically. The account is only allowed to subscribe to `mes/device/+/data` and `mes/device/+/status`.

## Directory Structure

```
src/MesDeviceGateway/
├── Program.cs       # Service wiring and startup
├── appsettings.json # Configuration
├── Mqtt/            # MQTT subscription and payload parsing
└── Kafka/           # Kafka producers
```

## Related Documentation

- [Device Simulator](../mes-device-simulator-wpf/README.md)
- [Development Guide](../docs/DEVELOPMENT.md)

*Last updated: 2026-12-22*
