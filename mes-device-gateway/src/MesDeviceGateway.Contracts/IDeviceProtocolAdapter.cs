using MesDeviceGateway.Config;
using MesDeviceGateway.Models;

namespace MesDeviceGateway.Protocols;

/// <summary>
/// Pluggable field protocol adapter contract. Implementations own a single
/// connection to one device and return one telemetry sample per <see cref="PollAsync"/>.
/// </summary>
public interface IDeviceProtocolAdapter : IAsyncDisposable
{
    AdapterConfig Config { get; }

    bool IsConnected { get; }

    Task ConnectAsync(CancellationToken cancellationToken);

    Task<DeviceDataMessage> PollAsync(CancellationToken cancellationToken);

    /// <summary>
    /// Whether this adapter supports write commands through <see cref="WriteAsync"/>.
    /// Read-only protocols (SECS/GEM baseline, sample adapter) keep the default <c>false</c>.
    /// </summary>
    bool SupportsWrite => false;

    /// <summary>
    /// Writes a single point to the device and optionally reads it back.
    /// The default implementation reports a clear <c>unsupported</c> error so that protocols
    /// without a write path never pretend to succeed.
    /// </summary>
    Task<DeviceWriteResult> WriteAsync(DeviceWriteRequest request, CancellationToken cancellationToken)
        => Task.FromResult(DeviceWriteResult.Unsupported(
            $"unsupported: protocol '{Config.Protocol}' does not support write commands"));
}
