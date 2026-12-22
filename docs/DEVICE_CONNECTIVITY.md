**English** | [简体中文](DEVICE_CONNECTIVITY.zh-CN.md)

# Device Connectivity and Industrial Protocol Adapters

This guide covers the Virtual Path MES field-device connectivity layer: how the .NET 8 device gateway ingests MQTT telemetry, polls PLCs / sensors / process equipment through built-in industrial protocol adapters, and how to test the full path locally with the WPF simulator.

Related documents:

- [mes-device-gateway README](../mes-device-gateway/README.md)
- [Integration Architecture](INTEGRATION_ARCHITECTURE.md)
- [Edge Gateway Configuration Templates](../mes-device-gateway/templates/README.md)
- [WPF Device Simulator](../mes-device-simulator-wpf/README.md)
- [Deployment Guide](DEPLOYMENT.md) · [Development Guide](DEVELOPMENT.md)

---

## 1. Architecture

```mermaid
flowchart LR
    subgraph Field["Field Devices"]
        MQTT["MQTT devices / WPF simulator"]
        MB["Modbus TCP PLC / remote I/O"]
        UA["OPC UA server / cell controller"]
        SECS["SECS/GEM equipment (HSMS-SS)"]
    end

    subgraph GW[".NET 8 Device Gateway :5000"]
        MQTTC["MqttConsumerService"]
        ADAPT["IndustrialAdapterHostedService<br/>Modbus TCP · OPC UA · SECS-GEM"]
        CLEAN["DataCleanseService<br/>validation · dedup · heartbeat"]
        KAFKA["KafkaProducerService"]
        STATUS["GET /api/adapters"]
    end

    subgraph Platform["Platform"]
        K["Kafka<br/>mes-device-data · mes-alarm-event"]
        D["mes-dashboard"]
        REDIS[("Redis heartbeat")]
    end

    MQTT --> MQTTC --> CLEAN
    MB --> ADAPT
    UA --> ADAPT
    SECS --> ADAPT
    ADAPT --> CLEAN
    CLEAN --> REDIS
    CLEAN --> KAFKA --> K
    K --> D
    ADAPT -. status .-> STATUS
```

Key properties:

- **Pluggable adapters** — each adapter implements `IDeviceProtocolAdapter` (`ConnectAsync`, `PollAsync`, `DisposeAsync`) and is created by `ProtocolAdapterFactory`.
- **Isolation** — every adapter runs in its own background loop with independent reconnect backoff; an unreachable PLC does not block MQTT ingestion or other adapters.
- **Single pipeline** — adapter telemetry is converted into the same `DeviceDataMessage` shape as MQTT telemetry and goes through `DataCleanseService` (validation, deduplication, Redis heartbeat) and `KafkaProducerService`.
- **Opt-in** — adapters are only started when listed under `Gateway:Adapters` or loaded through `Gateway:AdapterConfigFile`; templates ship with `"Enabled": false`.
- **Observability** — `GET http://localhost:5000/api/adapters` returns connection state, success / failure counters, last success time and last error for every configured adapter (no credentials).
- **Device protocol field** — the dashboard service stores the telemetry source in `dash_device_status.protocol` (`MQTT`, `MODBUS_TCP`, `OPC_UA`, `SECS_GEM`, `HTTP` or a custom code). Gateway adapter `dataType` values (`modbus-tcp`, `opc-ua`, `secs-gem`) are mapped automatically, and the Device Monitoring page shows protocol badges and allows editing the access protocol in the device master dialog.

---

## 2. Supported Protocols

| Protocol | Key | Transport | Implemented scope | Main limitations |
| --- | --- | --- | --- | --- |
| MQTT (existing) | — | EMQX 1883 | `mes/device/+/data`, `mes/device/+/status` | Requires `mes-gateway` credentials and EMQX ACL |
| Modbus TCP | `modbus-tcp` | TCP 502 (configurable) | FC01 coils, FC02 discrete inputs, FC03 holding registers, FC04 input registers; UInt16 / Int16 / UInt32 / Int32 / Float32; scale / offset / word swap | Master / client only; no Modbus RTU serial or writes |
| OPC UA | `opc-ua` | TCP 4840 (configurable) | NodeId value reads via official OPC Foundation client; anonymous or username/password; None / Sign / SignAndEncrypt | Read-only polling; production PKI provisioning is manual |
| SECS/GEM | `secs-gem` | HSMS-SS over TCP 5000 (configurable) | Active / Passive mode, Select / Linktest, S1F3 / S1F4 status polling | S6F11 event reports, alarms, recipes and full GEM host features are not implemented |

---

## 3. Quick Start

### 3.1 Use a reusable template file

