**English** | [简体中文](README.zh-CN.md)

# MES Device Simulator (WPF)

## Overview

A WPF desktop device simulator for simulating MES system device data and pushing it to the backend, supporting batch simulation and production scenario presets — a handy tool for locally testing the device data pipeline end to end.

## Features

- **Device Management**: Create, update, and delete devices; one-click clear all devices; automatically loads existing backend devices after connecting to the API
- **Batch Simulation**: Use checkboxes to select devices to include in the simulation; batch-create N devices with one click and run them dynamically at the same time (falls back to single-device mode when no device is checked)
- **Scenario Presets**: 5 production scenarios (Normal Operation / Full-Load Production / High-Temperature Alarm / Sudden Fault / Maintenance Shutdown) that adjust parameters and device status together
- **Real-time Curves**: Built-in 120-point rolling curve panel plotting temperature/speed in real time
- **Parameter Simulation**: Temperature, speed, pressure, and power controls + auto-fluctuation toggle
- **Push Interval**: Adjustable data reporting interval (0.5s ~ 5s)
- **Dual-Channel Push**: HTTP (`POST /api/dashboard/device/simulate`) + MQTT (`mes/device/{deviceCode}/data`); if MQTT fails, automatically falls back to HTTP only
- **Theme Switching**: Light (default) / dark SCADA-style dual themes
- **Configuration Persistence**: API/MQTT addresses, MQTT username, parameters, interval, and scenario are automatically saved to `%APPDATA%/MESDeviceSimulator/config.json` and restored on restart (the MQTT password is kept in memory only and is not written to disk)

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

## Data Pipeline

```
Simulator ──MQTT──▶ EMQX ──▶ .NET Device Gateway ──Kafka──▶ Dashboard Service ──WebSocket──▶ Frontend
   └──────HTTP───────────────────────▶ Dashboard Service (direct fallback)
```

## Technology

- .NET 8 + WPF
- MQTTnet 4.3.6 (MQTT publishing, QoS 1, auto-reconnect 5 times × 5s)
- HttpClient for calling backend REST APIs
- DispatcherTimer for scheduled data pushing
- Newtonsoft.Json for configuration serialization and persistence
