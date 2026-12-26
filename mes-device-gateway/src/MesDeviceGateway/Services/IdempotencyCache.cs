using MesDeviceGateway.Models;

namespace MesDeviceGateway.Services;

/// <summary>
/// Bounded, time-limited in-memory cache of command acknowledgements keyed by idempotency key.
/// Insertion order is preserved (oldest first) so the cache evicts the oldest entry when full.
/// </summary>
public sealed class IdempotencyCache
{
    public const int DefaultCapacity = 1024;
    public static readonly TimeSpan DefaultTtl = TimeSpan.FromMinutes(10);

    private sealed class Entry
    {
        public required DeviceCommandResponse Response { get; set; }
        public required DateTimeOffset ExpiresAt { get; set; }
        public required LinkedListNode<string> Node { get; set; }
    }

    private readonly object _sync = new();
    private readonly Dictionary<string, Entry> _entries = new(StringComparer.Ordinal);
    private readonly LinkedList<string> _order = new();
    private readonly int _capacity;
    private readonly TimeSpan _ttl;
    private readonly Func<DateTimeOffset> _clock;

    public IdempotencyCache(int capacity = DefaultCapacity, TimeSpan? ttl = null, Func<DateTimeOffset>? clock = null)
    {
        if (capacity < 1)
        {
            throw new ArgumentOutOfRangeException(nameof(capacity), "Capacity must be at least 1.");
        }

        _capacity = capacity;
        _ttl = ttl ?? DefaultTtl;
        _clock = clock ?? (() => DateTimeOffset.UtcNow);
    }

    public int Capacity => _capacity;

    public int Count
    {
        get
        {
            lock (_sync)
            {
                PruneExpired();
                return _entries.Count;
            }
        }
    }

    public bool TryGet(string key, out DeviceCommandResponse response)
    {
        lock (_sync)
        {
            PruneExpired();
            if (_entries.TryGetValue(key, out var entry))
            {
                response = entry.Response;
                return true;
            }

            response = null!;
            return false;
        }
    }

    public void Set(string key, DeviceCommandResponse response)
    {
        lock (_sync)
        {
            PruneExpired();
            var now = _clock();
            if (_entries.TryGetValue(key, out var existing))
            {
                existing.Response = response;
                existing.ExpiresAt = now + _ttl;
                _order.Remove(existing.Node);
                existing.Node = _order.AddLast(key);
                return;
            }

            while (_entries.Count >= _capacity && _order.First != null)
            {
                var oldest = _order.First.Value;
                _order.RemoveFirst();
                _entries.Remove(oldest);
            }

            var node = _order.AddLast(key);
            _entries[key] = new Entry
            {
                Response = response,
                ExpiresAt = now + _ttl,
                Node = node
            };
        }
    }

    private void PruneExpired()
    {
        var now = _clock();
        while (_order.First != null)
        {
            var key = _order.First.Value;
            if (!_entries.TryGetValue(key, out var entry) || entry.ExpiresAt > now)
            {
                break;
            }

            _order.RemoveFirst();
            _entries.Remove(key);
        }
    }
}
