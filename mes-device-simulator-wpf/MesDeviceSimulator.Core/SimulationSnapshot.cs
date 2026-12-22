namespace MESDeviceSimulator.Core;

/// <summary>
/// Immutable telemetry snapshot shared with protocol simulation servers so
/// network threads never touch WPF-bound objects directly.
/// </summary>
public sealed record SimulatedTelemetry(
    string DeviceCode,
    string DeviceName,
    string Status,
    double Temperature,
    double Speed,
    double Pressure,
    double Power);

public sealed class SimulationSnapshotStore
{
    private volatile IReadOnlyList<SimulatedTelemetry> _items = Array.Empty<SimulatedTelemetry>();

    public IReadOnlyList<SimulatedTelemetry> Current => _items;

    public void Update(IEnumerable<SimulatedTelemetry> items)
    {
        _items = items.ToArray();
    }

    public SimulatedTelemetry? GetByIndex(int index)
    {
        var items = _items;
        return index >= 0 && index < items.Count ? items[index] : null;
    }
}
