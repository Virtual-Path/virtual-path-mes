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
}
