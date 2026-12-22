using MesDeviceGateway.Config;
using MesDeviceGateway.Models;

namespace MesDeviceGateway.Protocols;

public sealed class ModbusTcpAdapter : IDeviceProtocolAdapter
{
    private readonly ModbusTcpClient _client = new();

    public ModbusTcpAdapter(AdapterConfig config)
    {
        Config = config;
    }

    public AdapterConfig Config { get; }

    public bool IsConnected => _client.IsConnected;

    public static bool IsSupportedDataType(string? dataType)
        => NormalizeDataType(dataType) is not null;

    public async Task ConnectAsync(CancellationToken cancellationToken)
    {
        var options = Config.ModbusTcp
            ?? throw new InvalidOperationException($"Adapter '{Config.Id}' is missing ModbusTcp options.");
        await _client.ConnectAsync(options.Host, options.Port, Config.TimeoutMs, cancellationToken)
            .ConfigureAwait(false);
    }

    public async Task<DeviceDataMessage> PollAsync(CancellationToken cancellationToken)
    {
        var options = Config.ModbusTcp
            ?? throw new InvalidOperationException($"Adapter '{Config.Id}' is missing ModbusTcp options.");

        if (!_client.IsConnected)
        {
            throw new InvalidOperationException("Modbus TCP client is not connected.");
        }

        var data = new Dictionary<string, object>();
        foreach (var metric in options.Metrics)
        {
            if (!ModbusAddressParser.TryParse(metric.Address, options.RegisterType, out var address))
            {
                throw new InvalidOperationException(
                    $"Invalid Modbus address '{metric.Address}' for metric '{metric.Name}'.");
            }

            double value;
            if (address.Type is ModbusRegisterType.Coil or ModbusRegisterType.DiscreteInput)
            {
                var bits = await _client.ReadBitsAsync(
                    address.Type, options.UnitId, address.Offset, 1, Config.TimeoutMs, cancellationToken)
                    .ConfigureAwait(false);
                value = bits[0] ? 1d : 0d;
            }
            else
            {
                var dataType = NormalizeDataType(metric.DataType)
                    ?? throw new InvalidOperationException(
                        $"Unsupported Modbus data type '{metric.DataType}' for metric '{metric.Name}'.");
                var registerCount = dataType is ModbusDataType.UInt32 or ModbusDataType.Int32 or ModbusDataType.Float32
                    ? (ushort)2
                    : (ushort)1;
                var registers = await _client.ReadRegistersAsync(
                    address.Type, options.UnitId, address.Offset, registerCount, Config.TimeoutMs, cancellationToken)
                    .ConfigureAwait(false);
                var raw = DecodeRegisters(registers, dataType, metric.SwapWords);
                value = raw * metric.Scale + metric.Offset;
            }

            data[metric.Name] = value;
        }

        return new DeviceDataMessage
        {
            DeviceId = Config.DeviceId,
            Timestamp = DateTime.UtcNow,
            DataType = "modbus-tcp",
            Data = data
        };
    }

    public ValueTask DisposeAsync() => _client.DisposeAsync();

    private static double DecodeRegisters(ushort[] registers, ModbusDataType dataType, bool swapWords)
    {
        return dataType switch
        {
            ModbusDataType.UInt16 => registers[0],
            ModbusDataType.Int16 => unchecked((short)registers[0]),
            ModbusDataType.UInt32 => CombineUInt32(registers, swapWords),
            ModbusDataType.Int32 => unchecked((int)CombineUInt32(registers, swapWords)),
            ModbusDataType.Float32 => BitConverter.Int32BitsToSingle(unchecked((int)CombineUInt32(registers, swapWords))),
            _ => throw new InvalidOperationException($"Unsupported Modbus data type '{dataType}'.")
        };
    }

    private static uint CombineUInt32(ushort[] registers, bool swapWords)
    {
        return swapWords
            ? ((uint)registers[1] << 16) | registers[0]
            : ((uint)registers[0] << 16) | registers[1];
    }

    private static ModbusDataType? NormalizeDataType(string? dataType)
    {
        return (dataType ?? string.Empty).Trim().ToLowerInvariant() switch
        {
            "uint16" or "u16" or "word" => ModbusDataType.UInt16,
            "int16" or "i16" => ModbusDataType.Int16,
            "uint32" or "u32" or "dword" => ModbusDataType.UInt32,
            "int32" or "i32" => ModbusDataType.Int32,
            "float32" or "float" or "f32" => ModbusDataType.Float32,
            _ => null
        };
    }

    private enum ModbusDataType
    {
        UInt16,
        Int16,
        UInt32,
        Int32,
        Float32
    }
}
