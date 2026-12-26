using MesDeviceGateway.Config;
using MesDeviceGateway.Models;
using MesDeviceGateway.Protocols;
using Microsoft.Extensions.Logging;

namespace MesDeviceGateway.Services;

/// <summary>HTTP status plus JSON body returned by <c>POST /api/commands</c>.</summary>
public sealed record CommandExecutionResult(int StatusCode, DeviceCommandResponse Body);

/// <summary>
/// Executes write commands received on <c>POST /api/commands</c>:
/// <list type="number">
///   <item>validates the request (idempotencyKey, deviceId, address, value) — invalid requests get HTTP 400 and are not cached;</item>
///   <item>replays the cached acknowledgement for a previously seen idempotency key (bounded cache, 10 min TTL) without touching the device;</item>
///   <item>resolves the adapter config by <c>DeviceId</c> or adapter <c>Id</c> (HTTP 404 when unknown);</item>
///   <item>reuses the live polling adapter from <see cref="ActiveAdapterRegistry"/> when it is connected,
///         otherwise opens a transient adapter connection for this command;</item>
///   <item>delegates to <see cref="IDeviceProtocolAdapter.WriteAsync"/> and maps the outcome to HTTP status:
///         200 acked, 422 unsupported protocol, 400 invalid point/value, 502 device write/read-back failure.</item>
/// </list>
/// Every response for a syntactically valid request (including failures) is remembered under its
/// idempotency key so retries return the same acknowledgement instead of writing twice.
/// </summary>
public sealed class DeviceCommandService
{
    private readonly GatewayConfig _config;
    private readonly ActiveAdapterRegistry _activeAdapters;
    private readonly IdempotencyCache _idempotency;
    private readonly Func<AdapterConfig, IDeviceProtocolAdapter> _adapterFactory;
    private readonly ILogger<DeviceCommandService> _logger;

    public DeviceCommandService(
        GatewayConfig config,
        ActiveAdapterRegistry activeAdapters,
        ILogger<DeviceCommandService> logger,
        Func<AdapterConfig, IDeviceProtocolAdapter>? adapterFactory = null,
        IdempotencyCache? idempotencyCache = null)
    {
        _config = config;
        _activeAdapters = activeAdapters;
        _logger = logger;
        _adapterFactory = adapterFactory ?? ProtocolAdapterFactory.Create;
        _idempotency = idempotencyCache ?? new IdempotencyCache();
    }

    public int CachedCommandCount => _idempotency.Count;

    public AdapterConfig? ResolveAdapterConfig(string? deviceId)
    {
        if (string.IsNullOrWhiteSpace(deviceId))
        {
            return null;
        }

        var key = deviceId.Trim();
        return (_config.Adapters ?? new List<AdapterConfig>()).FirstOrDefault(adapter =>
            string.Equals(adapter.DeviceId?.Trim(), key, StringComparison.OrdinalIgnoreCase) ||
            string.Equals(adapter.Id?.Trim(), key, StringComparison.OrdinalIgnoreCase));
    }