```bash
cd mes-device-gateway/src/MesDeviceGateway
Gateway__AdapterConfigFile="../../templates/local-wpf-simulator.json" dotnet run
```

Relative paths are resolved from the process working directory first, then from the application directory. Loaded adapters are appended to inline `Gateway:Adapters`.

### 3.2 Inline configuration in appsettings.json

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

### 3.3 Environment variable overrides

Every configuration field can be overridden with `Gateway__Adapters__<index>__<path>` (or the legacy `MES_Gateway__*` prefix):

```bash
Gateway__Adapters__0__Enabled=true
Gateway__Adapters__0__ModbusTcp__Host=192.168.1.10
Gateway__Adapters__0__OpcUa__Password=change-me
```

> Keep secrets out of JSON files and source control. Use environment variables, Docker secrets or `dotnet user-secrets`.

---

## 4. Configuration Reference

### 4.1 AdapterConfig (common)

| Field | Type | Default | Description |
| --- | --- | --- | --- |
| `Id` | string | required | Unique adapter id used in logs and `/api/adapters` |
| `Protocol` | string | required | `modbus-tcp`, `opc-ua` or `secs-gem` |
| `Enabled` | bool | `true` | Templates ship as `false`; set `true` to start polling |
| `DeviceId` | string | required | MES device code written to Kafka (1–32 chars: letters, digits, `_`, `-`) |
| `DeviceName` | string | `""` | Optional display name for logs / documentation |
| `PollIntervalMs` | int | `2000` | Polling interval in milliseconds (minimum 100) |
| `TimeoutMs` | int | `2000` | Connect / request timeout in milliseconds (minimum 100) |
| `ModbusTcp` | object | — | Required when `Protocol` is `modbus-tcp` |
| `OpcUa` | object | — | Required when `Protocol` is `opc-ua` |
| `SecsGem` | object | — | Required when `Protocol` is `secs-gem` |

Gateway-level fields relevant to adapters:

| Field | Description |
| --- | --- |
| `Gateway:AdapterConfigFile` | Optional path to a template JSON file (array or `{ "Adapters": [...] }`) |
| `Gateway:Adapters` | Inline adapter array |
| `Gateway:ChannelBufferSize` | Shared Kafka producer / MQTT buffer size |
| `Gateway:DedupRetentionSeconds` | Deduplication window for adapter and MQTT telemetry |

### 4.2 ModbusTcp

| Field | Type | Default | Description |
| --- | --- | --- | --- |
| `Host` | string | `127.0.0.1` | PLC / gateway IP or hostname |
| `Port` | int | `502` | Modbus TCP port |
| `UnitId` | byte | `1` | Modbus unit / slave id |
| `RegisterType` | string | `HoldingRegister` | Default area: `HoldingRegister`, `InputRegister`, `Coil`, `DiscreteInput` |
| `Metrics` | array | required | Metric mappings |

`ModbusTcp.Metrics[]`:

| Field | Type | Default | Description |
| --- | --- | --- | --- |
| `Name` | string | required | Telemetry key (for example `temperature`, `speed`, `pressure`, `power`) |
| `Address` | string | required | Address (see formats below) |
| `DataType` | string | `UInt16` | `UInt16`, `Int16`, `UInt32`, `Int32`, `Float32` (ignored for coil / discrete input reads) |
| `SwapWords` | bool | `false` | Swap the two 16-bit words for 32-bit values |
| `Scale` | double | `1` | Value = raw × `Scale` + `Offset` |
| `Offset` | double | `0` | Linear offset |
| `Unit` | string | `""` | Documentation unit (not sent as a separate field) |

Address formats:

| Format | Example | Meaning |
| --- | --- | --- |
| 0-based offset | `0`, `12` | Offset in the adapter `RegisterType` area |
| Prefix | `HR:0`, `IR:10`, `COIL:2`, `DI:3` | Explicit area + offset (overrides `RegisterType`) |
| 5-digit reference | `40001`, `30001`, `10001`, `00001` | Holding register 0, input register 0, discrete input 0, coil 0 |

32-bit values occupy two consecutive registers; `SwapWords: true` combines the second register as the high word for PLCs using low-word-first ordering.

### 4.3 OpcUa

