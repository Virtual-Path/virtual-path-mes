using MesDeviceGateway.Config;
using MesDeviceGateway.Models;

namespace MesDeviceGateway.Protocols;

/// <summary>
/// Reference sample protocol adapter. Produces deterministic synthetic telemetry
/// using a sine wave around BaseValue. Copy this project as a starting point for a
/// new adapter, then register it in AdapterConfigValidator and ProtocolAdapterFactory.
/// </summary>
public sealed class SampleAdapter : IDeviceProtocolAdapter
{
    private readonly SampleAdapterOptions _options;
    private long _tick;

    public SampleAdapter(AdapterConfig config)
    {
        Config = config ?? throw new ArgumentNullException(nameof(config));
        _options = config.Sample ?? new SampleAdapterOptions();
    }

    public AdapterConfig Config { get; }

    public bool IsConnected { get; private set; }

    public Task ConnectAsync(CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        IsConnected = true;
        return Task.CompletedTask;
    }

    public Task<DeviceDataMessage> PollAsync(CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        if (!IsConnected)
        {
            throw new InvalidOperationException("Adapter is not connected.");
        }

        _tick++;
        var metricName = string.IsNullOrWhiteSpace(_options.MetricName) ? "value" : _options.MetricName;
        var phase = _tick * Math.PI / 6.0;
        var value = Math.Round(_options.BaseValue + _options.Amplitude * Math.Sin(phase), 3);
        var message = new DeviceDataMessage
        {
            DeviceId = Config.DeviceId,
            Timestamp = DateTime.UtcNow,
            DataType = "sample",
            Data = new Dictionary<string, object>
            {
                [metricName] = value
            }
        };
        return Task.FromResult(message);
    }

    /// <summary>The reference sample adapter produces synthetic read-only telemetry.</summary>
    public Task<DeviceWriteResult> WriteAsync(DeviceWriteRequest request, CancellationToken cancellationToken)
        => Task.FromResult(DeviceWriteResult.Unsupported(
            "unsupported: sample adapter is read-only synthetic telemetry"));

    public ValueTask DisposeAsync()
    {
        IsConnected = false;
        return ValueTask.CompletedTask;
    }
}
