using System.Collections.Concurrent;
using MesDeviceGateway.Protocols;

namespace MesDeviceGateway.Services;

/// <summary>
/// Tracks the live adapter instance owned by <see cref="IndustrialAdapterHostedService"/> for each
/// device so write commands can reuse the already-connected polling connection instead of opening
/// a second one. Entries are registered right after a successful connect and removed when the
/// polling loop disposes the adapter.
/// </summary>
public sealed class ActiveAdapterRegistry
{
    private readonly ConcurrentDictionary<string, IDeviceProtocolAdapter> _adapters =
        new(StringComparer.OrdinalIgnoreCase);

    public void Register(string? deviceId, IDeviceProtocolAdapter adapter)
    {
        if (string.IsNullOrWhiteSpace(deviceId) || adapter == null)
        {
            return;
        }

        _adapters[deviceId.Trim()] = adapter;
    }

    public void Unregister(string? deviceId, IDeviceProtocolAdapter adapter)
    {
        if (string.IsNullOrWhiteSpace(deviceId) || adapter == null)
        {
            return;
        }

        var key = deviceId.Trim();
        if (_adapters.TryGetValue(key, out var current) && ReferenceEquals(current, adapter))
        {
            _adapters.TryRemove(key, out _);
        }
    }

    public bool TryGet(string? deviceId, out IDeviceProtocolAdapter adapter)
    {
        if (!string.IsNullOrWhiteSpace(deviceId) &&
            _adapters.TryGetValue(deviceId.Trim(), out var found))
        {
            adapter = found;
            return true;
        }

        adapter = null!;
        return false;
    }

    public int Count => _adapters.Count;

    public void Clear() => _adapters.Clear();
}
