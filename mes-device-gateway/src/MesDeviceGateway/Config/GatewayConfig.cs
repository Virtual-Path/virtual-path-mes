namespace MesDeviceGateway.Config;

/// <summary>
/// 网关配置类
/// <para>注意：<b>任何凭据都不提供默认值</b>，必须由环境变量 / user-secrets 注入，
/// 否则网关会以明确的错误信息快速失败，而不是带着弱口令连接 Broker。</para>
/// </summary>
public class GatewayConfig
{
    /// <summary>
    /// MQTT服务器地址
    /// </summary>
    public string MqttServer { get; set; } = "localhost";
    /// <summary>
    /// MQTT服务器端口
    /// </summary>
    public int MqttPort { get; set; } = 1883;
    /// <summary>
    /// MQTT用户名（无默认值，必须显式配置）
    /// </summary>
    public string MqttUsername { get; set; } = string.Empty;
    /// <summary>
    /// MQTT密码（无默认值，必须显式配置）
    /// </summary>
    public string MqttPassword { get; set; } = string.Empty;
    /// <summary>
    /// Kafka引导服务器地址
    /// </summary>
    public string KafkaBootstrapServers { get; set; } = "localhost:9092";
    /// <summary>
    /// Kafka生产者 idempotent（启用后 acks=all 且 max.in.flight<=5，保证顺序与不重复）
    /// </summary>
    public bool EnableIdempotent { get; set; } = true;
    /// <summary>
    /// Kafka 入队最长等待（毫秒）。缓冲耗尽且 Kafka 不可用时，
    /// 超过该时长即丢弃消息并计数，避免 MQTT 单线程被无限期挂起。
    /// </summary>
    public int KafkaEnqueueTimeoutMs { get; set; } = 5000;
    /// <summary>
    /// 去重缓存维护间隔（秒）：周期性清理过期的去重键
    /// </summary>
    public int DedupMaintenanceSeconds { get; set; } = 30;
    /// <summary>
    /// 去重条目保留时长（秒）
    /// </summary>
    public int DedupRetentionSeconds { get; set; } = 300;
    /// <summary>
    /// 最大设备数量
    /// </summary>
    public int MaxDevices { get; set; } = 2000;
    /// <summary>
    /// MQTT重连间隔(毫秒)，实际退避为 min(间隔 * 2^(连续失败次数-1), 60s)
    /// </summary>
    public int MqttReconnectIntervalMs { get; set; } = 5000;
    /// <summary>
    /// MQTT 看门狗检查间隔（秒）：发现客户端已断连但事件未回调时强制重连
    /// </summary>
    public int MqttWatchdogSeconds { get; set; } = 5;
    /// <summary>
    /// 消息处理通道缓冲区大小
    /// </summary>
    public int ChannelBufferSize { get; set; } = 10000;
    /// <summary>
    /// 健康检查端点监听端口（0 表示使用 ASPNETCORE_URLS / Kestrel 默认端口）
    /// </summary>
    public int HealthPort { get; set; } = 5000;
    /// <summary>
    /// Redis服务器地址（用于设备在线心跳，留空则关闭心跳）
    /// </summary>
    public string RedisServer { get; set; } = "localhost";
    /// <summary>
    /// Redis服务器端口
    /// </summary>
    public int RedisPort { get; set; } = 6379;
    /// <summary>
    /// Redis密码
    /// </summary>
    public string RedisPassword { get; set; } = string.Empty;
    /// <summary>
    /// 设备心跳TTL秒数（超过该时间未上报视为离线）
    /// </summary>
    public int DeviceHeartbeatTtlSeconds { get; set; } = 90;

    /// <summary>
    /// 可选：外部协议适配器模板 JSON 文件路径（相对工作目录或绝对路径）。
    /// 文件内容为适配器数组或 { "Adapters": [...] }，加载后会与内联 Adapters 合并。
    /// </summary>
    public string AdapterConfigFile { get; set; } = string.Empty;

    /// <summary>
    /// 工业协议适配器列表（Modbus TCP / OPC UA / SECS-GEM），也可通过 Gateway__Adapters__0__* 环境变量注入。
    /// </summary>
    public List<AdapterConfig> Adapters { get; set; } = new();
}