using System.Collections.Concurrent;
using MesDeviceGateway.Config;
using MesDeviceGateway.Protocols;

namespace MesDeviceGateway.Services;

public sealed record AdapterRuntimeStatus(
    string Id,
    string Protocol,
    string DeviceId,
    string DeviceName,
    bool Connected,
    long SuccessCount,
    long FailureCount,
    DateTimeOffset? LastSuccessAt,
    DateTimeOffset? LastErrorAt,
    string? LastError);

public sealed class AdapterStatusRegistry
{
    private sealed class Entry
    {
        public object Sync { get; } = new();
        public string Id { get; init; } = string.Empty;
        public string Protocol { get; init; } = string.Empty;
        public string DeviceId { get; init; } = string.Empty;
        public string DeviceName { get; init; } = string.Empty;
        public bool Connected { get; set; }
        public long SuccessCount { get; set; }
        public long FailureCount { get; set; }
        public DateTimeOffset? LastSuccessAt { get; set; }
        public DateTimeOffset? LastErrorAt { get; set; }
        public string? LastError { get; set; }
    }

    private readonly ConcurrentDictionary<string, Entry> _entries = new(StringComparer.OrdinalIgnoreCase);

    public void Register(AdapterConfig config)
    {
        if (string.IsNullOrWhiteSpace(config.Id))
        {
            return;
        }

        _entries[config.Id] = new Entry
        {
            Id = config.Id,
            Protocol = AdapterConfigValidator.NormalizeProtocol(config.Protocol),
            DeviceId = config.DeviceId,
            DeviceName = config.DeviceName
        };
    }

    public void MarkConnected(string id)
    {
        if (!_entries.TryGetValue(id, out var entry)) return;
        lock (entry.Sync)
        {
            entry.Connected = true;
            entry.LastError = null;
        }
    }

    public void MarkPollSuccess(string id)
    {
        if (!_entries.TryGetValue(id, out var entry)) return;
        lock (entry.Sync)
        {
            entry.Connected = true;
            entry.SuccessCount++;
            entry.LastSuccessAt = DateTimeOffset.UtcNow;
        }
    }

    public void MarkFailure(string id, string error)
    {
        if (string.IsNullOrWhiteSpace(id)) return;
        if (!_entries.TryGetValue(id, out var entry))
        {
            entry = new Entry { Id = id };
            _entries[id] = entry;
        }

        lock (entry.Sync)
        {
            entry.Connected = false;
            entry.FailureCount++;
            entry.LastErrorAt = DateTimeOffset.UtcNow;
            entry.LastError = error;
        }
    }

    public void MarkDisconnected(string id)
    {
        if (!_entries.TryGetValue(id, out var entry)) return;
        lock (entry.Sync)
        {
            entry.Connected = false;
        }
    }

    public IReadOnlyList<AdapterRuntimeStatus> Snapshot()
    {
        return _entries.Values
            .OrderBy(entry => entry.Id, StringComparer.OrdinalIgnoreCase)
            .Select(entry =>
            {
                lock (entry.Sync)
                {
                    return new AdapterRuntimeStatus(
                        entry.Id,
                        entry.Protocol,
                        entry.DeviceId,
                        entry.DeviceName,
                        entry.Connected,
                        entry.SuccessCount,
                        entry.FailureCount,
                        entry.LastSuccessAt,
                        entry.LastErrorAt,
                        entry.LastError);
                }
            })
            .ToList();
    }
}
