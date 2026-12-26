using MesDeviceGateway.Config;
using MesDeviceGateway.Models;
using MesDeviceProtocols;

namespace MesDeviceGateway.Protocols;

/// <summary>
/// SECS/GEM HSMS-SS adapter polling equipment status variables through S1F3 / S1F4.
/// Event-driven S6F11 reports and GEM host features are intentionally out of scope
/// for this baseline adapter; extend <see cref="HsmsGemClient"/> when needed.
/// </summary>
public sealed class SecsGemAdapter : IDeviceProtocolAdapter
{
    private readonly HsmsGemClient _client = new();

    public SecsGemAdapter(AdapterConfig config)
    {
        Config = config;
    }

    public AdapterConfig Config { get; }

    public bool IsConnected => _client.IsConnected;

    public async Task ConnectAsync(CancellationToken cancellationToken)
    {
        var options = Config.SecsGem
            ?? throw new InvalidOperationException($"Adapter '{Config.Id}' is missing SecsGem options.");
        await _client.ConnectAsync(options, Config.TimeoutMs, cancellationToken).ConfigureAwait(false);
    }

    public async Task<DeviceDataMessage> PollAsync(CancellationToken cancellationToken)
    {
        var options = Config.SecsGem
            ?? throw new InvalidOperationException($"Adapter '{Config.Id}' is missing SecsGem options.");

        if (!_client.IsConnected)
        {
            throw new InvalidOperationException("HSMS connection is not established.");
        }

        var svids = options.Metrics.Select(metric => metric.Svid).ToList();
        var reply = await _client.RequestStatusAsync(svids, Config.TimeoutMs, cancellationToken).ConfigureAwait(false);
        if (reply is not { Format: SecsFormat.List, Items: not null })
        {
            throw new InvalidOperationException("SECS/GEM S1F4 reply did not contain a status value list.");
        }

        var data = new Dictionary<string, object>();
        var count = Math.Min(options.Metrics.Count, reply.Items.Count);
        for (var i = 0; i < count; i++)
        {
            var metric = options.Metrics[i];
            try
            {
                var raw = reply.Items[i].ToDouble();
                data[metric.Name] = raw * metric.Scale + metric.Offset;
            }
            catch (InvalidOperationException)
            {
                // Non-numeric status values are skipped; other metrics in the same reply still publish.
            }
        }

        if (data.Count == 0)
        {
            throw new InvalidOperationException("SECS/GEM S1F4 reply contained no numeric status values.");
        }

        return new DeviceDataMessage
        {
            DeviceId = Config.DeviceId,
            Timestamp = DateTime.UtcNow,
            DataType = "secs-gem",
            Data = data
        };
    }

    /// <summary>
    /// SECS/GEM has no generic point-write primitive in this baseline adapter (host commands such
    /// as S2F41 / S10F3 are out of scope), so write commands are explicitly rejected as unsupported.
    /// </summary>
    public Task<DeviceWriteResult> WriteAsync(DeviceWriteRequest request, CancellationToken cancellationToken)
        => Task.FromResult(DeviceWriteResult.Unsupported(
            "unsupported: SECS/GEM equipment does not support point write commands in this gateway"));

    public ValueTask DisposeAsync() => _client.DisposeAsync();
}
