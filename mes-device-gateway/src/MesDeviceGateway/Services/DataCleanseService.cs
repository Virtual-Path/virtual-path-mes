using System.Collections.Concurrent;
using System.Security.Cryptography;
using System.Text;
using MesDeviceGateway.Config;
using MesDeviceGateway.Models;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace MesDeviceGateway.Services;

/// <summary>
/// 数据清洗服务，用于处理、去重和过滤设备数据消息
/// </summary>
public sealed class DataCleanseService : IDisposable
{
    private const string DeviceDataTopic = "mes-device-data";
    private const string AlarmEventTopic = "mes-alarm-event";

    private readonly KafkaProducerService _kafkaProducer;
    private readonly DeviceHeartbeatService _heartbeat;
    private readonly GatewayConfig _config;
    private readonly ILogger<DataCleanseService> _logger;

    /// <summary>
    /// 去重缓存：dedupKey -> 报文时间戳（Unix 毫秒）。
    /// <para>时间戳独立存放，绝不再塞进分隔符拼接的 key 里
    /// （DeviceId 含 '_' 时 <c>key.Split('_')[1]</c> 会解析错位）。</para>
    /// </summary>
    private readonly ConcurrentDictionary<string, long> _dedupCache = new();

    private readonly Timer? _maintenanceTimer;
    private long _duplicateCount;
    private long _invalidCount;

    /// <summary>
    /// 初始化数据清洗服务
    /// </summary>
    /// <param name="kafkaProducer">Kafka生产者服务</param>
    /// <param name="config">网关配置</param>
    /// <param name="logger">日志记录器</param>
    public DataCleanseService(
        KafkaProducerService kafkaProducer,
        DeviceHeartbeatService heartbeat,
        GatewayConfig config,
        ILogger<DataCleanseService> logger)
    {
        _kafkaProducer = kafkaProducer;
        _heartbeat = heartbeat;
        _config = config;
        _logger = logger;

        // 维护定时器：清理过期去重条目（原「滑动窗口聚合」会复制并清空缓冲区后
        // 直接丢弃数据，只留一条误导性的日志，已移除）
        var interval = TimeSpan.FromSeconds(Math.Clamp(config.DedupMaintenanceSeconds, 1, 3600));
        _maintenanceTimer = new Timer(_ => RunMaintenance(), null, interval, interval);
    }

    /// <summary>累计丢弃的重复报文数。</summary>
    public long DuplicateCount => Interlocked.Read(ref _duplicateCount);

    /// <summary>累计丢弃的非法报文数。</summary>
    public long InvalidCount => Interlocked.Read(ref _invalidCount);

    /// <summary>当前去重缓存条目数。</summary>
    public int DedupCacheSize => _dedupCache.Count;

    /// <summary>
    /// 处理设备数据消息，包括验证、去重、过滤和发送到Kafka
    /// </summary>
    /// <param name="message">设备数据消息</param>
    /// <param name="rawPayload">MQTT 原始报文；用于稳定去重（缺失时回退到重新序列化 Data）</param>
    /// <param name="cancellationToken">宿主停止令牌，必须透传以避免阻塞 MQTT 消费线程</param>
    /// <returns>异步任务</returns>
    public async Task ProcessDataMessageAsync(
        DeviceDataMessage message,
        string? rawPayload = null,
        CancellationToken cancellationToken = default)
    {
        if (!ValidateMessage(message))
        {
            Interlocked.Increment(ref _invalidCount);
            _logger.LogWarning("Invalid data message from device {DeviceId}", message.DeviceId);
            return;
        }

        // 去重键：设备 + 报文时间戳 + 原始报文的 SHA-256。
        // 摘要必须基于「原始字符串」—— 反序列化后的 Dictionary<string,object> 里装的是
        // JsonElement，其 GetHashCode() 并非值稳定哈希，相同报文的摘要会不同，重复消息永远命不中。
        // rawPayload 缺失时回退到重新序列化 Data；字典顺序不保证稳定，
        // 因此先按键排序保证同一份数据序列化结果一致。
        var payloadForHash = rawPayload
            ?? System.Text.Json.JsonSerializer.Serialize(
                message.Data.OrderBy(kvp => kvp.Key, StringComparer.Ordinal).ToDictionary(kvp => kvp.Key, kvp => kvp.Value));

        var dedupKey = BuildDedupKey(message.DeviceId, message.Timestamp, payloadForHash);
        if (!_dedupCache.TryAdd(dedupKey, ToUnixTimeMillis(message.Timestamp)))
        {
            Interlocked.Increment(ref _duplicateCount);
            _logger.LogDebug("Duplicate message ignored: {DedupKey} (total duplicates={Count})", dedupKey, DuplicateCount);
            return;
        }

        // 记录设备在线心跳（Redis不可用时静默降级）
        await _heartbeat.RecordHeartbeatAsync(message.DeviceId).ConfigureAwait(false);

        message.Data = FilterAbnormalValues(message.Data);

        var kafkaMsg = new KafkaMessage
        {
            Topic = DeviceDataTopic,
            Key = message.DeviceId,
            Value = message,
            Timestamp = DateTime.UtcNow
        };

        await _kafkaProducer.ProduceAsync(kafkaMsg, cancellationToken).ConfigureAwait(false);
    }

