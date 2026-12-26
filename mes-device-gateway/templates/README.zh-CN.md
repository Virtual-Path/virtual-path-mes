[English](README.md) | **简体中文**

# 边缘网关配置模板

.NET 设备网关的可复用适配器模板。所有模板默认 `"Enabled": false`，加载时不会主动连接设备；修改主机 / 地址后按需启用。

## 文件说明

| 模板 | 协议 | 用途 |
| --- | --- | --- |
| `modbus-tcp-plc.json` | Modbus TCP | PLC 保持寄存器 + 运行线圈映射 |
| `opc-ua-cell.json` | OPC UA | 单元 NodeId 映射 |
| `secs-gem-tool.json` | SECS/GEM（HSMS-SS） | 设备状态变量（SVID）轮询 |
| `mixed-line.json` | 混合 | 同一文件包含 Modbus TCP + OPC UA + SECS/GEM 适配器 |
| `local-wpf-simulator.json` | 本地测试 | 连接 WPF 模拟器 Modbus TCP（`127.0.0.1:1502`）与 HSMS-SS（`127.0.0.1:5000`） |

## 使用方式

### 方式一：外部模板文件

```bash
cd mes-device-gateway/src/MesDeviceGateway
Gateway__AdapterConfigFile="../../templates/local-wpf-simulator.json" dotnet run
```

或在 `appsettings.json` 中设置 `Gateway:AdapterConfigFile`。相对路径先按当前工作目录解析，再按应用目录解析；加载结果会追加到内联 `Gateway:Adapters`。

### 方式二：复制到 appsettings.json

将模板中的单个适配器对象（或整个数组）复制到 `src/MesDeviceGateway/appsettings.json` 的 `Gateway.Adapters`：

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

### 环境变量覆盖

任意字段均可通过 `Gateway__Adapters__<index>__<path>` 覆盖，例如：

```bash
Gateway__Adapters__0__Enabled=true
Gateway__Adapters__0__ModbusTcp__Host=192.168.1.10
Gateway__Adapters__0__OpcUa__Password=change-me
```

请勿把 OPC UA 密码等敏感信息写入 JSON 文件，应通过环境变量或 .NET user-secrets 注入。

## 本地端到端测试

1. 启动 WPF 模拟器（`cd mes-device-simulator-wpf && dotnet run`），连接后端、勾选设备并开始模拟。
2. 在模拟器的「协议模拟」面板勾选 **Modbus TCP 从站**（默认端口 `1502`）和/或 **SECS/GEM HSMS 被动端**（默认端口 `5000`），点击「应用协议模拟」。
3. 使用启用后的 `local-wpf-simulator.json` 启动网关，或将其中的适配器复制到 `appsettings.json` 并将 `"Enabled"` 设为 `true`。
4. 访问 `GET http://localhost:5000/api/adapters` 查看连接 / 轮询状态；遥测数据会进入 `mes-device-data` 并在看板显示。

> WPF 模拟器提供 Modbus TCP 与 HSMS-SS 端点；OPC UA 测试请将 `opc-ua-cell.json` 指向任意 OPC UA 服务器（例如 OPC UA 示例服务器或真实单元控制器）。

## 说明

- Modbus 地址格式：配合 `RegisterType` 的 0 基偏移、前缀（`HR:0`、`IR:10`、`COIL:2`、`DI:3`）或 5 位参考地址（`40001`、`30001`、`10001`、`00001`）。
- SECS/GEM 适配器基线支持 HSMS-SS Select / Linktest 与 S1F3 / S1F4 轮询；暂未实现 S6F11 事件报告。
- 完整配置说明见 [mes-device-gateway README](../README.zh-CN.md)，协议细节、本地测试与故障排查见 [设备连接指南](../../docs/DEVICE_CONNECTIVITY.zh-CN.md)。
