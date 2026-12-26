using MesDeviceGateway.Config;
using MesDeviceGateway.Protocols;
using MesDeviceGateway.Services;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Diagnostics.HealthChecks;
using Microsoft.Extensions.Options;

namespace MesDeviceGateway.Extensions;

/// <summary>
/// 服务集合扩展方法
/// </summary>
public static class ServiceCollectionExtensions
{
    /// <summary>存活探针标签：仅表示进程存活，不反映下游依赖。</summary>
    public static readonly string[] LiveTags = { "live" };

    /// <summary>就绪探针标签：反映 MQTT / Kafka 的实际可用性。</summary>
    public static readonly string[] ReadyTags = { "ready" };

    /// <summary>
    /// 添加网关服务到依赖注入容器
    /// </summary>
    public static IServiceCollection AddGatewayServices(this IServiceCollection services, IConfiguration configuration)
    {
        // 配置
        services.Configure<GatewayConfig>(configuration.GetSection("Gateway"));
        services.AddSingleton(resolver =>
        {
            var config = resolver.GetRequiredService<IOptions<GatewayConfig>>().Value;
            if (!string.IsNullOrWhiteSpace(config.AdapterConfigFile))
            {
                var loaded = AdapterConfigLoader.LoadFile(config.AdapterConfigFile);
                config.Adapters = (config.Adapters ?? new List<AdapterConfig>()).Concat(loaded).ToList();
            }

            return config;
        });

        // 核心服务：DataCleanseService 持有去重缓存与维护定时器，
        // 其依赖 KafkaProducerService 同为单例，因此按单例注册即可，无需每条消息开作用域。
        services.AddSingleton<DeviceHeartbeatService>();
        services.AddSingleton<DataCleanseService>();

        // Kafka 生产者：注册为单例（供 DataCleanseService 等注入）+ 宿主服务（复用同一实例）
        services.AddSingleton<KafkaProducerService>(provider =>
        {
            var config = provider.GetRequiredService<GatewayConfig>();
            var logger = provider.GetRequiredService<ILogger<KafkaProducerService>>();
            return new KafkaProducerService(config, logger);
        });
        services.AddHostedService(provider => provider.GetRequiredService<KafkaProducerService>());

        // MQTT 消费者：同样注册为单例 + 宿主服务，以便健康检查读取连接状态
        services.AddSingleton<MqttConsumerService>();
        services.AddHostedService(provider => provider.GetRequiredService<MqttConsumerService>());

        // 工业协议适配器（Modbus TCP / OPC UA / SECS-GEM）：由配置驱动，未配置时自动跳过
        services.AddSingleton<AdapterStatusRegistry>();
        // 当前已连接适配器实例注册表：写命令（POST /api/commands）优先复用轮询连接
        services.AddSingleton<ActiveAdapterRegistry>();
        services.AddSingleton<IndustrialAdapterHostedService>();
        services.AddHostedService(provider => provider.GetRequiredService<IndustrialAdapterHostedService>());

        // 写命令执行服务（POST /api/commands）：白名单校验在 MES 后端完成，网关负责路由、写入、回读与幂等
        services.AddSingleton(provider =>
        {
            var config = provider.GetRequiredService<GatewayConfig>();
            var activeAdapters = provider.GetRequiredService<ActiveAdapterRegistry>();
            var logger = provider.GetRequiredService<ILogger<DeviceCommandService>>();
            return new DeviceCommandService(config, activeAdapters, logger);
        });

        return services;
    }

    /// <summary>
    /// 添加健康检查。
    /// <para>MQTT 检查直接读取 <see cref="MqttConsumerService"/> 的连接状态，
    /// 因此「进程活着但 MQTT 已死」会被明确报告为 Unhealthy，而不是永远 Healthy。</para>
    /// </summary>
    public static IHealthChecksBuilder AddGatewayHealthChecks(this IServiceCollection services, IConfiguration configuration)
    {
        return services.AddHealthChecks()
            .AddCheck("self", () => HealthCheckResult.Healthy("Gateway process is running"), tags: LiveTags)
            .AddCheck<MqttHealthCheck>("mqtt", tags: ReadyTags)
            .AddCheck<KafkaHealthCheck>("kafka", tags: ReadyTags);
    }
}

/// <summary>
/// MQTT 健康检查：连接断开时立即报告 Unhealthy。
/// <para>MQTTnet 4 没有内建自动重连，Broker 掉线若无法恢复，网关会静默停止摄取全部遥测
/// 而进程仍然存活——这正是必须有可探测信号的原因。</para>
/// </summary>
public sealed class MqttHealthCheck : IHealthCheck
{
    private readonly MqttConsumerService _mqtt;

    public MqttHealthCheck(MqttConsumerService mqtt)
    {
        _mqtt = mqtt;
    }

    public Task<HealthCheckResult> CheckHealthAsync(
        HealthCheckContext context,
        CancellationToken cancellationToken = default)
    {
        if (_mqtt.IsConnected)
        {
            return Task.FromResult(HealthCheckResult.Healthy(
                $"MQTT connected (received={_mqtt.ReceivedMessageCount}, dropped={_mqtt.DroppedMessageCount})"));
        }

        return Task.FromResult(HealthCheckResult.Unhealthy(
            $"MQTT NOT connected (connects={_mqtt.ConnectCount}, disconnects={_mqtt.DisconnectCount}) " +
            "— telemetry ingestion is stalled"));
    }
}

/// <summary>
/// Kafka 生产者健康检查：出现被拒主题或丢弃消息时降级，便于运维发现数据缺口。
/// </summary>
public sealed class KafkaHealthCheck : IHealthCheck
{
    private readonly KafkaProducerService _kafka;

    public KafkaHealthCheck(KafkaProducerService kafka)
    {
        _kafka = kafka;
    }

    public Task<HealthCheckResult> CheckHealthAsync(
        HealthCheckContext context,
        CancellationToken cancellationToken = default)
    {
        if (_kafka.RejectedCount > 0)
        {
            return Task.FromResult(HealthCheckResult.Unhealthy(
                $"Kafka rejected {_kafka.RejectedCount} message(s) for non-allowed topic"));
        }

        if (_kafka.DroppedCount > 0)
        {
            return Task.FromResult(HealthCheckResult.Degraded(
                $"Kafka dropped {_kafka.DroppedCount} message(s) (enqueue timeout: broker down or slow)"));
        }

        return Task.FromResult(HealthCheckResult.Healthy($"Kafka producer OK (produced={_kafka.ProducedCount})"));
    }
}