using System.Threading.Channels;
using System.Text.Json;
using Confluent.Kafka;
using MesDeviceGateway.Config;
using MesDeviceGateway.Models;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace MesDeviceGateway.Services;

/// <summary>
/// Kafka生产者服务
/// <para>使用有界 Channel 做削峰，<b>按 <see cref="KafkaMessage.Topic"/> 分流到对应主题</b>
/// （白名单校验），不再硬编码单一主题。</para>
/// </summary>
public sealed class KafkaProducerService : BackgroundService
{
    /// <summary>
    /// 允许写入的 Kafka 主题白名单。命中不了的一律拒绝，防止拼写错误导致消息进死主题。
    /// </summary>
    private static readonly HashSet<string> AllowedTopics = new(StringComparer.Ordinal)
    {
        "mes-device-data",
        "mes-alarm-event"
    };

    /// <summary>停机排空缓冲区消息的最长时间。</summary>
    private static readonly TimeSpan DrainTimeout = TimeSpan.FromSeconds(5);

    private readonly GatewayConfig _config;
    private readonly ILogger<KafkaProducerService> _logger;
    private readonly IProducer<string, string> _producer;
    private readonly Channel<KafkaMessage> _channel;
    private readonly TimeSpan _enqueueTimeout;

    private long _producedCount;
    private long _droppedCount;
    private long _rejectedCount;
    private long _failedCount;

    /// <summary>
    /// 初始化Kafka生产者服务
    /// </summary>
    public KafkaProducerService(GatewayConfig config, ILogger<KafkaProducerService> logger)
    {
        _config = config;
        _logger = logger;
        _enqueueTimeout = TimeSpan.FromMilliseconds(Math.Clamp(config.KafkaEnqueueTimeoutMs, 100, 60_000));

        // 幂等模式下 librdkafka 要求 acks=all 且 max.in.flight<=5，否则可能出现重复与乱序
        var idempotent = config.EnableIdempotent;
        var producerConfig = new ProducerConfig
        {
            BootstrapServers = config.KafkaBootstrapServers,
            Acks = idempotent ? Acks.All : Acks.Leader,
            LingerMs = 5,
            CompressionType = CompressionType.Snappy,
            EnableIdempotence = idempotent,
            MaxInFlight = 5,
            RetryBackoffMs = 100,
            MessageTimeoutMs = 30000
        };

        _producer = new ProducerBuilder<string, string>(producerConfig)
            .SetErrorHandler((_, e) => _logger.LogError("Kafka error: {Error}", e.Reason))
            .Build();

        _channel = Channel.CreateBounded<KafkaMessage>(
            new BoundedChannelOptions(Math.Max(1, config.ChannelBufferSize))
            {
                FullMode = BoundedChannelFullMode.Wait,
                SingleReader = true,
                SingleWriter = false
            });

        _logger.LogInformation(
            "Kafka Producer initialized: BootstrapServers={Servers}, ChannelBuffer={Buffer}, Idempotent={Idempotent}, EnqueueTimeout={Timeout}ms",
            config.KafkaBootstrapServers, Math.Max(1, config.ChannelBufferSize), idempotent, _enqueueTimeout.TotalMilliseconds);
    }

    /// <summary>累计成功投递的消息数。</summary>
    public long ProducedCount => Interlocked.Read(ref _producedCount);

    /// <summary>因缓冲耗尽 + 入队超时而丢弃的消息数。</summary>
    public long DroppedCount => Interlocked.Read(ref _droppedCount);

    /// <summary>主题不在白名单而被拒绝的消息数。</summary>
    public long RejectedCount => Interlocked.Read(ref _rejectedCount);

    /// <summary>投递 Kafka 失败的消息数。</summary>
    public long FailedCount => Interlocked.Read(ref _failedCount);

