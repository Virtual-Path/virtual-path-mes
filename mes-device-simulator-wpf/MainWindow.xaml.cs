using System.Net.Http;
using System.Net.Http.Json;
using System.Text;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Shapes;
using System.Windows.Threading;
using MQTTnet;
using MQTTnet.Client;
using MESDeviceSimulator.Core;
using Newtonsoft.Json;

namespace MESDeviceSimulator;

public partial class MainWindow : Window
{
    private static Localization Loc => Localization.Instance;

    private readonly HttpClient _httpClient = new();
    private readonly DispatcherTimer _simulationTimer;
    private readonly DispatcherTimer _clockTimer;
    private readonly Random _random = new();
    private readonly DeviceSimulationEngine _simulationEngine = new();
    private readonly SimulationSnapshotStore _snapshotStore = new();
    private ModbusTcpSlaveServer? _modbusServer;
    private HsmsGemServer? _secsServer;
    private long _messageCount = 0;
    private long _lastMessageCount = 0;
    private bool _isSimulating = false;
    private bool _isConnected = false;
    private bool _isDarkTheme = false;
    private readonly DispatcherTimer _sendRateTimer;

    /// <summary>JWT 登录态（认证服务签名，20 小时自动续期）</summary>
    private string _authToken = "";
    private DateTime _authExpireAt = DateTime.MinValue;

    /// <summary>
    /// 确保已登录（v1.0.48 起后端全链路 JWT 鉴权）：
    /// 通过所配置的 API 网关登录接口获取 token，并挂到 HttpClient 默认请求头。
    /// 凭据由操作者在 <see cref="LoginDialog"/> 中显式输入，绝不内置默认账号密码。
    /// </summary>
    private async Task EnsureAuthAsync()
    {
        if (!string.IsNullOrEmpty(_authToken) && DateTime.Now < _authExpireAt)
            return;

        string apiBase = apiServerInput.Text.Trim().TrimEnd('/');
        if (string.IsNullOrEmpty(apiBase))
            apiBase = "http://localhost:9090";

        (string Username, string Password)? credentials = await Dispatcher.InvokeAsync(() =>
        {
            var dialog = new LoginDialog { Owner = this };
            return dialog.ShowDialog() == true ? dialog.Credentials : null;
        });
        if (credentials == null)
            throw new HttpRequestException(Loc.T("auth.cancelled"));
        var (username, password) = credentials.Value;

        try
        {
            var payload = new { username, password };
            var resp = await _httpClient.PostAsJsonAsync($"{apiBase}/api/auth/login", payload);
            if (resp.IsSuccessStatusCode)
            {
                var json = JsonConvert.DeserializeObject<dynamic>(await resp.Content.ReadAsStringAsync());
                string token = json?.data?.token?.ToString() ?? "";
                if (!string.IsNullOrEmpty(token))
                {
                    _authToken = token;
                    _authExpireAt = DateTime.Now.AddHours(20); // JWT 有效期 24h，提前续期
                    _httpClient.DefaultRequestHeaders.Remove("Authorization");
                    _httpClient.DefaultRequestHeaders.Add("Authorization", $"Bearer {token}");
                    return;
                }
            }
            throw new HttpRequestException(Loc.T("auth.failed", (int)resp.StatusCode, apiBase));
        }
        catch (HttpRequestException)
        {
            throw;
        }
        catch (Exception ex)
        {
            throw new HttpRequestException(Loc.T("auth.unreachable", apiBase, ex.Message));
        }
    }

    private IMqttClient? _mqttClient;
    private bool _mqttConnected = false;
    private int _mqttReconnectAttempts = 0;
    private bool _isDisconnecting = false;

    // 批量模拟设备集合
    private readonly List<SimulatedDevice> _devices = new();
    private SimulationScenario _scenario = SimulationScenario.Presets[0];

    // 曲线图数据（温度/转速历史）
    private readonly List<double> _chartTemps = new();
    private readonly List<double> _chartSpeeds = new();
    private const int CHART_MAX_POINTS = 120;

    private double _temperature = 45.0;
    private double _speed = 1200;
    private double _pressure = 1.5;
    private double _power = 50;
    private string _status = "ONLINE";

    public MainWindow()
    {
        InitializeComponent();

        _simulationTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(2000) };
        _simulationTimer.Tick += SimulationTimer_Tick;

        _sendRateTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        _sendRateTimer.Tick += SendRateTimer_Tick;
        _sendRateTimer.Start();

        // 上位机时钟
        _clockTimer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        _clockTimer.Tick += (_, _) => clockText.Text = DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss");
        _clockTimer.Start();
        clockText.Text = DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss");

        ApplyLightTheme();

        // 恢复上次配置（API/MQTT地址、参数、频率、场景、语言）
        LoadConfig();
        ApplyLanguage();

