**English** | [简体中文](README.zh-CN.md)

# mes-device-gateway - Device Data Gateway (.NET)

Field device connectivity layer: MQTT message ingestion plus built-in industrial protocol adapters (Modbus TCP, OPC UA, SECS/GEM), all forwarded to Kafka for mes-dashboard consumption.

## Responsibilities

- Subscribe to device telemetry/alarm topics from the EMQX MQTT broker (`mes/device/+/data`, `mes/device/+/status`)
- Poll field devices through configurable industrial adapters:
  - **Modbus TCP** — function codes 01/02/03/04, UInt16 / Int16 / UInt32 / Int32 / Float32, scaling / offset / word swap
  - **OPC UA** — official OPC Foundation client, NodeId reads, optional username/password and Sign / SignAndEncrypt security
  - **SECS/GEM (HSMS-SS)** — Active or Passive mode, Select / Linktest handshake, S1F3 / S1F4 status variable polling
- Parse device payloads and forward them to Kafka (`mes-device-data` and other topics) for mes-dashboard consumption
- Record device online heartbeats in Redis (graceful degradation when Redis is unavailable)
- Expose health and adapter status endpoints on port `5000`
- Configured via `appsettings.json` (overridable with `Gateway__*` environment variables; legacy `MES_Gateway__*` prefix is also supported)

## Tech Stack

.NET 8 · MQTTnet · Confluent.Kafka · OPC Foundation UA-.NETStandard · System.Text.Json

## Port

`5000` (health check, adapter status and auxiliary endpoints)

| Endpoint | Description |
| --- | --- |
| `GET /health` | Readiness probe (MQTT / Kafka / process) |
| `GET /health/live` | Liveness probe |
| `GET /api/adapters` | Runtime status of configured industrial adapters (no credentials) |

## Quick Start

```bash
cd mes-device-gateway/src/MesDeviceGateway
dotnet run          # or make dotnet-gateway
```

Prerequisites: EMQX (1883) and Kafka (9092) are running (`npm run dev` starts the local stack, or `make docker` starts infrastructure only). EMQX requires authentication (no anonymous access), so the gateway must provide the `mes-gateway` credentials.

## Configuration (appsettings.json / Gateway__* environment variables)

```jsonc
{
  "Gateway": {
    "MqttServer": "localhost",
    "MqttPort": 1883,
    "MqttUsername": "mes-gateway",   // Injected locally by scripts/dev.mjs; override via Gateway__MqttUsername
    "MqttPassword": "",              // No default; injected via Gateway__MqttPassword (same value as MQTT_GATEWAY_PASSWORD)
    "KafkaBootstrapServers": "localhost:9092",
    "AdapterConfigFile": "",         // Optional path to a reusable template JSON file
    "Adapters": []                   // Inline Modbus TCP / OPC UA / SECS/GEM adapters
  }
}
```

> MQTT credentials no longer have built-in defaults and anonymous access is rejected by the broker. In production inject
> `Gateway__MqttUsername=mes-gateway` and `Gateway__MqttPassword=<MQTT_GATEWAY_PASSWORD>` (or `MES_Gateway__*`); local `npm run dev` maps `MQTT_GATEWAY_PASSWORD` automatically. The account is only allowed to subscribe to `mes/device/+/data` and `mes/device/+/status`.

## Industrial Protocol Adapters

Adapters are optional and disabled by default in the templates. Each adapter polls one device on its own schedule and publishes metrics through the same cleansing / deduplication / Kafka pipeline as MQTT telemetry. One unreachable PLC never blocks MQTT ingestion or other adapters.

### Configuration templates

Reusable templates live in [`templates/`](templates/README.md):

- `templates/modbus-tcp-plc.json` — holding registers / coil mapping for a PLC
- `templates/opc-ua-cell.json` — NodeId mapping for an OPC UA cell
- `templates/secs-gem-tool.json` — SVID mapping for SECS/GEM equipment
- `templates/mixed-line.json` — mixed Modbus TCP + OPC UA + SECS/GEM line
- `templates/local-wpf-simulator.json` — local test against the WPF simulator's Modbus TCP / HSMS endpoints

Use either method:

1. Copy the adapter objects into `Gateway:Adapters` in `appsettings.json` (or bind via `Gateway__Adapters__0__*` environment variables).
2. Point `Gateway:AdapterConfigFile` (`Gateway__AdapterConfigFile`) to a template file. Relative paths are resolved from the process working directory first, then the application directory; loaded adapters are appended to inline `Adapters`.

After editing host / register / NodeId / SVID mappings, set `"Enabled": true`. Keep credentials out of JSON files: inject them through environment variables such as `Gateway__Adapters__0__OpcUa__Password` or user-secrets.

### Modbus TCP notes

- Address formats: 0-based offsets with `RegisterType`, explicit prefixes (`HR:0`, `IR:10`, `COIL:2`, `DI:3`) or 5-digit references (`40001`, `30001`, `10001`, `00001`).
- `DataType`: `UInt16`, `Int16`, `UInt32`, `Int32`, `Float32`; `SwapWords` handles low-word-first PLC layouts.
- Coil / discrete input reads produce `0` / `1` numeric values.

### OPC UA notes

- `EndpointUrl` must use `opc.tcp://`; `SecurityMode` supports `None`, `Sign`, `SignAndEncrypt`.
- The gateway keeps its own application certificate under the OS temp directory `virtual-path-mes/device-gateway/pki` and auto-accepts untrusted certificates for evaluation. For production, provision and trust certificates explicitly.
- Non-numeric / bad-status NodeIds are skipped; a poll fails only when no good numeric values are returned.

### SECS/GEM notes

- Supports HSMS-SS `Active` (gateway connects to equipment) and `Passive` (gateway listens for equipment) modes.
- Baseline scope: Select / Linktest, S1F3 / S1F4 status polling, S1F1 -> S1F2 in the WPF simulator endpoint. Event-driven S6F11 collection and full GEM host features are not implemented yet.
- Request timeout uses the adapter `TimeoutMs`; `T3Ms` / `T5Ms` / `T6Ms` are part of the config contract for equipment-specific tuning.

## Directory Structure

```
src/MesDeviceGateway/                    # Host: wiring, health, status endpoints, config validation
├── Program.cs
├── Config/                              # Gateway configuration
├── Protocols/                           # Adapter loader, validator, factory
├── Services/                            # MQTT, Kafka, cleansing, heartbeat, adapter host
└── appsettings.json
src/MesDeviceGateway.Contracts/          # Adapter contracts, config models, telemetry DTOs
src/MesDeviceGateway.Adapters.ModbusTcp/ # Modbus TCP client + adapter
src/MesDeviceGateway.Adapters.OpcUa/     # OPC UA adapter
src/MesDeviceGateway.Adapters.SecsGem/   # HSMS-SS / SECS-II adapter
src/MesDeviceProtocols/                  # Shared SECS-II codec and HSMS frame codec
templates/                               # Reusable edge gateway configuration templates
tests/MesDeviceGateway.Tests/            # Protocol, config and template tests
```

## Testing

```bash
dotnet test mes-device-gateway/MesDeviceGateway.sln
```

The suite covers Modbus address parsing and fake-server polling, SECS-II encoding and fake-HSMS S1F3/S1F4 polling, config validation, template validation and OPC UA value conversion.

## Related Documentation

- [Device Connectivity Guide](../docs/DEVICE_CONNECTIVITY.md)
- [Integration Architecture](../docs/INTEGRATION_ARCHITECTURE.md)
- [Adapter Templates](templates/README.md)
- [Device Simulator](../mes-device-simulator-wpf/README.md)
- [Deployment Guide](../docs/DEPLOYMENT.md)
- [Development Guide](../docs/DEVELOPMENT.md)

*Last updated: 2026-12-22*

---

## Sample Adapter Plugin

`src/MesDeviceGateway.Adapters.Sample` is a reference implementation of `IDeviceProtocolAdapter` (protocol key `sample`) producing deterministic sine-wave telemetry. Copy it as a template for new protocols, register the protocol in `AdapterConfigValidator` and `ProtocolAdapterFactory`, and see `templates/sample-adapter.json` for a disabled-by-default configuration example. Tests are in `tests/MesDeviceGateway.Tests/SampleAdapterTests.cs`.