| Field | Type | Default | Description |
| --- | --- | --- | --- |
| `EndpointUrl` | string | required | `opc.tcp://host:port` endpoint |
| `SecurityMode` | string | `None` | `None`, `Sign` or `SignAndEncrypt` |
| `SecurityPolicy` | string | `None` | `None` or a policy name / URI: `Basic128Rsa15`, `Basic256`, `Basic256Sha256`, `Aes128_Sha256_RsaOaep`, `Aes256_Sha256_RsaPss`, or a full `http://opcfoundation.org/UA/SecurityPolicy#...` URI |
| `Username` | string | `""` | Optional username |
| `Password` | string | `""` | Optional password (inject via environment variable / user-secrets) |
| `ApplicationName` | string | `Virtual Path MES Device Gateway` | OPC UA session application name |
| `SessionTimeoutMs` | int | `30000` | Session timeout |
| `Metrics` | array | required | NodeId mappings |

`OpcUa.Metrics[]`: `Name` (required), `NodeId` (required, for example `ns=2;s=Cell1.CNC.Temperature`), `Scale`, `Offset`, `Unit`.

Behavior:

- Values are read with a single batch `Read` per poll; bad-status or non-numeric NodeIds are skipped.
- A poll fails only when no good numeric values are returned, which triggers the adapter reconnect / backoff loop.
- The gateway stores its client certificate under `<temp>/virtual-path-mes/device-gateway/pki/` (`own`, `issuer`, `trusted`, `rejected`). `AutoAcceptUntrustedCertificates` is enabled for evaluation; for production provision and trust certificates explicitly and use `Sign` / `SignAndEncrypt`.
- `SecurityPolicy` must not be `None` when `SecurityMode` is `Sign` or `SignAndEncrypt`.

### 4.4 SecsGem

| Field | Type | Default | Description |
| --- | --- | --- | --- |
| `Host` | string | `127.0.0.1` | Equipment IP / hostname (Active), or bind host (Passive) |
| `Port` | int | `5000` | HSMS TCP port |
| `SessionId` | ushort | `0` | HSMS session id / SECS device id |
| `Mode` | string | `Active` | `Active` (gateway connects to equipment) or `Passive` (gateway listens) |
| `T3Ms` | int | `45000` | SECS T3 reply timeout configuration |
| `T5Ms` | int | `10000` | HSMS connect / select timeout |
| `T6Ms` | int | `5000` | HSMS control transaction timeout configuration |
| `Metrics` | array | required | SVID mappings |

`SecsGem.Metrics[]`: `Name` (required), `Svid` (required, > 0), `Scale`, `Offset`, `Unit`.

Baseline protocol scope:

- HSMS-SS Active / Passive connection and Select / Linktest handshake.
- S1F3 (Selected Equipment Status Request) -> S1F4 (Selected Equipment Status Data) polling. SVIDs are encoded as U2 when all ids fit in 16 bits, otherwise U4.
- S1F4 values support ASCII, Binary, Boolean and numeric SECS-II items; non-numeric items are skipped, and the poll fails only when no numeric values remain.
- Not implemented yet: S6F11 event reports, S2F17/S2F41 commands, alarms, recipes, trace data and full GEM host features. Extend `HsmsGemClient` / `SecsGemAdapter` when event-driven collection is required.

---

## 5. Reusable Templates

| Template | Protocol | Notes |
| --- | --- | --- |
| `modbus-tcp-plc.json` | Modbus TCP | Holding registers 40001–40004 + running coil 00001 |
| `opc-ua-cell.json` | OPC UA | `ns=2;s=Cell1.CNC.*` NodeIds, `SecurityMode: None` |
| `secs-gem-tool.json` | SECS/GEM | Active mode, SVIDs 1001–1004 |
| `mixed-line.json` | Mixed | Modbus TCP + OPC UA + SECS/GEM adapters together |
| `local-wpf-simulator.json` | Local test | Modbus TCP `127.0.0.1:1502` + HSMS-SS `127.0.0.1:5000` |

All templates default to `"Enabled": false`. See [templates/README.md](../mes-device-gateway/templates/README.md) for copy-paste and environment override examples.

---

## 6. Local End-to-End Test with WPF Simulator

The WPF simulator hosts local protocol endpoints that expose simulated devices to the gateway adapters:

1. Start the WPF simulator and connect it to the backend, select devices and start simulation.
2. In the **Protocol Simulation (Edge Gateway Testing)** panel enable **Modbus TCP Slave** (default `1502`) and/or **SECS/GEM HSMS Passive** (default `5000`), then click **Apply Protocol Simulation**. Use the top-bar `EN` / `中文` button to switch the simulator UI language at any time.
3. Start the gateway with the local template:

   ```bash
   cd mes-device-gateway/src/MesDeviceGateway
   Gateway__AdapterConfigFile="../../templates/local-wpf-simulator.json" dotnet run
   ```

   Enable the two adapters in the template (or via `Gateway__Adapters__0__Enabled=true` / `Gateway__Adapters__1__Enabled=true`).
4. Verify status:

   ```bash
   curl http://localhost:5000/api/adapters
   ```

