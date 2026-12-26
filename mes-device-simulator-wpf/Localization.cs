using System.ComponentModel;
using System.Globalization;
using System.Runtime.CompilerServices;
using System.Windows.Markup;

namespace MESDeviceSimulator;

/// <summary>
/// Lightweight runtime localization for the WPF simulator. XAML uses the
/// <c>{loc:Loc key}</c> markup extension; code-behind uses <see cref="T"/>.
/// </summary>
public sealed class Localization : INotifyPropertyChanged
{
    public const string Chinese = "zh-CN";
    public const string English = "en-US";

    private static readonly Dictionary<string, string> Zh = new(StringComparer.Ordinal)
    {
        ["app.title"] = "Virtual Path MES 设备模拟器",
        ["app.subtitle"] = "设备模拟器",
        ["app.desc"] = "SCADA 上位机风格 · 实时数据模拟",
        ["status.api.disconnected"] = "API 未连接",
        ["status.api.connected"] = "API 已连接",
        ["status.mqtt.disconnected"] = "MQTT 未连接",
        ["status.mqtt.connected"] = "MQTT 已连接",
        ["top.theme.toggle"] = "切换主题",
        ["top.theme.dark"] = "暗色模式",
        ["top.theme.light"] = "亮色模式",
        ["top.lang.toggle"] = "切换语言",
        ["comm.title"] = "通信配置",
        ["comm.apiAddress"] = "API 地址",
        ["comm.mqttServer"] = "MQTT 服务器 (EMQX)",
        ["comm.port"] = "端口",
        ["comm.mqttUsername"] = "MQTT 用户名",
        ["comm.mqttPassword"] = "MQTT 密码（不落盘）",
        ["comm.connect"] = "连 接",
        ["comm.disconnect"] = "断 开",
        ["device.title"] = "设备管理",
        ["device.code"] = "设备编码",
        ["device.name"] = "设备名称",
        ["device.defaultName"] = "CNC加工中心",
        ["device.type"] = "设备类型",
        ["device.type.robot"] = "机器人",
        ["device.type.inspection"] = "检测设备",
        ["device.type.conveyor"] = "输送线",
        ["device.status"] = "状态",
        ["device.status.online"] = "运行",
        ["device.status.offline"] = "离线",
        ["device.status.alarm"] = "报警",
        ["device.status.maintenance"] = "维护",
        ["device.create"] = "创建",
        ["device.update"] = "更新",
        ["device.delete"] = "删除",
        ["batch.title"] = "批量模拟",
        ["batch.count"] = "设备数量 (1-1000)",
        ["batch.create"] = "批量创建",
        ["batch.clear"] = "清空",
        ["batch.scenario"] = "场景预设",
        ["batch.scenario.normal"] = "正常运行",
        ["batch.scenario.full"] = "满载生产",
        ["batch.scenario.highTemp"] = "高温告警",
        ["batch.scenario.fault"] = "突发故障",
        ["batch.scenario.maintenance"] = "维护停机",
        ["batch.interval"] = "发送频率",
        ["batch.interval.05"] = "0.5秒",
        ["batch.interval.1"] = "1秒",
        ["batch.interval.2"] = "2秒",
        ["batch.interval.5"] = "5秒",
        ["protocol.title"] = "协议模拟（边缘网关测试）",
        ["protocol.modbus"] = "Modbus TCP 从站",
        ["protocol.modbusPort"] = "Modbus 端口",
        ["protocol.secs"] = "SECS/GEM HSMS 被动端",
        ["protocol.hsmsPort"] = "HSMS 端口",
        ["protocol.apply"] = "应用协议模拟",
        ["protocol.status.idle"] = "协议模拟未启动",
        ["protocol.status.running"] = "已启动: {0}",
        ["protocol.status.failed"] = "启动失败: {0}",
        ["protocol.error.modbusPort"] = "Modbus 端口无效（1-65535）",
        ["protocol.error.hsmsPort"] = "HSMS 端口无效（1-65535）",
        ["protocol.dialogTitle"] = "协议模拟",
        ["devices.title"] = "在线设备",
        ["devices.selectTip"] = "勾选后参与模拟",
        ["params.title"] = "参数控制",
        ["params.temp"] = "温度 °C",
        ["params.speed"] = "转速 rpm",
        ["params.pressure"] = "压力 MPa",
        ["params.power"] = "功率 kW",
        ["params.auto"] = "自动模拟",
        ["params.autoTemp"] = "温度波动",
        ["params.autoSpeed"] = "速度波动",
        ["params.autoStatus"] = "状态变化",
        ["params.apply"] = "应用参数",
        ["params.start"] = "开始模拟",
        ["params.stop"] = "停止模拟",
        ["stats.messages"] = "消息总数",
        ["stats.status"] = "模拟状态",
        ["stats.lastSend"] = "最后发送",
        ["stats.rate"] = "发送速率",
        ["stats.running"] = "运行中",
        ["stats.stopped"] = "停止",
        ["chart.title"] = "实时趋势",
        ["chart.temp"] = "温度",
        ["chart.speed"] = "转速",
        ["chart.stats"] = "当前 {0:F1}°C / {1:F0}rpm",
        ["log.title"] = "推送日志",
        ["bottom.ready"] = "就绪",
        ["login.title"] = "MES 认证登录",
        ["login.heading"] = "连接后端 API 需要先登录 mes-auth",
        ["login.hint"] = "凭据将使用 Windows DPAPI（当前用户范围）加密保存在本机，不写入程序集。",
        ["login.username"] = "用户名",
        ["login.password"] = "密码",
        ["login.remember"] = "在本机记住凭据（DPAPI 加密）",
        ["login.cancel"] = "取消",
        ["login.ok"] = "登录",
        ["login.error.empty"] = "用户名与密码均不能为空。",
        ["login.error.saveFailed"] = "凭据保存失败（将以内存态继续）: {0}",
        ["auth.cancelled"] = "已取消登录，无法连接后端 API",
        ["auth.failed"] = "认证失败: HTTP {0}（请确认网关 {1} 与 mes-auth 已启动）",
        ["auth.unreachable"] = "无法连接 API 网关 {0}（{1}）",
        ["dialog.error"] = "错误",
        ["dialog.notice"] = "提示",
        ["dialog.success"] = "成功",
        ["status.connectedApi"] = "已连接到 {0}",
        ["status.connectFailed"] = "连接失败: {0}",
        ["status.connectedBoth"] = "已连接 API + MQTT ({0}:{1})",
        ["status.mqttDisconnectedHttpOnly"] = "MQTT 已断开，模拟数据仅走HTTP",
        ["status.mqttReconnecting"] = "MQTT 重连中 ({0}/5)...",
        ["status.apiConnectedMqttFailed"] = "API已连接，MQTT连接失败: {0}（模拟数据仅走HTTP）",
        ["status.mqttPublishFailed"] = "MQTT发布失败: {0}",
        ["status.devicesLoaded"] = "设备列表加载成功：{0} 台（已同步到模拟列表）",
        ["status.loadDevicesFailed"] = "加载设备列表失败: {0}",
        ["msg.connectFirst"] = "请先连接API",
        ["status.deviceUpdated"] = "设备 {0} 更新成功",
        ["status.updateDeviceFailed"] = "更新设备失败: {0}",
        ["status.deviceCreated"] = "设备 {0} 创建成功（共 {1} 台模拟设备）",
        ["msg.deviceCreated"] = "设备 {0} 创建成功",
        ["status.createDeviceFailed"] = "创建设备失败: {0}",
        ["confirm.deleteDevice"] = "确定要删除设备 {0} 吗?",
        ["confirm.deleteTitle"] = "确认删除",
        ["status.deviceDeleted"] = "设备 {0} 删除成功（剩余 {1} 台）",
        ["msg.deviceDeleted"] = "设备 {0} 删除成功",
        ["status.deleteDeviceFailed"] = "删除设备失败: {0}",
        ["confirm.clearAll"] = "确定要清空全部设备吗？",
        ["confirm.clearTitle"] = "确认清空",
        ["status.clearedAll"] = "已清空全部设备",
        ["log.clearedAll"] = "清空全部设备",
        ["status.clearFailed"] = "清空设备失败: {0}",
        ["status.disconnected"] = "已断开连接",
        ["msg.connectBackendFirst"] = "请先连接后端API",
        ["status.dataSent"] = "数据已发送",
        ["status.sendFailed"] = "发送失败: {0}",
        ["log.batchPush"] = "批量推送 {0} 台 (HTTP {1} + MQTT {2})",
        ["status.batchPush"] = "批量推送 {0} 台设备 (HTTP {1})",
        ["log.batchAllFailed"] = "批量推送全部失败",
        ["status.batchSendFailed"] = "批量发送失败: {0}",
        ["batch.invalidCount"] = "请输入有效的设备数量(1-1000)",
        ["status.batchCreating"] = "正在批量创建 {0} 台设备...",
        ["batch.defaultName"] = "设备{0:D3}",
        ["status.batchCreated"] = "批量创建完成：{0} 台设备（共 {1} 台）",
        ["log.batchCreated"] = "批量创建 {0} 台设备成功",
        ["status.batchFailed"] = "批量创建失败: HTTP {0}（本地 {1} 台已保留）",
        ["log.batchFailedHttp"] = "批量创建失败 HTTP {0}",
        ["status.batchFailedEx"] = "批量创建失败: {0}",
        ["status.paramsUpdated"] = "参数已更新 - {0}",
        ["status.scenarioSwitched"] = "切换场景：{0} (温度 {1}°C / 转速 {2}rpm / 故障率 {3}%)",
        ["log.protocol"] = "协议模拟: {0}",
    };

