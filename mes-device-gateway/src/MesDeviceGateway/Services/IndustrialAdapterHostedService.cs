using MesDeviceGateway.Config;
using MesDeviceGateway.Protocols;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace MesDeviceGateway.Services;

/// <summary>
/// Runs configured industrial protocol adapters (Modbus TCP, OPC UA, SECS/GEM)
/// and feeds their telemetry into the existing cleansing / heartbeat / Kafka pipeline.
/// Each adapter reconnects independently with exponential backoff so one unreachable
/// PLC never blocks MQTT ingestion or other field devices.
/// </summary>
public sealed class IndustrialAdapterHostedService : BackgroundService
{
    private readonly GatewayConfig _config;
    private readonly DataCleanseService _cleanseService;
    private readonly AdapterStatusRegistry _status;
    private readonly ActiveAdapterRegistry _activeAdapters;
    private readonly ILogger<IndustrialAdapterHostedService> _logger;

    public IndustrialAdapterHostedService(
        GatewayConfig config,
        DataCleanseService cleanseService,
        AdapterStatusRegistry status,
        ActiveAdapterRegistry activeAdapters,
        ILogger<IndustrialAdapterHostedService> logger)
    {
        _config = config;
        _cleanseService = cleanseService;
        _status = status;
        _activeAdapters = activeAdapters;
        _logger = logger;
    }

    protected override async Task ExecuteAsync(CancellationToken stoppingToken)
    {
        var adapters = _config.Adapters ?? new List<AdapterConfig>();
        var enabled = adapters.Where(adapter => adapter.Enabled).ToList();
        if (enabled.Count == 0)
        {
            _logger.LogInformation("No enabled industrial protocol adapters configured");
            return;
        }

        var seenIds = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var tasks = new List<Task>();
        foreach (var adapterConfig in enabled)
        {
            var errors = AdapterConfigValidator.Validate(adapterConfig).ToList();
            if (!string.IsNullOrWhiteSpace(adapterConfig.Id) && !seenIds.Add(adapterConfig.Id))
            {
                errors.Add($"Duplicate adapter Id '{adapterConfig.Id}'.");
            }

            if (errors.Count > 0)
            {
                _status.Register(adapterConfig);
                var message = string.Join("; ", errors);
                _status.MarkFailure(adapterConfig.Id, message);
                _logger.LogError("Skipping invalid adapter '{AdapterId}': {Errors}", adapterConfig.Id, message);
                continue;
            }

            _status.Register(adapterConfig);
            tasks.Add(RunAdapterLoopAsync(adapterConfig, stoppingToken));
        }

        if (tasks.Count > 0)
        {
            _logger.LogInformation("Started {Count} industrial protocol adapter(s)", tasks.Count);
            await Task.WhenAll(tasks).ConfigureAwait(false);
        }
    }

    private async Task RunAdapterLoopAsync(AdapterConfig config, CancellationToken stoppingToken)
    {
        var pollInterval = Math.Clamp(config.PollIntervalMs, 100, 3_600_000);
        var failures = 0;

        while (!stoppingToken.IsCancellationRequested)
        {
            IDeviceProtocolAdapter? adapter = null;
            try
            {
                adapter = ProtocolAdapterFactory.Create(config);
                await adapter.ConnectAsync(stoppingToken).ConfigureAwait(false);
                _status.MarkConnected(config.Id);
                // Expose the live polling connection to write commands (POST /api/commands).
                _activeAdapters.Register(config.DeviceId, adapter);
                failures = 0;
                _logger.LogInformation(
                    "Adapter {AdapterId} ({Protocol}) connected for device {DeviceId}",
                    config.Id, config.Protocol, config.DeviceId);

                while (!stoppingToken.IsCancellationRequested)
                {
                    var message = await adapter.PollAsync(stoppingToken).ConfigureAwait(false);
                    if (message.Data.Count > 0)
                    {
                        await _cleanseService.ProcessDataMessageAsync(message, null, stoppingToken).ConfigureAwait(false);
                        _status.MarkPollSuccess(config.Id);
                    }

                    await Task.Delay(pollInterval, stoppingToken).ConfigureAwait(false);
                }
            }
            catch (OperationCanceledException) when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
            catch (Exception ex)
            {
                failures++;
                _status.MarkFailure(config.Id, ex.Message);
                _logger.LogWarning(
                    ex,
                    "Adapter {AdapterId} ({Protocol}) failed (attempt {Attempt}); reconnecting",
                    config.Id, config.Protocol, failures);
            }
            finally
            {
                if (adapter != null)
                {
                    _activeAdapters.Unregister(config.DeviceId, adapter);
                    try
                    {
                        await adapter.DisposeAsync().ConfigureAwait(false);
                    }
                    catch (Exception ex)
                    {
                        _logger.LogDebug(ex, "Error disposing adapter {AdapterId}", config.Id);
                    }
                }

                _status.MarkDisconnected(config.Id);
            }

            if (stoppingToken.IsCancellationRequested)
            {
                break;
            }

            var backoffMs = Math.Min(30000, 1000 * (int)Math.Pow(2, Math.Min(failures, 5)));
            try
            {
                await Task.Delay(backoffMs, stoppingToken).ConfigureAwait(false);
            }
            catch (OperationCanceledException)
            {
                break;
            }
        }
    }
}
