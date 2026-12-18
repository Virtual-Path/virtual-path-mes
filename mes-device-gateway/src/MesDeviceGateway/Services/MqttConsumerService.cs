using System.Diagnostics;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Threading.Channels;
using MesDeviceGateway.Config;
using MesDeviceGateway.Models;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;
using MQTTnet;
using MQTTnet.Client;
using MQTTnet.Protocol;

namespace MesDeviceGateway.Services;

/// <summary>
/// MQTT消费者服务
/// <para>连接生命周期：<b>专用重连循环 + 看门狗</b>。</para>
/// <list type="bullet">
///   <item>MQTTnet 4 没有内建自动重连，Broker 掉线后必须由本类重新建立会话。</item>
///   <item>断连回调只负责「标记 + 唤醒消息循环」，重连由退避循环统一驱动，因此不会热循环自旋。</item>
///   <item>看门狗周期断言 <see cref="IMqttClient.IsConnected"/>，
///         覆盖「断连事件丢失 / 未回调」的极端情况。</item>
/// </list>
/// </summary>
public sealed class MqttConsumerService : BackgroundService
{
    /// <summary>
    /// 设备标识白名单：仅允许字母/数字/下划线/中划线，1-32 字符。
    /// Broker ACL 才是真正的授权边界，这里是防止伪造 / 污染 topic 的第一道闸门。
    /// </summary>
    private static readonly Regex DeviceIdPattern = new(
        @"^[A-Za-z0-9_-]{1,32}$",
        RegexOptions.Compiled | RegexOptions.CultureInvariant);

    private readonly GatewayConfig _config;
    private readonly DataCleanseService _cleanseService;
    private readonly ILogger<MqttConsumerService> _logger;
    private readonly Channel<MqttApplicationMessage> _messageChannel;
    private readonly SemaphoreSlim _connectGate = new(1, 1);
    private readonly object _sessionLock = new();
    private readonly TimeSpan _watchdogInterval;

    private volatile bool _isConnected;
    private volatile bool _stopping;
    private IMqttClient? _mqttClient;
    private CancellationTokenSource? _sessionCts;
    private long _droppedMessageCount;
    private long _receivedMessageCount;
    private long _connectCount;
    private long _disconnectCount;
    private int _consecutiveFailures;
    private DateTimeOffset _lastMessageAt = DateTimeOffset.MinValue;

    public MqttConsumerService(
        GatewayConfig config,
        DataCleanseService cleanseService,
        ILogger<MqttConsumerService> logger)
    {
        _config = config;
        _cleanseService = cleanseService;
        _logger = logger;
        _watchdogInterval = TimeSpan.FromSeconds(Math.Clamp(config.MqttWatchdogSeconds, 1, 300));

        _messageChannel = Channel.CreateBounded<MqttApplicationMessage>(
            new BoundedChannelOptions(Math.Max(1, config.ChannelBufferSize / 10))
            {
                // DropWrite：满了就丢弃「当前」消息并让 TryWrite 返回 false，
                // 这样丢包是可观测的（DropOldest 会让 TryWrite 永远返回 true）。
                FullMode = BoundedChannelFullMode.DropWrite,
                SingleReader = true,
                SingleWriter = false
            });
    }

    /// <summary>当前是否与 Broker 保持连接（供健康检查使用）。</summary>
    public bool IsConnected => _isConnected;

    /// <summary>因缓冲区满而丢弃的消息数。</summary>
    public long DroppedMessageCount => Interlocked.Read(ref _droppedMessageCount);

    /// <summary>成功从 MQTT 通道取出的消息数。</summary>
    public long ReceivedMessageCount => Interlocked.Read(ref _receivedMessageCount);

    /// <summary>累计成功连接次数（首次连接为 1，后续为重连）。</summary>
    public long ConnectCount => Interlocked.Read(ref _connectCount);

    /// <summary>累计异常掉线次数。</summary>
    public long DisconnectCount => Interlocked.Read(ref _disconnectCount);

    /// <summary>最近一条消息的接收时间，用于健康检查判断「连着但没数据」的假死状态。</summary>
    public DateTimeOffset LastMessageAt => _lastMessageAt;

    /// <summary>
    /// 启动服务
    /// </summary>
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        _logger.LogInformation(
            "MQTT Consumer background task started (buffer={Buffer}, reconnectBase={Reconnect}ms, watchdog={Watchdog}s)",
            Math.Max(1, _config.ChannelBufferSize / 10), _config.MqttReconnectIntervalMs, _watchdogInterval.TotalSeconds);

