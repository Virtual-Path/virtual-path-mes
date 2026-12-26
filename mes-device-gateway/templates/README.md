**English** | [简体中文](README.zh-CN.md)

# Edge Gateway Configuration Templates

Reusable adapter templates for the .NET device gateway. All templates ship with `"Enabled": false` so loading them is safe; edit hosts / addresses and enable the adapters you need.

## Files

| Template | Protocol | Purpose |
| --- | --- | --- |
| `modbus-tcp-plc.json` | Modbus TCP | PLC holding registers + running coil mapping |
| `opc-ua-cell.json` | OPC UA | Cell NodeId mapping |
| `secs-gem-tool.json` | SECS/GEM (HSMS-SS) | Equipment status variable (SVID) polling |
| `mixed-line.json` | Mixed | Modbus TCP + OPC UA + SECS/GEM adapters in one file |
| `local-wpf-simulator.json` | Local test | WPF simulator Modbus TCP (`127.0.0.1:1502`) + HSMS-SS (`127.0.0.1:5000`) |

## Usage

### Option 1: external template file

```bash
cd mes-device-gateway/src/MesDeviceGateway
Gateway__AdapterConfigFile="../../templates/local-wpf-simulator.json" dotnet run
```

Or set `Gateway:AdapterConfigFile` in `appsettings.json`. Relative paths are resolved from the current working directory first, then the application directory. Loaded adapters are appended to inline `Gateway:Adapters`.

### Option 2: paste into appsettings.json

Copy one adapter object (or the whole array) from a template into `Gateway.Adapters` in `src/MesDeviceGateway/appsettings.json`:

```json
{
  "Gateway": {
    "Adapters": [
      {
        "Id": "modbus-line1-plc",
        "Protocol": "modbus-tcp",
        "Enabled": true,
        "DeviceId": "DEV-PLC-001",
        "ModbusTcp": { }
      }
    ]
  }
}
```

### Environment variable overrides

Any field can be overridden with `Gateway__Adapters__<index>__<path>`, for example:

```bash
Gateway__Adapters__0__Enabled=true
Gateway__Adapters__0__ModbusTcp__Host=192.168.1.10
Gateway__Adapters__0__OpcUa__Password=change-me
```

Keep secrets (OPC UA password, etc.) out of JSON files and inject them via environment variables or .NET user-secrets.

## Local End-to-End Test

1. Start the WPF simulator (`cd mes-device-simulator-wpf && dotnet run`), connect it to the backend, select devices and start simulation.
2. In the simulator's **Protocol Simulation** panel, enable **Modbus TCP slave** (port `1502`) and/or **SECS/GEM HSMS passive** (port `5000`) and click **Apply**.
3. Start the gateway with `local-wpf-simulator.json` enabled, or copy its adapters into `appsettings.json` and set `"Enabled": true`.
4. Check `GET http://localhost:5000/api/adapters` for connection / poll status; telemetry appears in `mes-device-data` and the dashboard.

> The WPF simulator exposes Modbus TCP and HSMS-SS endpoints. For OPC UA testing, point `opc-ua-cell.json` at any OPC UA server (for example an OPC UA sample server or a real cell controller).

## Notes

- Modbus address formats: 0-based offsets with `RegisterType`, prefixes (`HR:0`, `IR:10`, `COIL:2`, `DI:3`), or 5-digit references (`40001`, `30001`, `10001`, `00001`).
- SECS/GEM adapter baseline supports HSMS-SS Select / Linktest and S1F3 / S1F4 polling; S6F11 event reports are not implemented yet.
- See [mes-device-gateway README](../README.md) for the full configuration reference and [Device Connectivity Guide](../../docs/DEVICE_CONNECTIVITY.md) for protocol details, local testing and troubleshooting.
