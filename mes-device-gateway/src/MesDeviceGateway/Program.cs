using System.Text.Json;
using MesDeviceGateway.Config;
using MesDeviceGateway.Extensions;
using MesDeviceGateway.Services;
using Microsoft.AspNetCore.Diagnostics.HealthChecks;
using Microsoft.Extensions.Diagnostics.HealthChecks;
using Serilog;
using Serilog.Events;

// ── 引导日志：配置尚未加载，先落一份最小可用的 sink ──
Log.Logger = new LoggerConfiguration()
    .MinimumLevel.Debug()
    .MinimumLevel.Override("Microsoft", LogEventLevel.Information)
    .Enrich.FromLogContext()
    .Enrich.WithProperty("Application", "MesDeviceGateway")
    .WriteTo.Console(outputTemplate: "[{Timestamp:HH:mm:ss} {Level:u3}] {Message:lj}{NewLine}{Exception}")
    .CreateBootstrapLogger();

try
{
    Log.Information("Starting MES Device Gateway...");

    // 说明：这里用 WebApplication 而不是 Host.CreateDefaultBuilder。
    // 原实现只有控制台宿主（无 Kestrel），AddHealthChecks 注册了却从不暴露任何端点，
    // README 宣称的 5000 端口从来没有任何东西在监听——A1 的「MQTT 已死但进程健康」
    // 正是因此无法被外部探针发现。
    var builder = WebApplication.CreateBuilder(args);

    builder.Configuration
        .AddJsonFile("appsettings.json", optional: true, reloadOnChange: true)
        // 主前缀：不带前缀的标准 .NET 形式 Gateway__MqttPassword（README 记载的形式）
        .AddEnvironmentVariables()
        // 兼容前缀：历史实现只认 MES_Gateway__MqttPassword，两者都支持，避免静默失效
        .AddEnvironmentVariables("MES_");

    // readFrom.Configuration: 让 Serilog 读取配置；日志级别同时由 Logging:LogLevel 驱动
    builder.Host.UseSerilog((context, serilogConfig) => serilogConfig
        .ReadFrom.Configuration(context.Configuration)
        .MinimumLevel.Is(ResolveLogLevel(context.Configuration["Logging:LogLevel:Default"], LogEventLevel.Debug))
        .MinimumLevel.Override("Microsoft", ResolveLogLevel(context.Configuration["Logging:LogLevel:Microsoft"], LogEventLevel.Information))
        .MinimumLevel.Override("MesDeviceGateway", ResolveLogLevel(context.Configuration["Logging:LogLevel:MesDeviceGateway"], LogEventLevel.Debug))
        .Enrich.FromLogContext()
        .Enrich.WithProperty("Application", "MesDeviceGateway")
        .WriteTo.Console(outputTemplate: "[{Timestamp:HH:mm:ss} {Level:u3}] {Message:lj}{NewLine}{Exception}"));

    builder.Services.AddGatewayServices(builder.Configuration);
    builder.Services.AddGatewayHealthChecks(builder.Configuration);

    // 健康检查端口固定 5000（README 约定），ASPNETCORE_URLS 仍可覆盖
    var healthPort = builder.Configuration.GetValue("Gateway:HealthPort", 5000);
    if (healthPort > 0)
    {
        builder.WebHost.UseUrls($"http://0.0.0.0:{healthPort}");
    }

    var app = builder.Build();

    // 存活探针：进程还在即存活（用于重启决策）
    app.MapHealthChecks("/health/live", new HealthCheckOptions
    {
        Predicate = check => check.Tags.Contains("live"),
        ResponseWriter = WriteHealthResponseAsync
    }).AllowAnonymous();

    // 就绪探针：包含 MQTT 连接状态——MQTT 掉线且无法恢复时返回 Unhealthy，
    // 编排器因此能观察到「进程活着但不再摄取遥测」的状态。
    app.MapHealthChecks("/health", new HealthCheckOptions
    {
        Predicate = check => !check.Tags.Contains("live"),
        ResponseWriter = WriteHealthResponseAsync
    }).AllowAnonymous();

    app.MapGet("/", () => Results.Ok(new
    {
        service = "mes-device-gateway",
        health = "/health",
        liveness = "/health/live",
        adapters = "/api/adapters",
        commands = "/api/commands"
    })).AllowAnonymous();

    // 工业协议适配器运行状态（不包含密码等敏感配置）
    app.MapGet("/api/adapters", (AdapterStatusRegistry status) => Results.Ok(new
    {
        adapters = status.Snapshot()
    })).AllowAnonymous();

    // M6 写命令接口：{idempotencyKey, deviceId, address, dataType, value, readBack?}
    // -> {accepted, acked, value, readbackValue, error}
    // 400 参数非法 / 404 未配置设备 / 422 协议不支持写（SECS-GEM 等）/ 502 设备写入或回读失败 / 200 已确认
    var commandService = app.Services.GetRequiredService<DeviceCommandService>();
    app.MapPost("/api/commands", async (MesDeviceGateway.Models.DeviceCommandRequest? request, CancellationToken ct) =>
    {
        var result = await commandService.ExecuteAsync(request, ct);
        return Results.Json(result.Body, statusCode: result.StatusCode);
    }).AllowAnonymous();

    // MQTT 凭据为可选项：未配置时以匿名方式连接（EMQX 默认未开启认证时可用）；
    // 生产环境应通过环境变量 Gateway__MqttUsername / Gateway__MqttPassword 注入凭据。
    var gatewayConfig = app.Services.GetRequiredService<GatewayConfig>();
    if (string.IsNullOrWhiteSpace(gatewayConfig.MqttUsername))
    {
        Log.Warning(
            "Gateway:MqttUsername 未配置，将匿名连接 MQTT Broker。生产环境请通过环境变量 " +
            "Gateway__MqttUsername / Gateway__MqttPassword 或 user-secrets 注入凭据。");
    }

    var enabledAdapters = gatewayConfig.Adapters?.Count(adapter => adapter.Enabled) ?? 0;
    Log.Information(
        "Gateway configuration loaded: Mqtt={MqttServer}:{MqttPort}, Kafka={Kafka}, ChannelBuffer={Buffer}, HealthPort={HealthPort}, Adapters={Adapters}",
        gatewayConfig.MqttServer, gatewayConfig.MqttPort, gatewayConfig.KafkaBootstrapServers,
        gatewayConfig.ChannelBufferSize, healthPort, enabledAdapters);

    await app.RunAsync();

    Log.Information("MES Device Gateway stopped");
}
catch (Exception ex)
{
    Log.Fatal(ex, "Application terminated unexpectedly");
    return 1;
}
finally
{
    await Log.CloseAndFlushAsync();
}

return 0;

/// <summary>把 <c>Logging:LogLevel:*</c> 的取值映射为 Serilog 级别。</summary>
static LogEventLevel ResolveLogLevel(string? value, LogEventLevel fallback)
    => Enum.TryParse<LogEventLevel>(value, ignoreCase: true, out var level) ? level : fallback;

/// <summary>健康检查响应体：输出每项检查的状态与描述，便于人工排查。</summary>
static Task WriteHealthResponseAsync(HttpContext context, HealthReport report)
{
    context.Response.ContentType = "application/json; charset=utf-8";

    var payload = new
    {
        status = report.Status.ToString(),
        totalDurationMs = report.TotalDuration.TotalMilliseconds,
        checks = report.Entries.Select(entry => new
        {
            name = entry.Key,
            status = entry.Value.Status.ToString(),
            description = entry.Value.Description,
            durationMs = entry.Value.Duration.TotalMilliseconds
        })
    };

    return context.Response.WriteAsync(JsonSerializer.Serialize(payload, new JsonSerializerOptions
    {
        WriteIndented = true
    }));
}