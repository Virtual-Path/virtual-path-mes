using MesDeviceGateway.Config;
using MesDeviceGateway.Protocols;
using Xunit;

namespace MesDeviceGateway.Tests;

public class ModbusTests
{
    [Theory]
    [InlineData("40001", "HoldingRegister", ModbusRegisterType.HoldingRegister, 0)]
    [InlineData("40010", "HoldingRegister", ModbusRegisterType.HoldingRegister, 9)]
    [InlineData("30001", "HoldingRegister", ModbusRegisterType.InputRegister, 0)]
    [InlineData("10002", "HoldingRegister", ModbusRegisterType.DiscreteInput, 1)]
    [InlineData("00001", "HoldingRegister", ModbusRegisterType.Coil, 0)]
    [InlineData("HR:5", "InputRegister", ModbusRegisterType.HoldingRegister, 5)]
    [InlineData("ir:7", "HoldingRegister", ModbusRegisterType.InputRegister, 7)]
    [InlineData("COIL:3", "HoldingRegister", ModbusRegisterType.Coil, 3)]
    [InlineData("DI:2", "HoldingRegister", ModbusRegisterType.DiscreteInput, 2)]
    [InlineData("12", "InputRegister", ModbusRegisterType.InputRegister, 12)]
    public void TryParse_RecognizesOffsetsPrefixesAndReferences(
        string text,
        string defaultType,
        ModbusRegisterType expectedType,
        int expectedOffset)
    {
        Assert.True(ModbusAddressParser.TryParse(text, defaultType, out var address));
        Assert.Equal(expectedType, address.Type);
        Assert.Equal(expectedOffset, address.Offset);
    }

    [Theory]
    [InlineData("")]
    [InlineData("bad")]
    [InlineData("XX:1")]
    [InlineData("HR:70000")]
    public void TryParse_RejectsInvalidAddresses(string text)
    {
        Assert.False(ModbusAddressParser.TryParse(text, "HoldingRegister", out _));
    }

    [Fact]
    public async Task Adapter_PollsScaledRegistersAndCoil()
    {
        await using var server = new FakeModbusTcpServer(
            (function, address, quantity) =>
            {
                Assert.Equal(3, function);
                return address switch
                {
                    0 => new ushort[] { 456 },   // 45.6 C with scale 0.1
                    1 => new ushort[] { 1200 },  // rpm
                    2 => new ushort[] { 150 },   // 1.50 MPa with scale 0.01
                    3 => new ushort[] { 500 },   // 50.0 kW with scale 0.1
                    _ => Enumerable.Repeat((ushort)0, quantity).ToArray()
                };
            },
            (function, address, quantity) =>
            {
                Assert.Equal(1, function);
                return new[] { true };
            });

        var config = new AdapterConfig
        {
            Id = "modbus-test",
            Protocol = "modbus-tcp",
            DeviceId = "DEV-MB-TEST",
            TimeoutMs = 2000,
            ModbusTcp = new ModbusTcpAdapterOptions
            {
                Host = "127.0.0.1",
                Port = server.Port,
                UnitId = 1,
                RegisterType = "HoldingRegister",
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

        Assert.Empty(AdapterConfigValidator.Validate(config));
        await using var adapter = new ModbusTcpAdapter(config);
        await adapter.ConnectAsync(CancellationToken.None);
        var message = await adapter.PollAsync(CancellationToken.None);

        Assert.Equal("DEV-MB-TEST", message.DeviceId);
        Assert.Equal("modbus-tcp", message.DataType);
        Assert.Equal(45.6, Convert.ToDouble(message.Data["temperature"]), 3);
        Assert.Equal(1200d, Convert.ToDouble(message.Data["speed"]), 3);
        Assert.Equal(1.5, Convert.ToDouble(message.Data["pressure"]), 3);
        Assert.Equal(50d, Convert.ToDouble(message.Data["power"]), 3);
        Assert.Equal(1d, Convert.ToDouble(message.Data["running"]), 3);
    }

    [Fact]
    public async Task Adapter_DecodesFloat32WithWordSwap()
    {
        var value = 12.5f;
        var bits = BitConverter.SingleToInt32Bits(value);
        var high = (ushort)((uint)bits >> 16);
        var low = (ushort)((uint)bits & 0xFFFF);

        await using var server = new FakeModbusTcpServer(
            (_, _, _) => new[] { low, high });

        var config = new AdapterConfig
        {
            Id = "modbus-float",
            Protocol = "modbus-tcp",
            DeviceId = "DEV-MB-FLOAT",
            TimeoutMs = 2000,
            ModbusTcp = new ModbusTcpAdapterOptions
            {
                Host = "127.0.0.1",
                Port = server.Port,
                UnitId = 1,
                Metrics = new List<ModbusMetricOptions>
                {
                    new() { Name = "pressure", Address = "0", DataType = "Float32", SwapWords = true, Scale = 2 }
                }
            }
        };

        await using var adapter = new ModbusTcpAdapter(config);
        await adapter.ConnectAsync(CancellationToken.None);
        var message = await adapter.PollAsync(CancellationToken.None);
        Assert.Equal(25d, Convert.ToDouble(message.Data["pressure"]), 3);
    }
}