    private static readonly Dictionary<string, string> En = new(StringComparer.Ordinal)
    {
        ["app.title"] = "Virtual Path MES Device Simulator",
        ["app.subtitle"] = "Device Simulator",
        ["app.desc"] = "SCADA-style console · Real-time data simulation",
        ["status.api.disconnected"] = "API Disconnected",
        ["status.api.connected"] = "API Connected",
        ["status.mqtt.disconnected"] = "MQTT Disconnected",
        ["status.mqtt.connected"] = "MQTT Connected",
        ["top.theme.toggle"] = "Toggle theme",
        ["top.theme.dark"] = "Dark Mode",
        ["top.theme.light"] = "Light Mode",
        ["top.lang.toggle"] = "Switch language",
        ["comm.title"] = "Communication",
        ["comm.apiAddress"] = "API Address",
        ["comm.mqttServer"] = "MQTT Broker (EMQX)",
        ["comm.port"] = "Port",
        ["comm.mqttUsername"] = "MQTT Username",
        ["comm.mqttPassword"] = "MQTT Password (not saved)",
        ["comm.connect"] = "Connect",
        ["comm.disconnect"] = "Disconnect",
        ["device.title"] = "Device Management",
        ["device.code"] = "Device Code",
        ["device.name"] = "Device Name",
        ["device.defaultName"] = "CNC Machining Center",
        ["device.type"] = "Device Type",
        ["device.type.robot"] = "Robot",
        ["device.type.inspection"] = "Inspection Equipment",
        ["device.type.conveyor"] = "Conveyor",
        ["device.status"] = "Status",
        ["device.status.online"] = "Online",
        ["device.status.offline"] = "Offline",
        ["device.status.alarm"] = "Alarm",
        ["device.status.maintenance"] = "Maintenance",
        ["device.create"] = "Create",
        ["device.update"] = "Update",
        ["device.delete"] = "Delete",
        ["batch.title"] = "Batch Simulation",
        ["batch.count"] = "Device Count (1-1000)",
        ["batch.create"] = "Batch Create",
        ["batch.clear"] = "Clear",
        ["batch.scenario"] = "Scenario Preset",
        ["batch.scenario.normal"] = "Normal Operation",
        ["batch.scenario.full"] = "Full-Load Production",
        ["batch.scenario.highTemp"] = "High-Temperature Alarm",
        ["batch.scenario.fault"] = "Sudden Fault",
        ["batch.scenario.maintenance"] = "Maintenance Shutdown",
        ["batch.interval"] = "Push Interval",
        ["batch.interval.05"] = "0.5s",
        ["batch.interval.1"] = "1s",
        ["batch.interval.2"] = "2s",
        ["batch.interval.5"] = "5s",
        ["protocol.title"] = "Protocol Simulation (Edge Gateway Testing)",
        ["protocol.modbus"] = "Modbus TCP Slave",
        ["protocol.modbusPort"] = "Modbus Port",
        ["protocol.secs"] = "SECS/GEM HSMS Passive",
        ["protocol.hsmsPort"] = "HSMS Port",
        ["protocol.apply"] = "Apply Protocol Simulation",
        ["protocol.status.idle"] = "Protocol simulation not started",
        ["protocol.status.running"] = "Started: {0}",
        ["protocol.status.failed"] = "Start failed: {0}",
        ["protocol.error.modbusPort"] = "Invalid Modbus port (1-65535)",
        ["protocol.error.hsmsPort"] = "Invalid HSMS port (1-65535)",
        ["protocol.dialogTitle"] = "Protocol Simulation",
        ["devices.title"] = "Online Devices",
        ["devices.selectTip"] = "Check to include in simulation",
        ["params.title"] = "Parameter Control",
        ["params.temp"] = "Temperature °C",
        ["params.speed"] = "Speed rpm",
        ["params.pressure"] = "Pressure MPa",
        ["params.power"] = "Power kW",
        ["params.auto"] = "Auto Simulation",
        ["params.autoTemp"] = "Temperature jitter",
        ["params.autoSpeed"] = "Speed jitter",
        ["params.autoStatus"] = "Status changes",
        ["params.apply"] = "Apply Parameters",
        ["params.start"] = "Start Simulation",
        ["params.stop"] = "Stop Simulation",
        ["stats.messages"] = "Messages",
        ["stats.status"] = "Simulation Status",
        ["stats.lastSend"] = "Last Sent",
        ["stats.rate"] = "Send Rate",
        ["stats.running"] = "Running",
        ["stats.stopped"] = "Stopped",
        ["chart.title"] = "Real-time Trend",
        ["chart.temp"] = "Temperature",
        ["chart.speed"] = "Speed",
        ["chart.stats"] = "Current {0:F1}°C / {1:F0}rpm",
        ["log.title"] = "Push Log",
        ["bottom.ready"] = "Ready",
        ["login.title"] = "MES Authentication",
        ["login.heading"] = "Sign in to mes-auth to connect to the backend API",
        ["login.hint"] = "Credentials are encrypted locally with Windows DPAPI (current user) and are never embedded in the binary.",
        ["login.username"] = "Username",
        ["login.password"] = "Password",
        ["login.remember"] = "Remember credentials on this machine (DPAPI encrypted)",
        ["login.cancel"] = "Cancel",
        ["login.ok"] = "Sign In",
        ["login.error.empty"] = "Username and password are required.",
        ["login.error.saveFailed"] = "Failed to save credentials (continuing in memory): {0}",
        ["auth.cancelled"] = "Sign-in cancelled; cannot connect to backend API",
        ["auth.failed"] = "Authentication failed: HTTP {0} (check gateway {1} and mes-auth)",
        ["auth.unreachable"] = "Cannot reach API gateway {0} ({1})",
        ["dialog.error"] = "Error",
        ["dialog.notice"] = "Notice",
        ["dialog.success"] = "Success",
        ["status.connectedApi"] = "Connected to {0}",
        ["status.connectFailed"] = "Connection failed: {0}",
        ["status.connectedBoth"] = "Connected API + MQTT ({0}:{1})",
        ["status.mqttDisconnectedHttpOnly"] = "MQTT disconnected; simulation uses HTTP only",
        ["status.mqttReconnecting"] = "MQTT reconnecting ({0}/5)...",
        ["status.apiConnectedMqttFailed"] = "API connected, MQTT connection failed: {0} (simulation uses HTTP only)",
        ["status.mqttPublishFailed"] = "MQTT publish failed: {0}",
        ["status.devicesLoaded"] = "Device list loaded: {0} device(s) (synced to simulation list)",
        ["status.loadDevicesFailed"] = "Failed to load device list: {0}",
        ["msg.connectFirst"] = "Connect to the API first",
        ["status.deviceUpdated"] = "Device {0} updated",
        ["status.updateDeviceFailed"] = "Failed to update device: {0}",
        ["status.deviceCreated"] = "Device {0} created ({1} simulated device(s) total)",
        ["msg.deviceCreated"] = "Device {0} created",
        ["status.createDeviceFailed"] = "Failed to create device: {0}",
        ["confirm.deleteDevice"] = "Delete device {0}?",
        ["confirm.deleteTitle"] = "Confirm Delete",
        ["status.deviceDeleted"] = "Device {0} deleted ({1} remaining)",
        ["msg.deviceDeleted"] = "Device {0} deleted",
        ["status.deleteDeviceFailed"] = "Failed to delete device: {0}",
        ["confirm.clearAll"] = "Clear all devices?",
        ["confirm.clearTitle"] = "Confirm Clear",
        ["status.clearedAll"] = "All devices cleared",
        ["log.clearedAll"] = "Cleared all devices",
        ["status.clearFailed"] = "Failed to clear devices: {0}",
        ["status.disconnected"] = "Disconnected",
        ["msg.connectBackendFirst"] = "Connect to the backend API first",
        ["status.dataSent"] = "Data sent",
        ["status.sendFailed"] = "Send failed: {0}",
        ["log.batchPush"] = "Batch pushed {0} device(s) (HTTP {1} + MQTT {2})",
        ["status.batchPush"] = "Batch pushed {0} device(s) (HTTP {1})",
        ["log.batchAllFailed"] = "Batch push failed for all devices",
        ["status.batchSendFailed"] = "Batch send failed: {0}",
        ["batch.invalidCount"] = "Enter a valid device count (1-1000)",
        ["status.batchCreating"] = "Creating {0} device(s)...",
        ["batch.defaultName"] = "Device {0:D3}",
        ["status.batchCreated"] = "Batch create finished: {0} device(s) ({1} total)",
        ["log.batchCreated"] = "Batch created {0} device(s)",
        ["status.batchFailed"] = "Batch create failed: HTTP {0} ({1} local device(s) kept)",
        ["log.batchFailedHttp"] = "Batch create failed HTTP {0}",
        ["status.batchFailedEx"] = "Batch create failed: {0}",
        ["status.paramsUpdated"] = "Parameters updated - {0}",
        ["status.scenarioSwitched"] = "Scenario switched: {0} (temp {1}°C / speed {2}rpm / alarm rate {3}%)",
        ["log.protocol"] = "Protocol simulation: {0}",
    };

