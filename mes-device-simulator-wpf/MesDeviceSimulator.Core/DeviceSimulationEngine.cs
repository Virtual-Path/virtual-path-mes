namespace MESDeviceSimulator.Core;

/// <summary>
/// Shared simulation step logic extracted from the WPF simulator so scenarios
/// and metric generation can be reused by tests and future headless simulators.
/// </summary>
public sealed class DeviceSimulationEngine
{
    private static readonly string[] Statuses = { "ONLINE", "ONLINE", "OFFLINE", "ALARM", "MAINTENANCE" };

    private readonly Random _random;

    public DeviceSimulationEngine(int? seed = null)
    {
        _random = seed.HasValue ? new Random(seed.Value) : new Random();
    }

    public double NextTemperature(double current, SimulationScenario scenario)
    {
        var next = current + (_random.NextDouble() - 0.5) * (scenario.TempJitter * 2);
        return Math.Max(20, Math.Min(100, next));
    }

    public double NextSpeed(double current, SimulationScenario scenario)
    {
        var next = current + (_random.NextDouble() - 0.5) * (scenario.SpeedJitter * 2);
        return Math.Max(0, Math.Min(2000, next));
    }

    public bool ShouldChangeStatus(SimulationScenario scenario)
        => _random.NextDouble() < scenario.AlarmRate;

    public string NextStatus() => Statuses[_random.Next(Statuses.Length)];

    public void StepDevice(
        SimulatedDevice device,
        SimulationScenario scenario,
        bool autoTemperature,
        bool autoSpeed,
        bool autoStatus)
    {
        if (autoTemperature)
        {
            device.Temperature = NextTemperature(device.Temperature, scenario);
        }

        if (autoSpeed)
        {
            device.Speed = NextSpeed(device.Speed, scenario);
        }

        if (autoStatus && ShouldChangeStatus(scenario))
        {
            device.Status = NextStatus();
        }

        device.Power = Math.Round(device.Speed / 20 + _random.NextDouble() * 5, 1);
        device.Pressure = Math.Round(1.2 + device.Temperature / 90 * 0.8 + (_random.NextDouble() - 0.5) * 0.1, 2);
    }

    public static SimulatedTelemetry ToTelemetry(SimulatedDevice device)
        => new(
            device.DeviceCode,
            device.DeviceName,
            device.Status,
            device.Temperature,
            device.Speed,
            device.Pressure,
            device.Power);
}
