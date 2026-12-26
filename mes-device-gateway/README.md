**English** | [简体中文](README.zh-CN.md)

# mes-device-gateway - Device Data Gateway (.NET)

Field device connectivity layer: MQTT message ingestion plus built-in industrial protocol adapters (Modbus TCP, OPC UA, SECS/GEM), all forwarded to Kafka for mes-dashboard consumption.

## Responsibilities

- Subscribe to device telemetry/alarm topics from the EMQX MQTT broker (`mes/device/+/data`, `mes/device/+/status`)
- Poll field devices through configurable industrial adapters:
  - **Modbus TCP** — read function codes 01/02/03/04 and write function codes 05 (single coil) / 06 (single register) / 16 (multiple registers), UInt16 / Int16 / UInt32 / Int32 / Float32, scaling / offset / word swap
  - **OPC UA** — official OPC Foundation client, NodeId reads and writes, optional username/password and Sign / SignAndEncrypt security
  - **SECS/GEM (HSMS-SS)** — Active or Passive mode, Select / Linktest handshake, S1F3 / S1F4 status variable polling (read-only: write commands return `unsupported`)
- Parse device payloads and forward them to Kafka (`mes-device-data` and other topics) for mes-dashboard consumption
- Execute write commands from mes-dashboard (`POST /api/commands`) with idempotency, optional read-back and a clear `unsupported` answer for read-only protocols
- Record device online heartbeats in Redis (graceful degradation when Redis is unavailable)
- Expose health, adapter status and command endpoints on port `5000`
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
| `POST /api/commands` | Execute a write command `{idempotencyKey, deviceId, address, dataType, value, readBack?}` → `{accepted, acked, value, readbackValue, error}` |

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
  Prefix-qualified addresses accept both 0-based offsets (`holding:5` → offset 5) and 5-digit references (`holding:40001` → offset 0, `holding:40011` → offset 10, `coil:00001` → coil 0), which is the notation used by MES dispatch commands and whitelist patterns.
- `DataType`: `UInt16`, `Int16`, `UInt32`, `Int32`, `Float32`; `SwapWords` handles low-word-first PLC layouts (writes always use high-word-first, matching the default decode order).
- Coil / discrete input reads produce `0` / `1` numeric values.

### OPC UA notes

- `EndpointUrl` must use `opc.tcp://`; `SecurityMode` supports `None`, `Sign`, `SignAndEncrypt`.
- The gateway keeps its own application certificate under the OS temp directory `virtual-path-mes/device-gateway/pki` and auto-accepts untrusted certificates for evaluation. For production, provision and trust certificates explicitly.
- Non-numeric / bad-status NodeIds are skipped; a poll fails only when no good numeric values are returned.

### SECS/GEM notes

- Supports HSMS-SS `Active` (gateway connects to equipment) and `Passive` (gateway listens for equipment) modes.
- Baseline scope: Select / Linktest, S1F3 / S1F4 status polling, S1F1 -> S1F2 in the WPF simulator endpoint. Event-driven S6F11 collection and full GEM host features are not implemented yet.
- Request timeout uses the adapter `TimeoutMs`; `T3Ms` / `T5Ms` / `T6Ms` are part of the config contract for equipment-specific tuning.

## Write Commands (`POST /api/commands`)

Used by mes-dashboard M6 parameter dispatch (whitelist / dry-run / approval / rollback live in mes-dashboard; the gateway routes, writes, reads back and deduplicates).

Request body: `{"idempotencyKey":"dsp-7-001","deviceId":"line-mes-01","address":"holding:40001","dataType":"UInt16","value":"50","readBack":true}` (`value` accepts a JSON string or number; `dataType` defaults to `UInt16`; `readBack` defaults to `true`).

Response body: `{"accepted":true,"acked":true,"value":"50","readbackValue":"50","error":null}`.

| HTTP status | Meaning |
| --- | --- |
| `200` | Acked by the device (`acked=true`; with `readBack` the point was read again and returned in `readbackValue`) |
| `400` | Invalid request (`idempotencyKey`/`deviceId`/`address`/`value` missing) or adapter rejected the point/value (read-only area, out-of-range value, unknown data type) |
| `404` | No adapter configured for the requested `deviceId` (matches `AdapterConfig.DeviceId` or adapter `Id`, case-insensitive) |
| `422` | Protocol does not support writes (SECS/GEM, sample adapter): `accepted=false`, `error` starts with `unsupported:` |
| `502` | The command reached the adapter but the write or read-back failed (Modbus exception, timeout, connection error, OPC UA bad status); `accepted=true, acked=false`, `error` carries the cause |

- **Idempotency**: acknowledgements for syntactically valid requests are remembered in a bounded in-memory cache (1024 entries, 10 min TTL, oldest-first eviction) keyed by `idempotencyKey`. A repeated key returns the previous acknowledgement and HTTP status without touching the device. Validation errors (`400`) and unknown devices (`404`) are not cached.
- **Adapter connection**: the live polling adapter registered by the hosted service is reused when it is connected; otherwise a transient adapter connection is opened for the command and disposed afterwards. Write support is checked before connecting, so read-only protocols never touch the network.
- **Modbus TCP writes**: coils use FC 05 (`1/true/on` → `0xFF00`, `0/false/off` → `0x0000`); `UInt16`/`Int16` use FC 06; `UInt32`/`Int32`/`Float32` use FC 16 with two registers, high word first. Discrete inputs and input registers are rejected as read-only. Read-back uses FC 01 (coil) or FC 03 (holding registers).
- **OPC UA writes**: `address` is a configured metric name or a raw NodeId (`ns=2;s=Line1.Speed`). The current node value is read first (best effort) to infer the server-side type; an explicit `dataType` (`Boolean`, `Int16`, `UInt16`, `Int32`, `UInt32`, `Int64`, `UInt64`, `Float`, `Double`, `String`) overrides it. Bad write status codes and read-back failures return `502`.
- **SECS/GEM**: generic point writes are out of scope for the baseline adapter (no S2F41/S10F3 host commands), so write commands return `422` with `unsupported: SECS/GEM equipment does not support point write commands in this gateway`.
- The endpoint is anonymous on the gateway's internal network, like the other auxiliary endpoints; restrict port `5000` to the MES backend in production.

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

The suite (72 tests) covers Modbus address parsing (including prefix + 5-digit references), fake-server polling and FC 05/06/16 writes with read-back, command routing / validation / idempotency cache / bounded eviction / unsupported protocols with an in-memory fake adapter, OPC UA value conversion and NodeId resolution, SECS-II encoding and fake-HSMS S1F3/S1F4 polling, config validation and template validation.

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
