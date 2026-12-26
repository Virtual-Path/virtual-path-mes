[English](README.md) | **简体中文**

# MES 设备模拟器 (WPF)

## 介绍

WPF 桌面设备模拟器，用于模拟 MES 系统设备遥测并推送到后端，支持批量模拟与生产场景预设。模拟模型、场景引擎与协议端点已抽取到跨平台的 `MesDeviceSimulator.Core` 类库，便于测试与后续无头模拟器复用。

## 功能

- **设备管理**：创建、更新、删除设备；一键清空全部设备；连接 API 后自动加载已有设备
- **批量模拟**：通过复选框选择参与模拟的设备；一键批量创建 N 台并同时动态运行（未勾选任何设备时退化为单台模式）
- **场景预设**：5 种生产场景（正常运行 / 满载生产 / 高温告警 / 突发故障 / 维护停机），联动调整参数与设备状态
- **实时曲线**：内置 120 点滚动曲线面板，实时绘制温度 / 转速
- **参数模拟**：温度、转速、压力、功率控制 + 自动波动开关
- **推送频率**：可调上报周期（0.5s ~ 5s）
- **双通道推送**：HTTP（`POST /api/dashboard/device/simulate`）+ MQTT（`mes/device/{deviceCode}/data`）；MQTT 失败时自动降级为仅 HTTP
- **协议模拟端点**（新增）：可启动本地 **Modbus TCP 从站**（默认端口 `1502`）和/或 **SECS/GEM HSMS-SS 被动端**（默认端口 `5000`），把所选模拟设备暴露给 .NET 设备网关的 Modbus TCP / SECS-GEM 适配器
- **中英文双语界面**：顶部栏 `EN` / `中文` 按钮即时切换简体中文 / English；首次启动跟随系统界面语言，所选语言持久化到 `%APPDATA%/MESDeviceSimulator/config.json`，覆盖主窗口、登录对话框、状态栏消息与校验提示
- **主题切换**：亮色（默认）/ 暗色 SCADA 风格双主题
- **配置持久化**：API/MQTT 地址、MQTT 用户名、参数、推送频率、场景与语言自动保存到 `%APPDATA%/MESDeviceSimulator/config.json` 并在启动时恢复（MQTT 密码仅保存在内存，不写入磁盘）

## 运行

```bash
cd mes-device-simulator-wpf
dotnet run
```

## 使用

1. 启动模拟器（自动探测 API 网关与 EMQX 地址，失败回退 localhost）
2. 点击“连接”——连接后端 API 与 MQTT Broker；状态栏显示“已连接 API + MQTT”即双通道就绪。EMQX 已强制认证：输入用户名 `mes-device` 与 `MQTT_DEVICE_PASSWORD` 中的口令（密码仅保存在内存；MQTT 失败时遥测仍会自动回退 HTTP）
3. 在设备列表中勾选参与模拟的设备（可新建 / 批量创建）
4. 选择生产场景（可选）并调整推送频率
5. 点击“开始模拟”开始推送，实时列表与曲线面板同步刷新
6. 可选协议模拟：
   - 在“协议模拟（边缘网关测试）”面板勾选 **Modbus TCP 从站**（端口 `1502`）和/或 **SECS/GEM HSMS 被动端**（端口 `5000`）
   - 点击“应用协议模拟”，状态文本显示监听端点
   - 使用启用后的 `mes-device-gateway/templates/local-wpf-simulator.json` 启动 .NET 设备网关（或复制到 `appsettings.json` 后启用），即可端到端验证 Modbus TCP / SECS-GEM 链路
   - Modbus 映射：单元 ID 1 = 第一台模拟设备、2 = 第二台……；保持寄存器 `0` 温度×10（Int16）、`1` 转速、`2` 压力×100、`3` 功率×10；线圈 `0` = 运行中（`ONLINE`）
   - HSMS 映射：第一台模拟设备 SVID `1001` 温度×10、`1002` 转速、`1003` 压力×100、`1004` 功率×10

## 数据链路

```
WPF 模拟器 ──HTTP/MQTT──▶ 后端 API / EMQX ──▶ .NET 设备网关 ──▶ Kafka ──▶ 看板服务 ──WebSocket──▶ 前端
WPF 模拟器 ──Modbus TCP / HSMS-SS──▶ .NET 设备网关适配器 ──▶ Kafka ──▶ 看板服务 ──WebSocket──▶ 前端
```

## 技术栈

- .NET 8 + WPF
- `MesDeviceSimulator.Core` — 共享模拟模型、场景引擎、快照存储、Modbus TCP 从站与 HSMS-SS 被动端
- `MesDeviceProtocols` — 共享 SECS-II / HSMS 帧编解码
- MQTTnet 4.3.7（MQTT 发布，QoS 1，自动重连 5 次 × 5s）
- HttpClient 调用后端 REST API
- DispatcherTimer 定时推送
- Newtonsoft.Json 配置序列化与持久化

## 限制

- 协议模拟提供 Modbus TCP 与 HSMS-SS 端点，不包含 OPC UA 服务器模拟（OPC UA 适配器请使用真实 OPC UA 服务器或示例服务器测试）。
- HSMS 被动端实现 Select / Linktest、S1F1 -> S1F2 与第一台模拟设备的 S1F3 -> S1F4 状态轮询；暂未实现 S6F11 事件报告与完整 GEM Host 功能。

## 相关文档

- [设备连接指南](../docs/DEVICE_CONNECTIVITY.zh-CN.md)
- [设备网关](../mes-device-gateway/README.zh-CN.md)
- [适配器模板](../mes-device-gateway/templates/README.zh-CN.md)
- [部署文档](../docs/DEPLOYMENT.zh-CN.md)