    /// <summary>
    /// 处理设备状态消息
    /// </summary>
    /// <param name="message">设备状态消息</param>
    /// <param name="cancellationToken">宿主停止令牌</param>
    /// <returns>异步任务</returns>
    public async Task ProcessStatusMessageAsync(DeviceStatusMessage message, CancellationToken cancellationToken = default)
    {
        if (string.IsNullOrWhiteSpace(message.DeviceId) || string.IsNullOrWhiteSpace(message.Status))
        {
            Interlocked.Increment(ref _invalidCount);
            _logger.LogWarning("Invalid status message from device {DeviceId}", message.DeviceId);
            return;
        }

        // 状态消息同样刷新在线心跳
        await _heartbeat.RecordHeartbeatAsync(message.DeviceId, message.Status).ConfigureAwait(false);

        var kafkaMsg = new KafkaMessage
        {
            // 设备状态变更即告警事件：mes-dashboard 的 KafkaAlarmEventConsumer 订阅该主题
            Topic = AlarmEventTopic,
            Key = message.DeviceId,
            Value = message,
            Timestamp = DateTime.UtcNow
        };

        await _kafkaProducer.ProduceAsync(kafkaMsg, cancellationToken).ConfigureAwait(false);
        _logger.LogDebug("Processed status for device {DeviceId}: {Status} -> [{Topic}]",
            message.DeviceId, message.Status, AlarmEventTopic);
    }

    private bool ValidateMessage(DeviceDataMessage message)
    {
        if (string.IsNullOrWhiteSpace(message.DeviceId)) return false;
        if (message.Data == null || message.Data.Count == 0) return false;
        if (message.Timestamp == default) return false;
        return true;
    }

    private static Dictionary<string, object> FilterAbnormalValues(Dictionary<string, object> data)
    {
        var filtered = new Dictionary<string, object>();
        foreach (var kvp in data)
        {
            if (kvp.Value != null)
            {
                filtered[kvp.Key] = kvp.Value;
            }
        }
        return filtered;
    }

    /// <summary>
    /// 构造去重键：设备 + 时间戳(毫秒) + 报文 SHA-256。
    /// </summary>
    private static string BuildDedupKey(string deviceId, DateTime timestamp, string rawPayload)
    {
        var ts = ToUnixTimeMillis(timestamp);
        var digest = ComputeSha256(rawPayload);
        return string.Concat(deviceId, "|", ts.ToString(System.Globalization.CultureInfo.InvariantCulture), "|", digest);
    }

    /// <summary>
    /// 计算原始报文的 SHA-256 十六进制摘要（值稳定，与进程/运行时无关）。
    /// </summary>
    private static string ComputeSha256(string rawPayload)
    {
        var bytes = SHA256.HashData(Encoding.UTF8.GetBytes(rawPayload));
        return Convert.ToHexString(bytes);
    }

    /// <summary>
    /// 统一转换为 Unix 毫秒。写入与过期比较走同一条转换路径，
    /// 因此无论 <see cref="DateTime.Kind"/> 为 Unspecified/Utc/Local（东八区等非 UTC 主机）
    /// 结果都自洽，不会出现「刚写入就被判定过期」的问题。
    /// </summary>
    private static long ToUnixTimeMillis(DateTime timestamp)
    {
        var dto = timestamp.Kind switch
        {
            DateTimeKind.Utc => new DateTimeOffset(timestamp),
            DateTimeKind.Local => new DateTimeOffset(timestamp),
            // 无时区信息的报文按设备侧本地时间解释（与 DateTimeOffset 构造语义一致）
            _ => new DateTimeOffset(DateTime.SpecifyKind(timestamp, DateTimeKind.Local))
        };

        return dto.ToUnixTimeMilliseconds();
    }

    /// <summary>维护任务：清理过期去重条目并输出计数，便于观测。</summary>
    private void RunMaintenance()
    {
        try
        {
            var removed = CleanExpiredDedupEntries();
            if (removed > 0)
            {
                _logger.LogDebug("Dedup cache pruned: removed={Removed}, remaining={Remaining}",
                    removed, _dedupCache.Count);
            }
        }
        catch (Exception ex)
        {
            _logger.LogError(ex, "Error during dedup cache maintenance");
        }
    }

    /// <summary>
    /// 清理过期的去重条目（直接读取旁路存储的时间戳，无需再解析 key）。
    /// </summary>
    private int CleanExpiredDedupEntries()
    {
        var cutoff = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds() - (_config.DedupRetentionSeconds * 1000L);

        var removed = 0;
        foreach (var entry in _dedupCache)
        {
            if (entry.Value < cutoff && _dedupCache.TryRemove(entry.Key, out _))
            {
                removed++;
            }
        }

        return removed;
    }

    /// <summary>
    /// 释放维护定时器，避免宿主退出后回调残留。
    /// </summary>
    public void Dispose()
    {
        _maintenanceTimer?.Dispose();
    }
}