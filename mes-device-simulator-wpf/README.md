**English** | [简体中文](README.zh-CN.md)

# MES Device Simulator (WPF)

## Overview

A WPF desktop device simulator for simulating MES device telemetry and pushing it to the backend, supporting batch simulation and production scenario presets. The simulation models, scenario engine and protocol endpoints are extracted into the cross-platform `MesDeviceSimulator.Core` library so they can be reused by tests and future headless simulators.

## Features

- **Device Management**: Create, update, and delete devices; one-click clear all devices; automatically loads existing backend devices after connecting to the API
- **Batch Simulation**: Use checkboxes to select devices to include in the simulation; batch-create N devices with one click and run them dynamically at the same time (falls back to single-device mode when no device is checked)
- **Scenario Presets**: 5 production scenarios (Normal Operation / Full-Load Production / High-Temperature Alarm / Sudden Fault / Maintenance Shutdown) that adjust parameters and device status together
- **Real-time Curves**: Built-in 120-point rolling curve panel plotting temperature/speed in real time
- **Parameter Simulation**: Temperature, speed, pressure, and power controls + auto-fluctuation toggle
- **Push Interval**: Adjustable data reporting interval (0.5s ~ 5s)
- **Dual-Channel Push**: HTTP (`POST /api/dashboard/device/simulate`) + MQTT (`mes/device/{deviceCode}/data`); if MQTT fails, automatically falls back to HTTP only
- **Protocol Simulation Endpoints** (new): start a local **Modbus TCP slave** (default port `1502`) and/or a **SECS/GEM HSMS-SS passive endpoint** (default port `5000`) that expose the selected simulated devices to the .NET device gateway's Modbus TCP / SECS-GEM adapters
- **Bilingual UI**: Simplified Chinese / English switching from the top bar (`EN` / `中文` button), following the OS UI language on first launch; the selected language is persisted in `%APPDATA%/MESDeviceSimulator/config.json` and applies to the main window, login dialog, status messages and validation prompts
- **Theme Switching**: Light (default) / dark SCADA-style dual themes
- **Configuration Persistence**: API/MQTT addresses, MQTT username, parameters, interval, scenario and language are automatically saved to `%APPDATA%/MESDeviceSimulator/config.json` and restored on restart (the MQTT password is kept in memory only and is not written to disk)

## Running

```bash
cd mes-device-simulator-wpf
dotnet run
```

## Usage

1. Launch the simulator (it automatically detects the API gateway and EMQX addresses, falling back to localhost on failure)
2. Click "Connect" — the simulator connects to the backend API and MQTT broker; when the status bar shows "Connected API + MQTT", both channels are ready. EMQX requires authentication: enter username `mes-device` and the password from `MQTT_DEVICE_PASSWORD` (the password is kept in memory only; if MQTT fails, telemetry still falls back to HTTP)
3. Check the devices to include in the simulation in the device list (or create / batch-create new devices)
4. Select a production scenario (optional) and adjust the push interval
5. Click "Start Simulation" to start pushing data; the live list and curve panel refresh in sync
6. Optional protocol simulation:
   - In the "Protocol Simulation (Edge Gateway Testing)" panel, enable **Modbus TCP Slave** (port `1502`) and/or **SECS/GEM HSMS Passive** (port `5000`)
   - Click **Apply Protocol Simulation**; status text shows the listening endpoints
   - Start the .NET device gateway with `mes-device-gateway/templates/local-wpf-simulator.json` enabled (or copy its adapters into `appsettings.json` and enable them) to verify the full Modbus TCP / SECS-GEM path end to end
   - Modbus mapping: unit id 1 = first simulated device, unit id 2 = second, etc.; holding registers `0` temperature x10 (Int16), `1` speed, `2` pressure x100, `3` power x10; coil `0` = running (`ONLINE`)
   - HSMS mapping: first simulated device SVIDs `1001` temperature x10, `1002` speed, `1003` pressure x100, `1004` power x10

## Data Pipeline

```
WPF Simulator ──HTTP/MQTT──▶ Backend API / EMQX ──▶ .NET Device Gateway ──▶ Kafka ──▶ Dashboard ──WebSocket──▶ Frontend
WPF Simulator ──Modbus TCP / HSMS-SS──▶ .NET Device Gateway adapters ──▶ Kafka ──▶ Dashboard ──WebSocket──▶ Frontend
```

## Technology

- .NET 8 + WPF
- `MesDeviceSimulator.Core` — shared simulation models, scenario engine, snapshot store, Modbus TCP slave and HSMS-SS passive server
- `MesDeviceProtocols` — shared SECS-II / HSMS frame codec
- MQTTnet 4.3.7 (MQTT publishing, QoS 1, auto-reconnect 5 times × 5s)
- HttpClient for calling backend REST APIs
- DispatcherTimer for scheduled data pushing
- Newtonsoft.Json for configuration serialization and persistence

## Limitations

- Protocol simulation exposes Modbus TCP and HSMS-SS endpoints; OPC UA server simulation is not included (use a real OPC UA server or sample server to test the OPC UA adapter).
- The HSMS passive endpoint implements Select / Linktest, S1F1 -> S1F2 and S1F3 -> S1F4 status polling for the first simulated device; S6F11 event reporting and full GEM host features are not implemented.

## Related Documentation

- [Device Connectivity Guide](../docs/DEVICE_CONNECTIVITY.md)
- [Device Gateway](../mes-device-gateway/README.md)
- [Adapter Templates](../mes-device-gateway/templates/README.md)
- [Deployment Guide](../docs/DEPLOYMENT.md)