        // 启动时自动探测 API 网关与 EMQX 地址
        _ = AutoDetectServicesAsync();
    }

    /// <summary>
    /// 自动探测本地已运行的服务并填入配置（API 网关 9090 &gt; 看板 8085，EMQX 1883）
    /// </summary>
    private async Task AutoDetectServicesAsync()
    {
        // API 网关优先，其次看板服务
        foreach (var port in new[] { 9090, 8085 })
        {
            if (await IsPortOpenAsync("localhost", port, 800))
            {
                Dispatcher.Invoke(() => apiServerInput.Text = $"http://localhost:{port}");
                break;
            }
        }

        // EMQX MQTT Broker
        if (await IsPortOpenAsync("localhost", 1883, 800))
        {
            Dispatcher.Invoke(() =>
            {
                mqttServerInput.Text = "localhost";
                mqttPortInput.Text = "1883";
            });
        }
    }

    private static async Task<bool> IsPortOpenAsync(string host, int port, int timeoutMs)
    {
        try
        {
            using var client = new System.Net.Sockets.TcpClient();
            var task = client.ConnectAsync(host, port);
            var completed = await Task.WhenAny(task, Task.Delay(timeoutMs));
            if (completed != task) return false;
            return client.Connected;
        }
        catch
        {
            return false;
        }
    }

    private void BtnTheme_Click(object sender, RoutedEventArgs e)
    {
        _isDarkTheme = !_isDarkTheme;

        if (_isDarkTheme)
        {
            ApplyDarkTheme();
        }
        else
        {
            ApplyLightTheme();
        }

        UpdateThemeButtonText();
        UpdateSimulationStatusText();
    }

    private void BtnLanguage_Click(object sender, RoutedEventArgs e)
    {
        Localization.Instance.SetLanguage(Localization.Instance.IsEnglish ? Localization.Chinese : Localization.English);
        ApplyLanguage();
        SaveConfig();
    }

    private void UpdateThemeButtonText()
    {
        btnTheme.Content = Loc.T(_isDarkTheme ? "top.theme.light" : "top.theme.dark");
        btnTheme.ToolTip = Loc.T("top.theme.toggle");
    }

    private void UpdateConnectionStatusText()
    {
        apiStatusText.Text = Loc.T(_isConnected ? "status.api.connected" : "status.api.disconnected");
        mqttStatusText.Text = Loc.T(_mqttConnected ? "status.mqtt.connected" : "status.mqtt.disconnected");
    }

    private void UpdateSimulationButtonText()
    {
        btnStartSimulation.Content = Loc.T(_isSimulating ? "params.stop" : "params.start");
    }

    private void UpdateSimulationStatusText()
    {
        txtSimulationStatus.Text = Loc.T(_isSimulating ? "stats.running" : "stats.stopped");
        txtSimulationStatus.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString(_isSimulating ? "#10B981" : "#F87171"));
    }

    private void UpdateProtocolStatusText()
    {
        var running = new List<string>();
        if (_modbusServer?.IsRunning == true) running.Add($"Modbus TCP :{_modbusServer.Port}");
        if (_secsServer?.IsRunning == true) running.Add($"HSMS-SS :{_secsServer.Port}");
        txtProtocolStatus.Text = running.Count > 0
            ? Loc.T("protocol.status.running", string.Join(" / ", running))
            : Loc.T("protocol.status.idle");
    }

    private void ApplyLanguage()
    {
        btnLanguage.Content = Loc.IsEnglish ? "中文" : "EN";
        btnLanguage.ToolTip = Loc.T("top.lang.toggle");
        UpdateThemeButtonText();
        UpdateConnectionStatusText();
        UpdateSimulationButtonText();
        UpdateSimulationStatusText();
        UpdateProtocolStatusText();
        chartStatsText.Text = _chartTemps.Count > 0
            ? Loc.T("chart.stats", _chartTemps[^1], _chartSpeeds[^1])
            : string.Empty;
    }

    private void ApplyDarkTheme()
    {
        Background = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#0B1220"));
        SetThemeColors(
            windowBg: "#0B1220",
            cardBg: "#111A2C",
            panelBg: "#0F172A",
            inputBg: "#0F172A",
            border: "#1E293B",
            text: "#E2E8F0",
            muted: "#64748B",
            faint: "#94A3B8",
            dimmer: "#475569",
            accent: "#38BDF8",
            logText: "#4ADE80");
        txtRealTimeData.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#4ADE80"));
        tempValue.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#F59E0B"));
        speedValue.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#06B6D4"));
        pressureValue.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#8B5CF6"));
        powerValue.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#34D399"));
        txtMessageCount.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#38BDF8"));
        txtSimulationStatus.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#F87171"));
        txtLastSend.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#34D399"));
        txtSendRate.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#A78BFA"));
        clockText.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#38BDF8"));
    }

    private void ApplyLightTheme()
    {
        Background = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#F1F5F9"));
        SetThemeColors(
            windowBg: "#F1F5F9",
            cardBg: "#FFFFFF",
            panelBg: "#F8FAFC",
            inputBg: "#FFFFFF",
            border: "#E2E8F0",
            text: "#1E293B",
            muted: "#64748B",
            faint: "#94A3B8",
            dimmer: "#94A3B8",
            accent: "#0EA5E9",
            logText: "#059669");
        txtRealTimeData.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#059669"));
        tempValue.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#D97706"));
        speedValue.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#0891B2"));
        pressureValue.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#7C3AED"));
        powerValue.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#059669"));
        txtMessageCount.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#0284C7"));
        txtSimulationStatus.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#DC2626"));
        txtLastSend.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#059669"));
        txtSendRate.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#7C3AED"));
        clockText.Foreground = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#0EA5E9"));
    }

    /// <summary>
    /// 更新主题色资源（DynamicResource 全局生效）
    /// </summary>
    private void SetThemeColors(string windowBg, string cardBg, string panelBg, string inputBg,
        string border, string text, string muted, string faint, string dimmer, string accent, string logText)
    {
        SetBrush("ThemeWindowBg", windowBg);
        SetBrush("ThemeCardBg", cardBg);
        SetBrush("ThemePanelBg", panelBg);
        SetBrush("ThemeInputBg", inputBg);
        SetBrush("ThemeBorder", border);
        SetBrush("ThemeText", text);
        SetBrush("ThemeMuted", muted);
        SetBrush("ThemeFaint", faint);
        SetBrush("ThemeDimmer", dimmer);
        SetBrush("ThemeAccent", accent);
        SetBrush("ThemeLogText", logText);
    }

    private void SetBrush(string key, string hex)
    {
        // 直接替换为新 brush（XAML 资源默认 frozen 只读，不能修改 Color）
        Resources[key] = new SolidColorBrush((Color)ColorConverter.ConvertFromString(hex));
    }

    private async void BtnConnect_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            string apiBase = apiServerInput.Text.TrimEnd('/');

            // 全链路 JWT 鉴权：先登录拿 token 再请求
            await EnsureAuthAsync();

            var response = await _httpClient.GetAsync($"{apiBase}/api/dashboard/devices");

            if (response.IsSuccessStatusCode)
            {
                _isConnected = true;
                UpdateConnectionStatusText();
                apiDot.Fill = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#10B981"));
                statusBar.Text = Loc.T("status.connectedApi", apiBase);

                btnConnect.IsEnabled = false;
                btnDisconnect.IsEnabled = true;
                btnStartSimulation.IsEnabled = true;
                LoadDeviceList();

                // 连接 MQTT（失败不阻断，仅提示）

                await ConnectMqttAsync();
            }
            else
            {
                throw new HttpRequestException($"HTTP {(int)response.StatusCode}");
            }
        }
        catch (Exception ex)
        {
            MessageBox.Show(Loc.T("status.connectFailed", ex.Message), Loc.T("dialog.error"), MessageBoxButton.OK, MessageBoxImage.Error);
            statusBar.Text = Loc.T("status.connectFailed", ex.Message);
        }
    }

    /// <summary>
    /// 连接 EMQX MQTT Broker（网关订阅 mes/device/+/data），断开后自动重连
    /// </summary>
    private async Task ConnectMqttAsync()
    {
        try
        {
            var factory = new MqttFactory();
            _mqttClient = factory.CreateMqttClient();

            string host = mqttServerInput.Text.Trim();
            int port = int.TryParse(mqttPortInput.Text.Trim(), out var p) ? p : 1883;
            string deviceCode = devIdInput.Text.Trim();

            var optionsBuilder = new MqttClientOptionsBuilder()
                .WithTcpServer(host, port)
                .WithClientId($"mes-simulator-{deviceCode}-{Guid.NewGuid().ToString("N")[..8]}")
                .WithCleanSession()
                .WithTimeout(TimeSpan.FromSeconds(10));

            // EMQX 已启用认证/ACL：使用 mes-device 账号发布遥测主题
            string mqttUsername = mqttUsernameInput.Text.Trim();
            if (!string.IsNullOrWhiteSpace(mqttUsername))
            {
                optionsBuilder = optionsBuilder.WithCredentials(mqttUsername, mqttPasswordInput.Password);
            }

            var options = optionsBuilder.Build();

            _mqttClient.ConnectedAsync += args =>
            {
                _mqttConnected = true;
                _mqttReconnectAttempts = 0;
                Dispatcher.Invoke(() =>
                {
                    UpdateConnectionStatusText();
                    mqttDot.Fill = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#10B981"));
                    statusBar.Text = Loc.T("status.connectedBoth", host, port);
                });
                return Task.CompletedTask;
            };
            _mqttClient.DisconnectedAsync += args =>
            {
                _mqttConnected = false;
                Dispatcher.Invoke(() =>
                {
                    UpdateConnectionStatusText();
                    mqttDot.Fill = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#EF4444"));
                    statusBar.Text = Loc.T("status.mqttDisconnectedHttpOnly");
                });
                // 自动重连（最多重试 5 次，间隔 5 秒）
                if (_isConnected && !_isDisconnecting)
                {
                    _ = Task.Run(async () =>
                    {
                        await Task.Delay(5000);
                        if (_isConnected && !_isDisconnecting && _mqttClient != null && !_mqttClient.IsConnected)
                        {
                            _mqttReconnectAttempts++;
                            if (_mqttReconnectAttempts <= 5)
                            {
                                Dispatcher.Invoke(() => statusBar.Text = Loc.T("status.mqttReconnecting", _mqttReconnectAttempts));
                                try { await ConnectMqttAsync(); } catch { /* 下轮再试 */ }
                            }
                        }
                    });
                }
                return Task.CompletedTask;
            };

            await _mqttClient.ConnectAsync(options);
            _mqttConnected = _mqttClient.IsConnected;
            if (_mqttConnected)
            {
                UpdateConnectionStatusText();
                mqttDot.Fill = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#10B981"));
                statusBar.Text = Loc.T("status.connectedBoth", host, port);
            }
        }
        catch (Exception ex)
        {
            _mqttConnected = false;
            UpdateConnectionStatusText();
            mqttDot.Fill = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#EF4444"));
            statusBar.Text = Loc.T("status.apiConnectedMqttFailed", ex.Message);
        }
    }

    /// <summary>
    /// 通过 MQTT 发布遥测数据（topic: mes/device/{deviceCode}/data）
    /// </summary>
    private async Task<bool> PublishMqttTelemetryAsync(string deviceCode, string status,
        double? temperature = null, double? speed = null)
    {
        if (_mqttClient?.IsConnected != true) return false;

        try
        {
            var payload = new
            {
                timestamp = DateTime.UtcNow,
                dataType = "telemetry",
                status = status,
                data = new
                {
                    temperature = Math.Round(temperature ?? _temperature, 2),
                    speed = Math.Round(speed ?? _speed, 2),
                    pressure = Math.Round(_pressure, 2),
                    power = Math.Round(_power, 2)
                }
            };

            var message = new MqttApplicationMessageBuilder()
                .WithTopic($"mes/device/{deviceCode}/data")
                .WithPayload(JsonConvert.SerializeObject(payload))
                .WithQualityOfServiceLevel(MQTTnet.Protocol.MqttQualityOfServiceLevel.AtLeastOnce)
                .Build();

            await _mqttClient.PublishAsync(message);
            return true;
        }
        catch (Exception ex)
        {
            statusBar.Text = Loc.T("status.mqttPublishFailed", ex.Message);
            return false;
        }
    }

    private async void LoadDeviceList()
    {
        try
        {
            string apiBase = apiServerInput.Text.TrimEnd('/');
            await EnsureAuthAsync();
            var response = await _httpClient.GetAsync($"{apiBase}/api/dashboard/devices");
            
            if (response.IsSuccessStatusCode)
            {
                var json = await response.Content.ReadAsStringAsync();
                // 后端返回包装结构 {code, message, data:[...]}
                var wrapper = JsonConvert.DeserializeObject<dynamic>(json);
                var data = wrapper?.data as Newtonsoft.Json.Linq.JArray;
                var devices = data?.ToObject<List<DeviceStatus>>();
                if (devices != null)
                {
                    // 同步到本地模拟列表（已有设备保留 Selected 状态，新增设备默认选中）
                    var existingCodes = new HashSet<string>(_devices.Select(d => d.DeviceCode));
                    foreach (var dev in devices)
                    {
                        if (existingCodes.Contains(dev.DeviceCode)) continue;
                        _devices.Add(new SimulatedDevice(dev.DeviceCode, dev.DeviceName, dev.DeviceType)
                        {
                            Status = dev.Status,
                            Temperature = dev.Temperature,
                            Speed = dev.Speed,
                            Pressure = 1.5,
                            Power = 50,
                            TempOffset = (_random.NextDouble() - 0.5) * 3,
                            SpeedOffset = (_random.NextDouble() - 0.5) * 80,
                            Selected = true,
                            Created = true,
                        });
                    }
                    RefreshDeviceListBox();
                    statusBar.Text = Loc.T("status.devicesLoaded", devices.Count);
                }
            }
        }
        catch (Exception ex)
        {
            statusBar.Text = Loc.T("status.loadDevicesFailed", ex.Message);
        }
    }

    private void DeviceListBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (deviceListBox.SelectedItem is DeviceStatus selected)
        {
            devIdInput.Text = selected.DeviceCode;
            devNameInput.Text = selected.DeviceName;
            
            for (int i = 0; i < cmbDeviceType.Items.Count; i++)
            {
                var item = cmbDeviceType.Items[i] as ComboBoxItem;
                if (item?.Tag?.ToString() == selected.DeviceType || item?.Content?.ToString() == selected.DeviceType)
                {
                    cmbDeviceType.SelectedIndex = i;
                    break;
                }
            }
        }
    }

    private async void BtnUpdate_Click(object sender, RoutedEventArgs e)
    {
        if (!_isConnected)
        {
            MessageBox.Show(Loc.T("msg.connectFirst"), Loc.T("dialog.notice"), MessageBoxButton.OK, MessageBoxImage.Warning);
            return;
        }

        try
        {
            string deviceCode = devIdInput.Text.Trim();
            string deviceName = devNameInput.Text.Trim();
            string deviceType = (cmbDeviceType.SelectedItem as ComboBoxItem)?.Tag?.ToString() ?? "CNC";

            var deviceData = new
            {
                deviceCode = deviceCode,
                deviceName = deviceName,
                deviceType = deviceType
            };

            string json = JsonConvert.SerializeObject(deviceData);
            var content = new StringContent(json, Encoding.UTF8, "application/json");

            string apiBase = apiServerInput.Text.TrimEnd('/');
            await EnsureAuthAsync();
            var response = await _httpClient.PutAsync($"{apiBase}/api/dashboard/device", content);

            if (response.IsSuccessStatusCode)
            {
                statusBar.Text = Loc.T("status.deviceUpdated", deviceCode);
                LoadDeviceList();
            }
            else
            {
                throw new HttpRequestException($"HTTP {(int)response.StatusCode}");
            }
        }
        catch (Exception ex)
        {
            MessageBox.Show(Loc.T("status.updateDeviceFailed", ex.Message), Loc.T("dialog.error"), MessageBoxButton.OK, MessageBoxImage.Error);
            statusBar.Text = Loc.T("status.updateDeviceFailed", ex.Message);
        }
    }

    private async void BtnCreate_Click(object sender, RoutedEventArgs e)
    {
        if (!_isConnected)
        {
            MessageBox.Show(Loc.T("msg.connectFirst"), Loc.T("dialog.notice"), MessageBoxButton.OK, MessageBoxImage.Warning);
            return;
        }

        try
        {
            string deviceCode = devIdInput.Text.Trim();
            string deviceName = devNameInput.Text.Trim();
            string deviceType = (cmbDeviceType.SelectedItem as ComboBoxItem)?.Tag?.ToString() ?? "CNC";
            string status = (cmbStatus.SelectedItem as ComboBoxItem)?.Tag?.ToString() ?? "ONLINE";

            var deviceData = new
            {
                deviceCode = deviceCode,
                deviceName = deviceName,
                deviceType = deviceType,
                status = status,
                temperature = Math.Round(_temperature, 1),
                speed = _speed
            };

            string json = JsonConvert.SerializeObject(deviceData);
            var content = new StringContent(json, Encoding.UTF8, "application/json");

            string apiBase = apiServerInput.Text.TrimEnd('/');
            await EnsureAuthAsync();
            var response = await _httpClient.PostAsync($"{apiBase}/api/dashboard/device", content);

            if (response.IsSuccessStatusCode)
            {
                // 加入本地模拟列表（参与多台动态模拟）
                if (_devices.All(d => d.DeviceCode != deviceCode))
                {
                    _devices.Add(new SimulatedDevice(deviceCode, deviceName, deviceType)
                    {
                        Status = status,
                        Temperature = _temperature,
                        Speed = _speed,
                        Pressure = _pressure,
                        Power = _power,
                        TempOffset = (_random.NextDouble() - 0.5) * 3,
                        SpeedOffset = (_random.NextDouble() - 0.5) * 80,
                    });
                    RefreshDeviceListBox();
                }
                statusBar.Text = Loc.T("status.deviceCreated", deviceCode, _devices.Count);
                MessageBox.Show(Loc.T("msg.deviceCreated", deviceCode), Loc.T("dialog.success"), MessageBoxButton.OK, MessageBoxImage.Information);
                LoadDeviceList();
            }
            else
            {
                throw new HttpRequestException($"HTTP {(int)response.StatusCode}");
            }
        }
        catch (Exception ex)
        {
            MessageBox.Show(Loc.T("status.createDeviceFailed", ex.Message), Loc.T("dialog.error"), MessageBoxButton.OK, MessageBoxImage.Error);
            statusBar.Text = Loc.T("status.createDeviceFailed", ex.Message);
        }
    }

    private async void BtnDelete_Click(object sender, RoutedEventArgs e)
    {
        if (!_isConnected)
        {
            MessageBox.Show(Loc.T("msg.connectFirst"), Loc.T("dialog.notice"), MessageBoxButton.OK, MessageBoxImage.Warning);
            return;
        }

        try
        {
            var result = MessageBox.Show(Loc.T("confirm.deleteDevice", devIdInput.Text), Loc.T("confirm.deleteTitle"), MessageBoxButton.YesNo, MessageBoxImage.Question);
            if (result != MessageBoxResult.Yes) return;

            string code = devIdInput.Text.Trim();
            string apiBase = apiServerInput.Text.TrimEnd('/');
            await EnsureAuthAsync();
            var response = await _httpClient.DeleteAsync($"{apiBase}/api/dashboard/device/" + code);

            if (response.IsSuccessStatusCode)
            {
                // 同步移除本地模拟设备
                _devices.RemoveAll(d => d.DeviceCode == code);
                RefreshDeviceListBox();
                statusBar.Text = Loc.T("status.deviceDeleted", code, _devices.Count);
                MessageBox.Show(Loc.T("msg.deviceDeleted", code), Loc.T("dialog.success"), MessageBoxButton.OK, MessageBoxImage.Information);
                LoadDeviceList();
            }
            else
            {
                throw new HttpRequestException($"HTTP {(int)response.StatusCode}");
            }
        }
        catch (Exception ex)
        {
            MessageBox.Show(Loc.T("status.deleteDeviceFailed", ex.Message), Loc.T("dialog.error"), MessageBoxButton.OK, MessageBoxImage.Error);
            statusBar.Text = Loc.T("status.deleteDeviceFailed", ex.Message);
        }
    }

    /// <summary>
    /// 清空全部设备（后端 + 本地模拟列表）
    /// </summary>
    private async void BtnDeleteAll_Click(object sender, RoutedEventArgs e)
    {
        if (!_isConnected)
        {
            MessageBox.Show(Loc.T("msg.connectFirst"), Loc.T("dialog.notice"), MessageBoxButton.OK, MessageBoxImage.Warning);
            return;
        }

        var result = MessageBox.Show(Loc.T("confirm.clearAll"), Loc.T("confirm.clearTitle"), MessageBoxButton.YesNo, MessageBoxImage.Warning);
        if (result != MessageBoxResult.Yes) return;

        try
        {
            _isSimulating = false;
            _simulationTimer.Stop();
            UpdateSimulationButtonText();
            UpdateSimulationStatusText();

            string apiBase = apiServerInput.Text.TrimEnd('/');
            await EnsureAuthAsync();
            var response = await _httpClient.DeleteAsync($"{apiBase}/api/dashboard/devices/all");

            if (response.IsSuccessStatusCode)
            {
                _devices.Clear();
                RefreshDeviceListBox();
                statusBar.Text = Loc.T("status.clearedAll");
                AppendRealTimeData($"[{DateTime.Now:HH:mm:ss}] {Loc.T("log.clearedAll")}");
                LoadDeviceList();
            }
            else
            {
                throw new HttpRequestException($"HTTP {(int)response.StatusCode}");
            }
        }
        catch (Exception ex)
        {
            MessageBox.Show(Loc.T("status.clearFailed", ex.Message), Loc.T("dialog.error"), MessageBoxButton.OK, MessageBoxImage.Error);
            statusBar.Text = Loc.T("status.clearFailed", ex.Message);
        }
    }

    private async void BtnDisconnect_Click(object sender, RoutedEventArgs e)
    {
        _isSimulating = false;
        _simulationTimer.Stop();
        _isDisconnecting = true;

        _isConnected = false;
        UpdateConnectionStatusText();
        apiDot.Fill = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#EF4444"));
        mqttDot.Fill = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#EF4444"));
        statusBar.Text = Loc.T("status.disconnected");

        btnConnect.IsEnabled = true;
        btnDisconnect.IsEnabled = false;
        btnStartSimulation.IsEnabled = false;
        UpdateSimulationButtonText();
        UpdateSimulationStatusText();

        // 断开 MQTT
        if (_mqttClient != null)
        {
            try
            {
                if (_mqttClient.IsConnected)
                {
                    await _mqttClient.DisconnectAsync();
                }
                _mqttClient.Dispose();
            }
            catch { /* 忽略断开异常 */ }
            _mqttClient = null;
            _mqttConnected = false;
        }
        _isDisconnecting = false;
    }

    private void BtnStartSimulation_Click(object sender, RoutedEventArgs e)
    {
        if (_isSimulating)
        {
            _isSimulating = false;
            _simulationTimer.Stop();
        }
        else
        {
            if (!_isConnected)
            {
                MessageBox.Show(Loc.T("msg.connectBackendFirst"), Loc.T("dialog.notice"), MessageBoxButton.OK, MessageBoxImage.Warning);
                return;
            }

            _isSimulating = true;
            _simulationTimer.Start();
        }

        UpdateSimulationButtonText();
        UpdateSimulationStatusText();
    }

    private async void SimulationTimer_Tick(object? sender, EventArgs e)
    {
        if (!_isConnected) return;

        var scenario = _scenario;

        // 单设备模式（未批量创建时）：沿用现有控件参数 + 场景基准
        if (_devices.Count == 0)
        {
            if (chkAutoTemperature.IsChecked == true)
            {
                _temperature = _simulationEngine.NextTemperature(_temperature, scenario);
                sliderTemp.Value = _temperature;
            }

            if (chkAutoSpeed.IsChecked == true)
            {
                _speed = _simulationEngine.NextSpeed(_speed, scenario);
                sliderSpeed.Value = _speed;
            }

            if (chkAutoStatus.IsChecked == true && _simulationEngine.ShouldChangeStatus(scenario))
            {
                _status = _simulationEngine.NextStatus();
                cmbStatus.SelectedIndex = _status switch { "ONLINE" => 0, "OFFLINE" => 1, "ALARM" => 2, "MAINTENANCE" => 3, _ => 0 };
            }

            UpdateSingleDeviceSnapshot();
            await SendDeviceDataAsync();
        }
        else
        {
            // 批量设备模式：只模拟勾选的设备，每台独立随机游走
            var activeDevices = _devices.Where(d => d.Selected).ToList();
            if (activeDevices.Count == 0)
            {
                // 未勾选任何设备：退化为单台模式
                UpdateSingleDeviceSnapshot();
                await SendDeviceDataAsync();
                return;
            }

            bool autoTemp = chkAutoTemperature.IsChecked == true;
            bool autoSpeed = chkAutoSpeed.IsChecked == true;
            bool autoStatus = chkAutoStatus.IsChecked == true;

            foreach (var dev in activeDevices)
            {
                _simulationEngine.StepDevice(dev, scenario, autoTemp, autoSpeed, autoStatus);
            }

            _snapshotStore.Update(activeDevices.Select(DeviceSimulationEngine.ToTelemetry));
            await SendBatchDeviceDataAsync(activeDevices);
        }

        // 曲线图数据（使用当前选中设备或勾选设备中的第一台）
        var activeForChart = _devices.Where(d => d.Selected).ToList();
        var chartSrc = activeForChart.Count > 0 ? activeForChart[0] : _devices.FirstOrDefault();
        var chartTemp = chartSrc?.Temperature ?? _temperature;
        var chartSpeed = chartSrc?.Speed ?? _speed;
        _chartTemps.Add(chartTemp);
        _chartSpeeds.Add(chartSpeed);
        if (_chartTemps.Count > CHART_MAX_POINTS) { _chartTemps.RemoveAt(0); _chartSpeeds.RemoveAt(0); }
        DrawChart();
    }

    private void SendRateTimer_Tick(object? sender, EventArgs e)
    {
        long sendRate = _messageCount - _lastMessageCount;
        txtSendRate.Text = $"{sendRate}/s";
        _lastMessageCount = _messageCount;
    }

    private async Task SendDeviceDataAsync()
    {
        if (!_isConnected) return;

        try
        {
            string deviceId = devIdInput.Text;
            string deviceName = devNameInput.Text;
            string deviceType = (cmbDeviceType.SelectedItem as ComboBoxItem)?.Tag?.ToString() ?? "CNC";
            var statusTag = ((cmbStatus.SelectedItem as ComboBoxItem)?.Tag?.ToString()) ?? "ONLINE";

            var deviceData = new
            {
                deviceCode = deviceId,
                deviceName = deviceName,
                deviceType = deviceType,
                status = statusTag,
                temperature = Math.Round(_temperature, 2),
                speed = Math.Round(_speed, 2),
                lastHeartbeat = DateTime.UtcNow
            };

            string apiBase = apiServerInput.Text.TrimEnd('/');
            await EnsureAuthAsync();
            var response = await _httpClient.PostAsJsonAsync($"{apiBase}/api/dashboard/device/simulate", deviceData);

            if (response.IsSuccessStatusCode)
            {
                _messageCount++;
                txtMessageCount.Text = _messageCount.ToString();
                txtLastSend.Text = DateTime.Now.ToString("HH:mm:ss");

                var json = JsonConvert.SerializeObject(deviceData, Formatting.None);
                AppendRealTimeData($"[{DateTime.Now:HH:mm:ss}] {json}");
                statusBar.Text = Loc.T("status.dataSent");
            }
            else
            {
                AppendRealTimeData($"[ERROR] HTTP {(int)response.StatusCode}");
            }

            // 双通道：同时发布 MQTT 遥测（走 EMQX → .NET网关 → Kafka → 看板）
            await PublishMqttTelemetryAsync(deviceId, statusTag);
        }
        catch (Exception ex)
        {
            AppendRealTimeData($"[ERROR] {ex.Message}");
            statusBar.Text = Loc.T("status.sendFailed", ex.Message);
        }
    }

    /// <summary>
    /// 批量设备模拟：全部设备 HTTP 推送（每台一条）+ MQTT 增强通道
    /// </summary>
    private async Task SendBatchDeviceDataAsync(List<SimulatedDevice>? devices = null)
    {
        var targets = devices ?? _devices.Where(d => d.Selected).ToList();
        if (!_isConnected || targets.Count == 0) return;

        try
        {
            string apiBase = apiServerInput.Text.TrimEnd('/');
            int httpSent = 0;
            int mqttSent = 0;

            // HTTP 推送全部设备（保证不依赖 MQTT 也能看到全部设备动态）
            foreach (var dev in targets)
            {
                var deviceData = new
                {
                    deviceCode = dev.DeviceCode,
                    deviceName = dev.DeviceName,
                    deviceType = dev.DeviceType,
                    status = dev.Status,
                    temperature = Math.Round(dev.Temperature, 2),
                    speed = Math.Round(dev.Speed, 2),
                    lastHeartbeat = DateTime.UtcNow
                };
                try
                {
            await EnsureAuthAsync();
                    var resp = await _httpClient.PostAsJsonAsync($"{apiBase}/api/dashboard/device/simulate", deviceData);
                    if (resp.IsSuccessStatusCode) httpSent++;
                }
                catch { /* 单台失败不中断 */ }
            }

            // MQTT 推送全部设备（高吞吐增强通道）
            foreach (var dev in targets)
            {
                if (await PublishMqttTelemetryAsync(dev.DeviceCode, dev.Status, dev.Temperature, dev.Speed))
                    mqttSent++;
            }

            if (httpSent > 0 || mqttSent > 0)
            {
                _messageCount += Math.Max(httpSent, mqttSent);
                txtMessageCount.Text = _messageCount.ToString();
                txtLastSend.Text = DateTime.Now.ToString("HH:mm:ss");
                AppendRealTimeData($"[{DateTime.Now:HH:mm:ss}] {Loc.T("log.batchPush", targets.Count, httpSent, mqttSent)}");
                statusBar.Text = Loc.T("status.batchPush", targets.Count, httpSent);
            }
            else
            {
                AppendRealTimeData($"[ERROR] {Loc.T("log.batchAllFailed")}");
            }
        }
        catch (Exception ex)
        {
            AppendRealTimeData($"[ERROR] {ex.Message}");
            statusBar.Text = Loc.T("status.batchSendFailed", ex.Message);
        }
    }

    /// <summary>
    /// 批量创建设备（调用后端 batch 接口）
    /// </summary>
    private async void BtnBatchCreate_Click(object sender, RoutedEventArgs e)
    {
        if (!_isConnected)
        {
            MessageBox.Show(Loc.T("msg.connectFirst"), Loc.T("dialog.notice"), MessageBoxButton.OK, MessageBoxImage.Warning);
            return;
        }

        int count = 0;
        if (!int.TryParse(batchCountInput.Text.Trim(), out count) || count <= 0)
        {
            MessageBox.Show(Loc.T("batch.invalidCount"), Loc.T("dialog.notice"), MessageBoxButton.OK, MessageBoxImage.Warning);
            return;
        }
        count = Math.Min(count, 1000);

        try
        {
            statusBar.Text = Loc.T("status.batchCreating", count);
            var payload = new List<object>();
            for (int i = 1; i <= count; i++)
            {
                var code = $"DEV-{i:D3}";
                var dev = new SimulatedDevice(code, Loc.T("batch.defaultName", i), "CNC")
                {
                    Temperature = _scenario.BaseTemp + (_random.NextDouble() - 0.5) * 6,
                    Speed = _scenario.BaseSpeed + (_random.NextDouble() - 0.5) * _scenario.SpeedJitter * 2,
                    Pressure = 1.5,
                    Power = 50,
                    Status = _scenario.DefaultStatus,
                    TempOffset = (_random.NextDouble() - 0.5) * 4,
                    SpeedOffset = (_random.NextDouble() - 0.5) * 100,
                };
                _devices.Add(dev);
                payload.Add(new
                {
                    deviceCode = dev.DeviceCode,
                    deviceName = dev.DeviceName,
                    deviceType = dev.DeviceType,
                    status = dev.Status,
                    temperature = Math.Round(dev.Temperature, 2),
                    speed = Math.Round(dev.Speed, 2),
                    lastHeartbeat = DateTime.UtcNow
                });
            }

            string apiBase = apiServerInput.Text.TrimEnd('/');
            await EnsureAuthAsync();
            var response = await _httpClient.PostAsJsonAsync($"{apiBase}/api/dashboard/device/batch", payload);
            if (response.IsSuccessStatusCode)
            {
                var body = await response.Content.ReadAsStringAsync();
                var result = JsonConvert.DeserializeObject<dynamic>(body);
                int created = result?.data ?? count;
                statusBar.Text = Loc.T("status.batchCreated", created, _devices.Count);
                AppendRealTimeData($"[{DateTime.Now:HH:mm:ss}] {Loc.T("log.batchCreated", created)}");
                RefreshDeviceListBox();
                // 批量创建后自动开始模拟
                if (!_isSimulating && btnStartSimulation.IsEnabled)
                {
                    _isSimulating = true;
                    _simulationTimer.Start();
                    UpdateSimulationButtonText();
                    UpdateSimulationStatusText();
                }
            }
            else
            {
                statusBar.Text = Loc.T("status.batchFailed", (int)response.StatusCode, _devices.Count);
                AppendRealTimeData($"[ERROR] {Loc.T("log.batchFailedHttp", (int)response.StatusCode)}");
                RefreshDeviceListBox();
            }
        }
        catch (Exception ex)
        {
            MessageBox.Show(Loc.T("status.batchFailedEx", ex.Message), Loc.T("dialog.error"), MessageBoxButton.OK, MessageBoxImage.Error);
            statusBar.Text = Loc.T("status.batchFailedEx", ex.Message);
        }
    }

    private void RefreshDeviceListBox()
    {
        deviceListBox.ItemsSource = null;
        deviceListBox.ItemsSource = _devices;
    }

    private void AppendRealTimeData(string text)
    {
        Dispatcher.Invoke(() =>
        {
            var sb = new StringBuilder();
            sb.AppendLine(text);
            var lines = txtRealTimeData.Text.Split('\n');
            for (int i = 0; i < Math.Min(lines.Length, 50); i++)
                if (!string.IsNullOrWhiteSpace(lines[i])) sb.AppendLine(lines[i]);
            txtRealTimeData.Text = sb.ToString();
            txtRealTimeData.ScrollToEnd();
        });
    }

    private void SliderTemp_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (tempValue == null) return;
        _temperature = e.NewValue;
        tempValue.Text = Math.Round(_temperature, 1).ToString("F1");
    }

    private void SliderSpeed_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (speedValue == null) return;
        _speed = e.NewValue;
        speedValue.Text = Math.Round(_speed, 0).ToString("F0");
    }

    private void SliderPressure_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (pressureValue == null) return;
        _pressure = e.NewValue;
        pressureValue.Text = Math.Round(_pressure, 2).ToString("F2");
    }

    private void SliderPower_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (powerValue == null) return;
        _power = e.NewValue;
        powerValue.Text = Math.Round(_power, 0).ToString("F0");
    }

    private void UpdateSingleDeviceSnapshot()
    {
        _snapshotStore.Update(new[]
        {
            new SimulatedTelemetry(
                devIdInput.Text,
                devNameInput.Text,
                _status,
                _temperature,
                _speed,
                _pressure,
                _power)
        });
    }

    private async void BtnProtocolApply_Click(object sender, RoutedEventArgs e)
    {
        await StopProtocolServersAsync();
        var started = new List<string>();

        try
        {
            if (chkModbusSlave.IsChecked == true)
            {
                if (!int.TryParse(modbusPortInput.Text.Trim(), out var port) || port is < 1 or > 65535)
                {
                    throw new InvalidOperationException(Loc.T("protocol.error.modbusPort"));
                }

                _modbusServer = new ModbusTcpSlaveServer(_snapshotStore, port);
                _modbusServer.Start();
                started.Add($"Modbus TCP :{_modbusServer.Port}");
            }

            if (chkSecsSlave.IsChecked == true)
            {
                if (!int.TryParse(secsPortInput.Text.Trim(), out var port) || port is < 1 or > 65535)
                {
                    throw new InvalidOperationException(Loc.T("protocol.error.hsmsPort"));
                }

                _secsServer = new HsmsGemServer(_snapshotStore, port);
                _secsServer.Start();
                started.Add($"HSMS-SS :{_secsServer.Port}");
            }

            UpdateProtocolStatusText();
            AppendRealTimeData($"[{DateTime.Now:HH:mm:ss}] {Loc.T("log.protocol", txtProtocolStatus.Text)}");
        }
        catch (Exception ex)
        {
            await StopProtocolServersAsync();
            txtProtocolStatus.Text = Loc.T("protocol.status.failed", ex.Message);
            MessageBox.Show(ex.Message, Loc.T("protocol.dialogTitle"), MessageBoxButton.OK, MessageBoxImage.Warning);
        }
    }

    private async Task StopProtocolServersAsync()
    {
        if (_modbusServer != null)
        {
            await _modbusServer.DisposeAsync();
            _modbusServer = null;
        }

        if (_secsServer != null)
        {
            await _secsServer.DisposeAsync();
            _secsServer = null;
        }
    }

    private void BtnApplyParams_Click(object sender, RoutedEventArgs e)
    {
        _status = ((cmbStatus.SelectedItem as ComboBoxItem)?.Tag?.ToString()) ?? "ONLINE";
        statusBar.Text = Loc.T("status.paramsUpdated", _status);
    }

    // ─── 场景预设 ───
    private void CmbScenario_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        // XAML 初始化时 SelectedIndex="0" 会触发本事件，此时控件可能尚未全部初始化
        if (sliderTemp == null || sliderSpeed == null || cmbStatus == null) return;
        if (cmbScenario.SelectedItem is not ComboBoxItem item || cmbScenario.SelectedIndex < 0) return;
        var name = item.Tag?.ToString() ?? "正常运行";
        var scenario = SimulationScenario.Presets.FirstOrDefault(s => s.Name == name) ?? SimulationScenario.Presets[0];
        _scenario = scenario;

        // 应用场景基准值到当前参数
        _temperature = scenario.BaseTemp;
        _speed = scenario.BaseSpeed;
        _status = scenario.DefaultStatus;
        sliderTemp.Value = _temperature;
        sliderSpeed.Value = _speed;
        cmbStatus.SelectedIndex = _status switch { "ONLINE" => 0, "OFFLINE" => 1, "ALARM" => 2, "MAINTENANCE" => 3, _ => 0 };

        // 勾选的设备：重置为场景状态
        foreach (var dev in _devices.Where(d => d.Selected))
        {
            dev.Status = scenario.DefaultStatus;
            dev.Temperature = scenario.BaseTemp + dev.TempOffset;
            dev.Speed = scenario.BaseSpeed + dev.SpeedOffset;
        }

        statusBar.Text = Loc.T("status.scenarioSwitched", Loc.ScenarioName(scenario.Name), scenario.BaseTemp, scenario.BaseSpeed, (int)(scenario.AlarmRate * 100));
    }

    // ─── 发送频率 ───
    private void CmbSendInterval_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (_simulationTimer == null || cmbSendInterval.SelectedItem is not ComboBoxItem item) return;
        if (int.TryParse(item.Tag?.ToString(), out var ms) && ms >= 100)
        {
            _simulationTimer.Interval = TimeSpan.FromMilliseconds(ms);
        }
    }

    // ─── 实时曲线 ───
    private void ChartCanvas_SizeChanged(object sender, SizeChangedEventArgs e)
    {
        DrawChart();
    }

    private void DrawChart()
    {
        if (chartCanvas == null) return;
        chartCanvas.Children.Clear();
        var w = chartCanvas.ActualWidth;
        var h = chartCanvas.ActualHeight;
        if (w <= 10 || h <= 10 || _chartTemps.Count < 2) return;

        // 网格线
        for (int i = 0; i <= 4; i++)
        {
            var gy = h * i / 4;
            chartCanvas.Children.Add(new Line
            {
                X1 = 0, Y1 = gy, X2 = w, Y2 = gy,
                Stroke = new SolidColorBrush((Color)ColorConverter.ConvertFromString("#334155")),
                StrokeThickness = 0.5
            });
        }

        // 温度曲线（橙色） — 左侧 0~100 轴
        DrawSeries(_chartTemps, 0, 100, "#F59E0B", w, h);
        // 转速曲线（青色） — 右侧 0~2000 轴
        DrawSeries(_chartSpeeds, 0, 2000, "#06B6D4", w, h);

        // 统计文本
        var curT = _chartTemps[^1];
        var curS = _chartSpeeds[^1];
        chartStatsText.Text = Loc.T("chart.stats", curT, curS);
    }

    private void DrawSeries(List<double> data, double min, double max, string color, double w, double h)
    {
        if (data.Count < 2) return;
        var brush = new SolidColorBrush((Color)ColorConverter.ConvertFromString(color));
        var points = new PointCollection();
        for (int i = 0; i < data.Count; i++)
        {
            var x = w * i / (CHART_MAX_POINTS - 1);
            var y = h - (h - 8) * ((data[i] - min) / (max - min)) - 4;
            points.Add(new Point(x, y));
        }
        var poly = new Polyline { Points = points, Stroke = brush, StrokeThickness = 1.5 };
        poly.StrokeLineJoin = PenLineJoin.Round;
        chartCanvas.Children.Add(poly);
    }

    // ─── 配置持久化 ───
    private string ConfigPath => System.IO.Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
        "MESDeviceSimulator", "config.json");

    private void SaveConfig()
    {
        try
        {
            var dir = System.IO.Path.GetDirectoryName(ConfigPath);
            if (!Directory.Exists(dir)) Directory.CreateDirectory(dir!);
            var cfg = new
            {
                ApiServer = apiServerInput.Text,
                MqttServer = mqttServerInput.Text,
                MqttPort = mqttPortInput.Text,
                MqttUsername = mqttUsernameInput.Text,
                BatchCount = batchCountInput.Text,
                Scenario = cmbScenario.SelectedItem is ComboBoxItem si ? si.Tag?.ToString() : "正常运行",
                SendIntervalMs = cmbSendInterval.SelectedItem is ComboBoxItem ii ? ii.Tag?.ToString() : "2000",
                Temperature = _temperature,
                Speed = _speed,
                Pressure = _pressure,
                Power = _power,
                Status = _status,
                AutoTemp = chkAutoTemperature.IsChecked == true,
                AutoSpeed = chkAutoSpeed.IsChecked == true,
                AutoStatus = chkAutoStatus.IsChecked == true,
                Language = Localization.Instance.Language,
            };
            File.WriteAllText(ConfigPath, JsonConvert.SerializeObject(cfg, Formatting.Indented));
        }
        catch { /* 忽略持久化失败 */ }
    }

    private void LoadConfig()
    {
        try
        {
            if (!File.Exists(ConfigPath)) return;
            var cfg = JsonConvert.DeserializeObject<Dictionary<string, string>>(File.ReadAllText(ConfigPath));
            if (cfg == null) return;

            if (cfg.TryGetValue("Language", out var lang) && !string.IsNullOrWhiteSpace(lang)) Localization.Instance.SetLanguage(lang);
            if (cfg.TryGetValue("ApiServer", out var api) && !string.IsNullOrWhiteSpace(api)) apiServerInput.Text = api;
            if (cfg.TryGetValue("MqttServer", out var mqtt) && !string.IsNullOrWhiteSpace(mqtt)) mqttServerInput.Text = mqtt;
            if (cfg.TryGetValue("MqttPort", out var port) && !string.IsNullOrWhiteSpace(port)) mqttPortInput.Text = port;
            if (cfg.TryGetValue("MqttUsername", out var mqttUser) && !string.IsNullOrWhiteSpace(mqttUser)) mqttUsernameInput.Text = mqttUser;
            if (cfg.TryGetValue("BatchCount", out var bc) && !string.IsNullOrWhiteSpace(bc)) batchCountInput.Text = bc;
            if (cfg.TryGetValue("SendIntervalMs", out var si))
            {
                foreach (var item in cmbSendInterval.Items)
                {
                    if (item is ComboBoxItem ci && ci.Tag?.ToString() == si) { cmbSendInterval.SelectedItem = item; break; }
                }
            }
            if (cfg.TryGetValue("Scenario", out var sc))
            {
                for (int i = 0; i < cmbScenario.Items.Count; i++)
                {
                    if (cmbScenario.Items[i] is ComboBoxItem ci && ci.Tag?.ToString() == sc) { cmbScenario.SelectedIndex = i; break; }
                }
            }
            if (cfg.TryGetValue("Temperature", out var t) && double.TryParse(t, out var tv)) { _temperature = tv; sliderTemp.Value = tv; }
            if (cfg.TryGetValue("Speed", out var sp) && double.TryParse(sp, out var sv)) { _speed = sv; sliderSpeed.Value = sv; }
            if (cfg.TryGetValue("Pressure", out var pr) && double.TryParse(pr, out var pv)) { _pressure = pv; sliderPressure.Value = pv; }
            if (cfg.TryGetValue("Power", out var pw) && double.TryParse(pw, out var wv)) { _power = wv; sliderPower.Value = wv; }
        }
        catch { /* 忽略配置加载失败 */ }
    }

    protected override void OnClosed(EventArgs e)
    {
        SaveConfig();
        _simulationTimer.Stop();
        _sendRateTimer.Stop();
        StopProtocolServersAsync().GetAwaiter().GetResult();
        _httpClient.Dispose();
        base.OnClosed(e);
    }
}