        var watchdog = Task.Run(() => WatchdogLoopAsync(stoppingToken), CancellationToken.None);

        try
        {
            while (!_stopping && !stoppingToken.IsCancellationRequested)
            {
                if (!IsBrokerConnected() && !await ConnectWithRetryAsync(stoppingToken))
                {
                    break;
                }

                await ConsumeSessionAsync(stoppingToken);

                if (_stopping || stoppingToken.IsCancellationRequested)
                {
                    break;
                }

                // 会话已结束（Broker 掉线）：按退避节奏重连
                await WaitBeforeReconnectAsync(stoppingToken);
            }
        }
        catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
        {
            // 正常停机
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Fatal error in MQTT consumer loop");
        }
        finally
        {
            try
            {
                await watchdog.ConfigureAwait(false);
            }
            catch (OperationCanceledException)
            {
                // 正常停机
            }

            _logger.LogInformation(
                "MQTT Consumer background task stopped (received={Received}, dropped={Dropped}, connects={Connects}, disconnects={Disconnects})",
                ReceivedMessageCount, DroppedMessageCount, ConnectCount, DisconnectCount);
        }
    }

    /// <summary>
    /// 断连后按指数退避重试，直到成功或宿主停止。
    /// </summary>
    private async Task<bool> ConnectWithRetryAsync(CancellationToken stoppingToken)
    {
        while (!_stopping && !stoppingToken.IsCancellationRequested)
        {
            try
            {
                await ConnectAsync(stoppingToken);
                return true;
            }
            catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested || _stopping)
            {
                return false;
            }
            catch (Exception ex)
            {
                _logger.LogError(ex, "Failed to connect to MQTT Broker {Server}:{Port}",
                    _config.MqttServer, _config.MqttPort);
            }

            await WaitBeforeReconnectAsync(stoppingToken);
        }

        return false;
    }

    /// <summary>
    /// 消费一个 MQTT 会话，直到断连或宿主停止。
    /// 会话令牌与断连回调联动：Broker 一掉线，等待中的读取立即被唤醒并返回。
    /// </summary>
    private async Task ConsumeSessionAsync(CancellationToken stoppingToken)
    {
        using var sessionCts = CancellationTokenSource.CreateLinkedTokenSource(stoppingToken);
        lock (_sessionLock)
        {
            _sessionCts = sessionCts;
        }

        try
        {
            await foreach (var message in _messageChannel.Reader.ReadAllAsync(sessionCts.Token).ConfigureAwait(false))
            {
                if (!IsBrokerConnected())
                {
                    _logger.LogWarning(
                        "MQTT link lost, abandoning current session ({Pending} message(s) stay buffered for the next one)",
                        _messageChannel.Reader.Count);
                    break;
                }

                await ProcessMessageAsync(message, stoppingToken).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested || _stopping)
        {
            // 停机导致的取消：正常退出
        }
        catch (OperationCanceledException)
        {
            _logger.LogWarning("MQTT session cancelled by disconnect handler, will reconnect");
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Error in MQTT message loop, will reconnect");
        }
        finally
        {
            lock (_sessionLock)
            {
                if (ReferenceEquals(_sessionCts, sessionCts))
                {
                    _sessionCts = null;
                }
            }

            // 换新连接前必须断开并释放旧客户端：MQTTnet 不会自动释放，
            // 旧客户端一旦仍处于已订阅状态就会继续向同一个 Channel 重复投递。
            await DisconnectAndDisposeClientAsync(CancellationToken.None).ConfigureAwait(false);
        }
    }

    /// <summary>
    /// 看门狗：周期断言 <see cref="IMqttClient.IsConnected"/>。
    /// 即使断连事件丢失或回调未触发，也能强制唤醒消息循环并进入重连。
    /// </summary>
    private async Task WatchdogLoopAsync(CancellationToken stoppingToken)
    {
        using var timer = new PeriodicTimer(_watchdogInterval);

        try
        {
            while (await timer.WaitForNextTickAsync(stoppingToken).ConfigureAwait(false))
            {
                if (_stopping || stoppingToken.IsCancellationRequested)
                {
                    break;
                }

                var client = Volatile.Read(ref _mqttClient);
                if (client is null)
                {
                    // 从未建立过连接：重连循环自行处理
                    continue;
                }

                if (client.IsConnected)
                {
                    _isConnected = true;
                    continue;
                }

                _logger.LogWarning("Watchdog: MQTT client reports disconnected, forcing reconnect");
                _isConnected = false;
                SignalSessionAbort();
            }
        }
        catch (OperationCanceledException)
        {
            // 正常停机
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "MQTT watchdog loop failed");
        }
    }

    /// <summary>
    /// 指数退避（min(间隔 * 2^(连续失败次数-1), 60s)）后重试，保证不会热循环。
    /// </summary>
    private async Task WaitBeforeReconnectAsync(CancellationToken stoppingToken)
    {
        var baseMs = Math.Clamp(_config.MqttReconnectIntervalMs, 500, 60_000);
        var failures = Math.Clamp(Interlocked.Increment(ref _consecutiveFailures), 1, 6);
        var delayMs = Math.Min(baseMs * (1 << (failures - 1)), 60_000);

        _logger.LogDebug("MQTT reconnect backoff {Delay}ms (consecutive failures: {Failures})", delayMs, failures);

        try
        {
            await Task.Delay(TimeSpan.FromMilliseconds(delayMs), stoppingToken).ConfigureAwait(false);
        }
        catch (OperationCanceledException)
        {
            // 停机
        }
    }

    /// <summary>
    /// 连接到MQTT服务器
    /// </summary>
    private async Task ConnectAsync(CancellationToken cancellationToken)
    {
        await _connectGate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            // 先断开并释放上一次的客户端：MQTTnet 4 不会自动释放，
            // 否则孤儿客户端仍保持订阅并向同一 Channel 重复投递。
            await DisconnectAndDisposeClientAsync(cancellationToken).ConfigureAwait(false);

            var factory = new MqttFactory();
            var client = factory.CreateMqttClient();

            var optionsBuilder = new MqttClientOptionsBuilder()
                .WithTcpServer(_config.MqttServer, _config.MqttPort)
                .WithClientId($"mes-gateway-{Environment.MachineName}-{Guid.NewGuid().ToString("N").Substring(0, 8)}")
                .WithCleanSession()
                .WithTimeout(TimeSpan.FromSeconds(30));

            // 凭据只在配置了用户名时携带
            if (!string.IsNullOrWhiteSpace(_config.MqttUsername))
            {
                optionsBuilder = optionsBuilder.WithCredentials(_config.MqttUsername, _config.MqttPassword);
            }

            var options = optionsBuilder.Build();

            client.ApplicationMessageReceivedAsync += OnMessageReceived;
            client.DisconnectedAsync += OnDisconnected;

            try
            {
                await client.ConnectAsync(options, cancellationToken).ConfigureAwait(false);

                var subscribeOptions = new MqttClientSubscribeOptionsBuilder()
                    .WithTopicFilter("mes/device/+/data", MqttQualityOfServiceLevel.AtLeastOnce)
                    .WithTopicFilter("mes/device/+/status", MqttQualityOfServiceLevel.AtLeastOnce)
                    .Build();

                await client.SubscribeAsync(subscribeOptions, cancellationToken).ConfigureAwait(false);
            }
            catch
            {
                client.Dispose();
                throw;
            }

            Volatile.Write(ref _mqttClient, client);
            _isConnected = true;
            Interlocked.Exchange(ref _consecutiveFailures, 0);

            var connectCount = Interlocked.Increment(ref _connectCount);
            if (connectCount > 1)
            {
                _logger.LogInformation("Reconnected to MQTT Broker at {Server}:{Port} (connect #{Count})",
                    _config.MqttServer, _config.MqttPort, connectCount);
            }
            else
            {
                _logger.LogInformation("Connected to MQTT Broker at {Server}:{Port}", _config.MqttServer, _config.MqttPort);
            }

            _logger.LogInformation("Subscribed to topics: mes/device/+/data, mes/device/+/status");
        }
        finally
        {
            _connectGate.Release();
        }
    }

    /// <summary>
    /// 断开并释放当前客户端（幂等）。
    /// </summary>
    private async Task DisconnectAndDisposeClientAsync(CancellationToken cancellationToken)
    {
        var client = Interlocked.Exchange(ref _mqttClient, null);
        _isConnected = false;

        if (client is null)
        {
            return;
        }

        try
        {
            if (client.IsConnected)
            {
                await client.DisconnectAsync(new MqttClientDisconnectOptions(), cancellationToken).ConfigureAwait(false);
            }
        }
        catch (Exception ex)
        {
            _logger.LogWarning(ex, "Error while disconnecting MQTT client");
        }
        finally
        {
            client.Dispose();
        }
    }

    /// <summary>
    /// 断开连接处理：只标记状态并唤醒消息循环，重连节奏由退避循环统一控制。
    /// </summary>
    private Task OnDisconnected(MqttClientDisconnectedEventArgs e)
    {
        var wasConnected = _isConnected;
        _isConnected = false;

        if (!wasConnected)
        {
            // 连接尝试失败（ConnectAsync 内部同样会触发该事件）：由重连循环负责退避
            _logger.LogDebug("MQTT connect attempt failed: {Reason}", e.Reason);
            return Task.CompletedTask;
        }

        Interlocked.Increment(ref _disconnectCount);
        _logger.LogWarning("Disconnected from MQTT Broker: {Reason}", e.Reason);
        SignalSessionAbort();
        return Task.CompletedTask;
    }

    /// <summary>唤醒当前会话令牌，使阻塞中的通道读取立刻退出（断连 / 看门狗触发）。</summary>
    private void SignalSessionAbort()
    {
        CancellationTokenSource? session;
        lock (_sessionLock)
        {
            session = _sessionCts;
        }

        if (session is null)
        {
            return;
        }

        try
        {
            session.Cancel();
        }
        catch (ObjectDisposedException)
        {
            // 会话已结束，忽略
        }
    }

    private bool IsBrokerConnected()
    {
        return _isConnected && Volatile.Read(ref _mqttClient)?.IsConnected == true;
    }

    /// <summary>
    /// 消息接收处理 - 写入Channel
    /// </summary>
    private Task OnMessageReceived(MqttApplicationMessageReceivedEventArgs arg)
    {
        if (!_messageChannel.Writer.TryWrite(arg.ApplicationMessage))
        {
            var dropped = Interlocked.Increment(ref _droppedMessageCount);
            _logger.LogWarning("Message channel full, dropping message (topic={Topic}, total dropped={Dropped})",
                arg.ApplicationMessage.Topic, dropped);
        }

        return Task.CompletedTask;
    }

    /// <summary>
    /// 处理MQTT消息
    /// </summary>
    private async Task ProcessMessageAsync(MqttApplicationMessage message, CancellationToken cancellationToken)
    {
        Interlocked.Increment(ref _receivedMessageCount);
        _lastMessageAt = DateTimeOffset.UtcNow;

        var topic = message.Topic;
        var payload = Encoding.UTF8.GetString(message.PayloadSegment);

        try
        {
            var segments = topic.Split('/');
            if (segments.Length != 4 || segments[0] != "mes" || segments[1] != "device")
            {
                _logger.LogWarning("Rejecting malformed topic: {Topic}", topic);
                return;
            }

            var deviceId = segments[2];
            var messageType = segments[3];

            if (!DeviceIdPattern.IsMatch(deviceId))
            {
                _logger.LogWarning("Rejecting topic with invalid device id: {Topic}", topic);
                return;
            }

            switch (messageType)
            {
                case "data":
                {
                    var dataMsg = JsonSerializer.Deserialize<DeviceDataMessage>(payload);
                    if (dataMsg == null)
                    {
                        _logger.LogWarning("Empty data payload from device {DeviceId}, ignored", deviceId);
                        return;
                    }

                    dataMsg.DeviceId = deviceId;
                    await _cleanseService.ProcessDataMessageAsync(dataMsg, payload, cancellationToken).ConfigureAwait(false);
                    return;
                }
                case "status":
                {
                    var statusMsg = JsonSerializer.Deserialize<DeviceStatusMessage>(payload);
                    if (statusMsg == null)
                    {
                        _logger.LogWarning("Empty status payload from device {DeviceId}, ignored", deviceId);
                        return;
                    }

                    statusMsg.DeviceId = deviceId;
                    await _cleanseService.ProcessStatusMessageAsync(statusMsg, cancellationToken).ConfigureAwait(false);
                    return;
                }
                default:
                    _logger.LogWarning("Rejecting unsupported message type '{Type}' from topic {Topic}", messageType, topic);
                    return;
            }
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Error processing MQTT message on topic {Topic}", topic);
        }
    }

    /// <summary>
    /// 停止服务
    /// </summary>
    public override async Task StopAsync(CancellationToken cancellationToken)
    {
        _logger.LogInformation("MQTT Consumer stopping...");
        _stopping = true;

        // 先唤醒消息循环并关闭写端，让 ExecuteAsync 自然结束
        SignalSessionAbort();
        _messageChannel.Writer.TryComplete();

        // 再等待执行体退出，之后才动客户端（顺序与后台服务约定一致）
        await base.StopAsync(cancellationToken).ConfigureAwait(false);

        await DisconnectAndDisposeClientAsync(cancellationToken).ConfigureAwait(false);
        _connectGate.Dispose();

        _logger.LogInformation("MQTT Consumer stopped (received={Received}, dropped={Dropped})",
            ReceivedMessageCount, DroppedMessageCount);
    }
}