    public async Task<CommandExecutionResult> ExecuteAsync(DeviceCommandRequest? request, CancellationToken cancellationToken)
    {
        if (request == null)
        {
            return new CommandExecutionResult(400, DeviceCommandResponse.Rejected("request body is required"));
        }

        var key = request.IdempotencyKey?.Trim();
        if (string.IsNullOrEmpty(key) || key.Length > 160)
        {
            return new CommandExecutionResult(400,
                DeviceCommandResponse.Rejected("idempotencyKey is required (1-160 characters)"));
        }

        var deviceId = request.DeviceId?.Trim();
        if (string.IsNullOrEmpty(deviceId))
        {
            return new CommandExecutionResult(400, DeviceCommandResponse.Rejected("deviceId is required"));
        }

        var address = request.Address?.Trim();
        if (string.IsNullOrEmpty(address))
        {
            return new CommandExecutionResult(400, DeviceCommandResponse.Rejected("address is required"));
        }

        var value = request.ValueText?.Trim();
        if (string.IsNullOrEmpty(value))
        {
            return new CommandExecutionResult(400, DeviceCommandResponse.Rejected("value is required"));
        }

        var dataType = string.IsNullOrWhiteSpace(request.DataType) ? "UInt16" : request.DataType.Trim();

        if (_idempotency.TryGet(key, out var cached))
        {
            var replayStatus = StatusForCached(cached);
            _logger.LogInformation(
                "Command {Key} for device {DeviceId} replayed from idempotency cache (status={Status}, acked={Acked})",
                key, deviceId, replayStatus, cached.Acked);
            return new CommandExecutionResult(replayStatus, cached);
        }

        var adapterConfig = ResolveAdapterConfig(deviceId);
        if (adapterConfig == null)
        {
            return new CommandExecutionResult(404,
                DeviceCommandResponse.Rejected($"unknown device '{deviceId}': no adapter configured for this device"));
        }

        IDeviceProtocolAdapter? transient = null;
        try
        {
            IDeviceProtocolAdapter adapter;
            if (TryGetActiveAdapter(adapterConfig, deviceId, out var active))
            {
                adapter = active;
            }
            else
            {
                transient = _adapterFactory(adapterConfig);
                adapter = transient;
            }

            // Check write support before connecting so read-only protocols (SECS/GEM, sample) never
            // touch the network and always answer with a clear "unsupported" error.
            if (!adapter.SupportsWrite)
            {
                var unsupported = DeviceCommandResponse.Rejected(
                    $"unsupported: protocol '{adapterConfig.Protocol}' does not support write commands");
                _idempotency.Set(key, unsupported);
                _logger.LogInformation("Command {Key} for device {DeviceId} rejected: protocol {Protocol} is read-only",
                    key, deviceId, adapterConfig.Protocol);
                return new CommandExecutionResult(422, unsupported);
            }

            if (transient != null)
            {
                await adapter.ConnectAsync(cancellationToken).ConfigureAwait(false);
            }

            DeviceWriteResult write;
            try
            {
                write = await adapter.WriteAsync(
                    new DeviceWriteRequest(address, dataType, value, request.ReadBackRequested),
                    cancellationToken).ConfigureAwait(false);
            }
            catch (OperationCanceledException)
            {
                throw;
            }
            catch (Exception ex)
            {
                write = DeviceWriteResult.Failed(value, null, $"device write failed: {ex.Message}");
            }

            var (status, response) = MapWriteResult(write, value);
            _idempotency.Set(key, response);
            _logger.LogInformation(
                "Command {Key} device={DeviceId} address={Address} dataType={DataType} value={Value} -> status={Status} acked={Acked} readback={Readback}",
                key, deviceId, address, dataType, value, status, response.Acked, response.ReadbackValue ?? "-");
            return new CommandExecutionResult(status, response);
        }
        catch (OperationCanceledException)
        {
            throw;
        }
        catch (Exception ex)
        {
            _logger.LogWarning(ex, "Command {Key} for device {DeviceId} failed before reaching the device", key, deviceId);
            var response = DeviceCommandResponse.Unavailable($"adapter error: {ex.Message}");
            _idempotency.Set(key, response);
            return new CommandExecutionResult(502, response);
        }
        finally
        {
            if (transient != null)
            {
                try
                {
                    await transient.DisposeAsync().ConfigureAwait(false);
                }
                catch (Exception ex)
                {
                    _logger.LogDebug(ex, "Error disposing transient adapter for device {DeviceId}", deviceId);
                }
            }
        }
    }

    private bool TryGetActiveAdapter(AdapterConfig config, string requestedDeviceId, out IDeviceProtocolAdapter adapter)
    {
        if (_activeAdapters.TryGet(config.DeviceId, out adapter) && adapter.IsConnected)
        {
            return true;
        }

        if (!string.Equals(config.DeviceId, requestedDeviceId, StringComparison.OrdinalIgnoreCase) &&
            _activeAdapters.TryGet(requestedDeviceId, out adapter) && adapter.IsConnected)
        {
            return true;
        }

        adapter = null!;
        return false;
    }

    /// <summary>Reproduces the HTTP status of a cached acknowledgement so replays are faithful.</summary>
    private static int StatusForCached(DeviceCommandResponse cached)
    {
        if (cached.Acked)
        {
            return 200;
        }

        if (cached.Error != null && cached.Error.StartsWith("unsupported", StringComparison.OrdinalIgnoreCase))
        {
            return 422;
        }

        return cached.Accepted ? 502 : 400;
    }

    private static (int Status, DeviceCommandResponse Response) MapWriteResult(DeviceWriteResult write, string requestedValue)
    {
        if (write.Acked)
        {
            return (200, DeviceCommandResponse.Ok(write.Value ?? requestedValue, write.ReadbackValue));
        }

        if (write.IsUnsupported)
        {
            var error = write.Error ?? "unsupported: protocol does not support write commands";
            if (!error.StartsWith("unsupported", StringComparison.OrdinalIgnoreCase))
            {
                error = "unsupported: " + error;
            }

            return (422, DeviceCommandResponse.Rejected(error));
        }

        if (write.IsInvalid)
        {
            return (400, DeviceCommandResponse.Rejected(write.Error ?? "invalid command"));
        }

        if (write.IsNotFound)
        {
            return (404, DeviceCommandResponse.Rejected(write.Error ?? "point not found"));
        }

        return (502, DeviceCommandResponse.Failed(write.Value ?? requestedValue, write.ReadbackValue,
            write.Error ?? "device write failed"));
    }
}