5. Confirm telemetry reaches Kafka / the dashboard; the devices `DEV-SIM-MB-001` and `DEV-SIM-SECS-001` should update automatically.

### WPF simulator mapping

| Protocol | Mapping |
| --- | --- |
| Modbus TCP | Unit id 1 = first simulated device, unit id 2 = second, etc.; holding registers `0` temperature × 10 (Int16), `1` speed, `2` pressure × 100, `3` power × 10; coil `0` = running (`ONLINE`) |
| HSMS-SS | First simulated device SVID `1001` temperature × 10, `1002` speed, `1003` pressure × 100, `1004` power × 10 |

OPC UA server simulation is not included in the WPF simulator; test the OPC UA adapter against a real controller or an OPC UA sample server.

---

## 7. Adding a New Protocol Adapter

1. Add protocol options to `AdapterConfig` (`mes-device-gateway/src/MesDeviceGateway/Config/AdapterConfig.cs`).
2. Implement `IDeviceProtocolAdapter` under `Protocols/` (`ConnectAsync`, `PollAsync`, `DisposeAsync`).
3. Add protocol validation in `AdapterConfigValidator` and a protocol key branch in `ProtocolAdapterFactory`.
4. Reuse `DataCleanseService` / `KafkaProducerService` through `IndustrialAdapterHostedService`; do not write to Kafka directly from the adapter.
5. Add a template under `mes-device-gateway/templates/`, update both English and Chinese docs, and add tests (codec / fake server / template validation).
6. Put shared binary codecs in `MesDeviceProtocols` when both the gateway and simulator need them.

`IndustrialAdapterHostedService` handles reconnect backoff, status registry updates and log messages for all adapters.

---

## 8. Security Checklist

- Inject OPC UA passwords and any other secrets through environment variables, Docker secrets or `dotnet user-secrets`; never commit them to template or appsettings files.
- Keep MQTT 1883 bound to `127.0.0.1` unless LAN devices require it with TLS / firewall controls.
- Prefer OPC UA `Sign` or `SignAndEncrypt` with trusted certificates in production; use `None` only on isolated evaluation networks.
- Place PLCs, OPC UA servers and HSMS equipment on a segmented OT network; only expose the gateway host / ports required for polling.
- The gateway adapters are read-only polling clients; they do not write registers, invoke OPC UA methods or send SECS commands.
- `GET /api/adapters` exposes status only (no hosts, credentials or payloads). Protect the gateway management port at the network layer.

---

## 9. Troubleshooting

| Symptom | Likely cause | Action |
| --- | --- | --- |
| `/api/adapters` is empty | No adapter loaded or `Enabled: false` | Check `Gateway:Adapters` / `Gateway:AdapterConfigFile` and enable the adapter |
| `Skipping invalid adapter ...` in logs | Validation error (missing metrics, bad address / NodeId / URL) | Read the error list; validate with `dotnet test` or template validation tests |
| Modbus `Illegal Data Address` (0x02) | Wrong address, area or unit id | Verify 5-digit reference vs 0-based offset and `RegisterType` / `UnitId` |
| Modbus timeout | Firewall, wrong IP / port, PLC not reachable | Test TCP connectivity; check `TimeoutMs` and `PollIntervalMs` |
| Modbus 32-bit values look wrong | Word order mismatch | Toggle `SwapWords` and check `DataType` |
| OPC UA connect fails | Wrong endpoint URL, security policy / mode mismatch, untrusted certificate | Check `opc.tcp://` URL, server endpoint list, `SecurityMode` / `SecurityPolicy` and certificate trust |
| OPC UA read returns no values | Bad NodeId or non-numeric value | Check NodeId syntax and server status codes; verify with an OPC UA client |
| SECS/GEM Select rejected / timeout | Wrong port, Active/Passive mismatch, session id conflict | Verify equipment HSMS mode and `Mode` / `SessionId`; check firewall and `T5Ms` |
| SECS/GEM poll returns no values | SVID mismatch or non-numeric S1F4 values | Check configured `Svid` values against the equipment status variable list |
| Gateway health is healthy but no adapter data | Adapter connected but polling failed or Kafka enqueue timeout | Check `/api/adapters` failure counts / `LastError` and gateway logs |

Useful commands:

```bash
# Gateway + shared protocol tests
dotnet test mes-device-gateway/MesDeviceGateway.sln

# Simulator core + end-to-end adapter tests
dotnet test mes-device-simulator-wpf/MesDeviceSimulator.Core.Tests/MesDeviceSimulator.Core.Tests.csproj

# Gateway health and adapter status
curl http://localhost:5000/health
curl http://localhost:5000/api/adapters
```