    private Localization()
    {
        _language = DetectDefaultLanguage();
    }

    public static Localization Instance { get; } = new();

    private string _language;

    public string Language => _language;

    public bool IsEnglish => string.Equals(_language, English, StringComparison.OrdinalIgnoreCase);

    public event PropertyChangedEventHandler? PropertyChanged;

    public event Action? LanguageChanged;

    public string this[string key] => T(key);

    public static string NormalizeLanguage(string? language)
    {
        if (string.IsNullOrWhiteSpace(language))
        {
            return Chinese;
        }

        return language.StartsWith("en", StringComparison.OrdinalIgnoreCase) ? English : Chinese;
    }

    public string T(string key)
    {
        var dictionary = IsEnglish ? En : Zh;
        if (dictionary.TryGetValue(key, out var value))
        {
            return value;
        }

        return Zh.TryGetValue(key, out var fallback) ? fallback : key;
    }

    public string T(string key, params object[] args)
    {
        return string.Format(CultureInfo.InvariantCulture, T(key), args);
    }

    public void SetLanguage(string? language)
    {
        var normalized = NormalizeLanguage(language);
        if (string.Equals(_language, normalized, StringComparison.OrdinalIgnoreCase))
        {
            return;
        }

        _language = normalized;
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs("Item[]"));
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Language)));
        PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsEnglish)));
        LanguageChanged?.Invoke();
    }

    public string ScenarioName(string scenarioName)
    {
        return scenarioName switch
        {
            "正常运行" => T("batch.scenario.normal"),
            "满载生产" => T("batch.scenario.full"),
            "高温告警" => T("batch.scenario.highTemp"),
            "突发故障" => T("batch.scenario.fault"),
            "维护停机" => T("batch.scenario.maintenance"),
            _ => scenarioName
        };
    }

    private static string DetectDefaultLanguage()
    {
        var uiCulture = CultureInfo.CurrentUICulture.Name;
        return uiCulture.StartsWith("en", StringComparison.OrdinalIgnoreCase) ? English : Chinese;
    }
}

/// <summary>
/// XAML markup extension: <c>Text="{loc:Loc comm.title}"</c>.
/// </summary>
[MarkupExtensionReturnType(typeof(string))]
public sealed class LocExtension : MarkupExtension
{
    public LocExtension()
    {
    }

    public LocExtension(string key)
    {
        Key = key;
    }

    [ConstructorArgument("key")]
    public string Key { get; set; } = string.Empty;

    public override object ProvideValue(IServiceProvider serviceProvider)
    {
        var binding = new System.Windows.Data.Binding($"[{Key}]")
        {
            Source = Localization.Instance,
            Mode = System.Windows.Data.BindingMode.OneWay
        };
        return binding.ProvideValue(serviceProvider);
    }
}
