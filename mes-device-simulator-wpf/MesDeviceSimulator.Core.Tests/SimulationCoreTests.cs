using MesDeviceGateway.Config;
using MesDeviceGateway.Protocols;
using MESDeviceSimulator.Core;
using Xunit;

namespace MesDeviceSimulator.Core.Tests;

public class SimulationCoreTests
{
    [Fact]
    public void SimulationEngine_StepsDeviceWithinBoundsAndComputesDerivedMetrics()
    {
        var engine = new DeviceSimulationEngine(seed: 42);
        var scenario = SimulationScenario.Presets[0];
        var device = new SimulatedDevice("DEV-001", "CNC 1", "CNC")
        {
            Temperature = scenario.BaseTemp,
            Speed = scenario.BaseSpeed,
            Status = "ONLINE"
        };

        for (var i = 0; i < 20; i++)
        {
            engine.StepDevice(device, scenario, autoTemperature: true, autoSpeed: true, autoStatus: true);
            Assert.InRange(device.Temperature, 20, 100);
            Assert.InRange(device.Speed, 0, 2000);
            Assert.Contains(device.Status, new[] { "ONLINE", "OFFLINE", "ALARM", "MAINTENANCE" });
            Assert.True(device.Power >= 0);
            Assert.True(device.Pressure > 0);
        }
    }

    [Fact]
    public void ScenarioPresets_KeepExpectedFiveNames()
    {
        var names = SimulationScenario.Presets.Select(scenario => scenario.Name).ToArray();
        Assert.Equal(new[] { "正常运行", "满载生产", "高温告警", "突发故障", "维护停机" }, names);
    }

    [Fact]
    public async Task ModbusTcpSlaveServer_WorksWithGatewayModbusAdapter()
    {
        var store = new SimulationSnapshotStore();
        store.Update(new[]
        {
            new SimulatedTelemetry("DEV-SIM-MB-001", "Sim Device", "ONLINE", 45.6, 1200, 1.5, 50)
        });

        await using var server = new ModbusTcpSlaveServer(store, port: 0);
        server.Start();
        Assert.True(server.IsRunning);
        Assert.True(server.Port > 0);

        var config = new AdapterConfig
        {
            Id = "sim-modbus",
            Protocol = "modbus-tcp",
            DeviceId = "DEV-SIM-MB-001",
            TimeoutMs = 2000,
            ModbusTcp = new ModbusTcpAdapterOptions
            {
                Host = "127.0.0.1",
                Port = server.Port,
                UnitId = 1,
                Metrics = new List<ModbusMetricOptions>
                {
                    new() { Name = "temperature", Address = "40001", DataType = "Int16", Scale = 0.1 },
                    new() { Name = "speed", Address = "40002", DataType = "UInt16" },
                    new() { Name = "pressure", Address = "40003", DataType = "UInt16", Scale = 0.01 },
                    new() { Name = "power", Address = "40004", DataType = "UInt16", Scale = 0.1 },
                    new() { Name = "running", Address = "00001", DataType = "UInt16" }
                }
            }
        };

        await using var adapter = new ModbusTcpAdapter(config);
        await adapter.ConnectAsync(CancellationToken.None);
        var message = await adapter.PollAsync(CancellationToken.None);

        Assert.Equal(45.6, Convert.ToDouble(message.Data["temperature"]), 3);
        Assert.Equal(1200d, Convert.ToDouble(message.Data["speed"]), 3);
        Assert.Equal(1.5, Convert.ToDouble(message.Data["pressure"]), 3);
        Assert.Equal(50d, Convert.ToDouble(message.Data["power"]), 3);
        Assert.Equal(1d, Convert.ToDouble(message.Data["running"]), 3);

        await server.StopAsync();
        Assert.False(server.IsRunning);
    }

    [Fact]
    public async Task HsmsGemServer_WorksWithGatewaySecsGemAdapter()
    {
        var store = new SimulationSnapshotStore();
        store.Update(new[]
        {
            new SimulatedTelemetry("DEV-SIM-SECS-001", "Sim Equipment", "ONLINE", 45.6, 1200, 1.5, 50)
        });

        await using var server = new HsmsGemServer(store, port: 0);
        server.Start();
        Assert.True(server.IsRunning);
        Assert.True(server.Port > 0);

        var config = new AdapterConfig
        {
            Id = "sim-secs",
            Protocol = "secs-gem",
            DeviceId = "DEV-SIM-SECS-001",
            TimeoutMs = 3000,
            SecsGem = new SecsGemAdapterOptions
            {
                Host = "127.0.0.1",
                Port = server.Port,
                SessionId = 0,
                Mode = "Active",
                T5Ms = 3000,
                Metrics = new List<SecsGemMetricOptions>
                {
                    new() { Name = "temperature", Svid = 1001, Scale = 0.1 },
                    new() { Name = "speed", Svid = 1002 },
                    new() { Name = "pressure", Svid = 1003, Scale = 0.01 },
                    new() { Name = "power", Svid = 1004, Scale = 0.1 }
                }
            }
        };

        await using var adapter = new SecsGemAdapter(config);
        await adapter.ConnectAsync(CancellationToken.None);
        var message = await adapter.PollAsync(CancellationToken.None);

        Assert.Equal(45.6, Convert.ToDouble(message.Data["temperature"]), 3);
        Assert.Equal(1200d, Convert.ToDouble(message.Data["speed"]), 3);
        Assert.Equal(1.5, Convert.ToDouble(message.Data["pressure"]), 3);
        Assert.Equal(50d, Convert.ToDouble(message.Data["power"]), 3);

        await server.StopAsync();
        Assert.False(server.IsRunning);
    }
}