    /// <summary>
    /// 投递消息到 Kafka（经内部缓冲）。
    /// </summary>
    /// <remarks>
    /// 调用方必须传入宿主停止令牌（<c>stoppingToken</c>）。否则当 Kafka 宕机导致缓冲写满时，
    /// <see cref="ChannelWriter{T}.WriteAsync"/> 会无限期挂起调用线程，
    /// 进而阻塞单线程的 MQTT 消费循环，遥测数据被静默丢弃。
    /// </remarks>
    public async Task ProduceAsync(KafkaMessage message, CancellationToken cancellationToken = default)
    {
        if (!AllowedTopics.Contains(message.Topic))
        {
            Interlocked.Increment(ref _rejectedCount);
            _logger.LogError("Rejecting message for non-allowed Kafka topic '{Topic}' (key={Key}, allowed={Allowed})",
                message.Topic, message.Key, string.Join(",", AllowedTopics));
            return;
        }

        // 快速路径：缓冲未满时直接入队，不产生任何分配
        if (_channel.Writer.TryWrite(message))
        {
            return;
        }

        // 慢路径：Kafka 不可用导致缓冲耗尽 —— 最多等待 KafkaEnqueueTimeoutMs，绝不无限期阻塞调用线程
        using var timeoutCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        timeoutCts.CancelAfter(_enqueueTimeout);

        try
        {
            await _channel.Writer.WriteAsync(message, timeoutCts.Token).ConfigureAwait(false);
        }
        catch (OperationCanceledException) when (cancellationToken.IsCancellationRequested)
        {
            // 宿主正在停止：不再额外记录，交由停机日志体现
        }
        catch (OperationCanceledException)
        {
            var dropped = Interlocked.Increment(ref _droppedCount);
            _logger.LogWarning(
                "Kafka enqueue timed out after {Timeout}ms, dropping message (key={Key}, total dropped={Dropped})",
                _enqueueTimeout.TotalMilliseconds, message.Key, dropped);
        }
    }

    /// <summary>
    /// 执行后台任务 - 消费Channel并发送到Kafka
    /// </summary>
    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        _logger.LogInformation("Kafka Producer background task started");

        try
        {
            await foreach (var message in _channel.Reader.ReadAllAsync(stoppingToken).ConfigureAwait(false))
            {
                await SendAsync(message, stoppingToken).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
        {
            // 停机：剩余消息由 StopAsync 排空
        }
        catch (ChannelClosedException)
        {
            // 停机时写端被关闭
        }
    }

    /// <summary>把单条消息同步到 Kafka 主题。</summary>
    private async Task SendAsync(KafkaMessage message, CancellationToken cancellationToken)
    {
        try
        {
            var valueJson = JsonSerializer.Serialize(message.Value);

            var result = await _producer.ProduceAsync(message.Topic, new Message<string, string>
            {
                Key = message.Key,
                Value = valueJson
            }, cancellationToken).ConfigureAwait(false);

            Interlocked.Increment(ref _producedCount);
            _logger.LogDebug("Message sent to [{Topic}] Partition:{Partition} Offset:{Offset}",
                result.Topic, result.Partition, result.Offset);
        }
        catch (OperationCanceledException) when (cancellationToken.IsCancellationRequested)
        {
            throw;
        }
        catch (Exception ex)
        {
            Interlocked.Increment(ref _failedCount);
            _logger.LogError(ex, "Failed to produce message to [{Topic}]: {Key}", message.Topic, message.Key);
        }
    }

    /// <summary>
    /// 优雅停止
    /// </summary>
    public override async Task StopAsync(CancellationToken cancellationToken)
    {
        _logger.LogInformation("Kafka Producer stopping...");

        // 必须先停消费循环：base.StopAsync 取消 stoppingToken 并等待 ExecuteAsync 退出。
        // 反过来先 Flush/Dispose 会让仍在运行的消费循环命中 ObjectDisposedException，
        // 异常被逐条 catch 吞掉，缓冲区里的消息在每次重启时静默丢失。
        await base.StopAsync(cancellationToken).ConfigureAwait(false);

        // 关闭写端后排空缓冲区中已入队但尚未发送的消息
        _channel.Writer.TryComplete();
        var drained = await DrainAsync(cancellationToken).ConfigureAwait(false);
        if (drained > 0)
        {
            _logger.LogInformation("Drained {Count} buffered message(s) during shutdown", drained);
        }

        _producer.Flush(TimeSpan.FromSeconds(5));
        _producer.Dispose();

        _logger.LogInformation(
            "Kafka Producer stopped (produced={Produced}, dropped={Dropped}, rejected={Rejected}, failed={Failed})",
            ProducedCount, DroppedCount, RejectedCount, FailedCount);
    }

    /// <summary>停机排空：尽力把缓冲区里剩余的消息发送出去，最多等待 <see cref="DrainTimeout"/>。</summary>
    private async Task<int> DrainAsync(CancellationToken cancellationToken)
    {
        var count = 0;

        using var cts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        cts.CancelAfter(DrainTimeout);

        try
        {
            while (await _channel.Reader.WaitToReadAsync(cts.Token).ConfigureAwait(false))
            {
                while (_channel.Reader.TryRead(out var message))
                {
                    await SendAsync(message, cts.Token).ConfigureAwait(false);
                    count++;
                }
            }
        }
        catch (OperationCanceledException)
        {
            _logger.LogWarning("Shutdown drain timed out after {Timeout}s, {Pending} message(s) discarded",
                DrainTimeout.TotalSeconds, _channel.Reader.Count);
        }
        catch (ChannelClosedException)
        {
            // 正常结束
        }

        return count;
    }
}