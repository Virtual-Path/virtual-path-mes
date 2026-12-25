using System.Globalization;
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

    public bool SupportsWrite => true;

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

    /// <summary>
    /// Writes one holding register (FC 06 for 16-bit types, FC 16 for 32-bit types) or one coil
    /// (FC 05). Read-only areas (discrete inputs, input registers) and invalid values are
    /// rejected before anything is sent to the wire. When <see cref="DeviceWriteRequest.ReadBack"/>
    /// is set the point is read back and its value is returned in <c>ReadbackValue</c>.
    /// </summary>
    public async Task<DeviceWriteResult> WriteAsync(DeviceWriteRequest request, CancellationToken cancellationToken)
    {
        var options = Config.ModbusTcp
            ?? throw new InvalidOperationException($"Adapter '{Config.Id}' is missing ModbusTcp options.");
        if (!_client.IsConnected)
        {
            return DeviceWriteResult.Failed(null, null, "Modbus TCP client is not connected.");
        }

        if (!ModbusAddressParser.TryParse(request.Address, options.RegisterType, out var address))
        {
            return DeviceWriteResult.Invalid($"Invalid Modbus address '{request.Address}'.");
        }

        if (address.Type is ModbusRegisterType.DiscreteInput or ModbusRegisterType.InputRegister)
        {
            return DeviceWriteResult.Invalid(
                $"Modbus address '{request.Address}' is read-only ({address.Type}).");
        }

        var valueText = (request.Value ?? string.Empty).Trim();

        if (address.Type == ModbusRegisterType.Coil)
        {
            if (!TryParseCoilValue(valueText, out var coil))
            {
                return DeviceWriteResult.Invalid(
                    $"Value '{request.Value}' is not a valid coil value (use 0/1 or true/false).");
            }

            await _client.WriteSingleCoilAsync(options.UnitId, address.Offset, coil, Config.TimeoutMs, cancellationToken)
                .ConfigureAwait(false);
            string? coilReadback = null;
            if (request.ReadBack)
            {
                var bits = await _client.ReadBitsAsync(
                        ModbusRegisterType.Coil, options.UnitId, address.Offset, 1, Config.TimeoutMs, cancellationToken)
                    .ConfigureAwait(false);
                coilReadback = bits[0] ? "1" : "0";
            }

            return DeviceWriteResult.Success(coil ? "1" : "0", coilReadback);
        }

        var dataType = NormalizeDataType(request.DataType);
        if (dataType == null)
        {
            return DeviceWriteResult.Invalid($"Unsupported Modbus data type '{request.DataType}'.");
        }

        if (!TryEncodeWriteValue(valueText, dataType.Value, out var registers, out var encodeError))
        {
            return DeviceWriteResult.Invalid(
                $"Value '{request.Value}' cannot be encoded as {request.DataType}: {encodeError}");
        }

        var readBackCount = (ushort)registers.Length;
        if (registers.Length == 1)
        {
            await _client.WriteSingleRegisterAsync(
                    options.UnitId, address.Offset, registers[0], Config.TimeoutMs, cancellationToken)
                .ConfigureAwait(false);
        }
        else
        {
            await _client.WriteMultipleRegistersAsync(
                    options.UnitId, address.Offset, registers, Config.TimeoutMs, cancellationToken)
                .ConfigureAwait(false);
        }

        var written = FormatRegisters(registers, dataType.Value);
        string? readback = null;
        if (request.ReadBack)
        {
            var readRegisters = await _client.ReadRegistersAsync(
                    ModbusRegisterType.HoldingRegister, options.UnitId, address.Offset, readBackCount,
                    Config.TimeoutMs, cancellationToken)
                .ConfigureAwait(false);
            readback = FormatRegisters(readRegisters, dataType.Value);
        }

        return DeviceWriteResult.Success(written, readback);
    }

    public ValueTask DisposeAsync() => _client.DisposeAsync();

    private static bool TryParseCoilValue(string text, out bool value)
    {
        switch (text.Trim().ToLowerInvariant())
        {
            case "1" or "true" or "on":
                value = true;
                return true;
            case "0" or "false" or "off":
                value = false;
                return true;
            default:
                value = false;
                return false;
        }
    }

    private static bool TryEncodeWriteValue(
        string valueText,
        ModbusDataType dataType,
        out ushort[] registers,
        out string? error)
    {
        registers = Array.Empty<ushort>();
        error = null;
        if (string.IsNullOrWhiteSpace(valueText) ||
            !double.TryParse(valueText, NumberStyles.Float, CultureInfo.InvariantCulture, out var numeric) ||
            double.IsNaN(numeric) || double.IsInfinity(numeric))
        {
            error = "value must be a finite number";
            return false;
        }

        switch (dataType)
        {
            case ModbusDataType.UInt16:
                if (numeric < 0 || numeric > ushort.MaxValue)
                {
                    error = "value out of range for UInt16 (0..65535)";
                    return false;
                }

                registers = new[] { (ushort)Math.Round(numeric, MidpointRounding.AwayFromZero) };
                return true;

            case ModbusDataType.Int16:
                if (numeric < short.MinValue || numeric > short.MaxValue)
                {
                    error = "value out of range for Int16 (-32768..32767)";
                    return false;
                }

                registers = new[] { unchecked((ushort)(short)Math.Round(numeric, MidpointRounding.AwayFromZero)) };
                return true;

            case ModbusDataType.UInt32:
                if (numeric < 0 || numeric > uint.MaxValue)
                {
                    error = "value out of range for UInt32 (0..4294967295)";
                    return false;
                }

                registers = SplitWords(unchecked((uint)Math.Round(numeric, MidpointRounding.AwayFromZero)));
                return true;

            case ModbusDataType.Int32:
                if (numeric < int.MinValue || numeric > int.MaxValue)
                {
                    error = "value out of range for Int32";
                    return false;
                }

                registers = SplitWords(unchecked((uint)(int)Math.Round(numeric, MidpointRounding.AwayFromZero)));
                return true;

            case ModbusDataType.Float32:
                if (numeric > float.MaxValue || numeric < -float.MaxValue)
                {
                    error = "value out of range for Float32";
                    return false;
                }

                registers = SplitWords(unchecked((uint)BitConverter.SingleToInt32Bits((float)numeric)));
                return true;

            default:
                error = $"unsupported data type '{dataType}'";
                return false;
        }
    }

    /// <summary>High word first, matching the default (non-swapped) decode order of <see cref="DecodeRegisters"/>.</summary>
    private static ushort[] SplitWords(uint value)
        => new[] { (ushort)(value >> 16), (ushort)(value & 0xFFFF) };

    private static string FormatRegisters(ushort[] registers, ModbusDataType dataType)
    {
        if (dataType == ModbusDataType.Float32)
        {
            var floatValue = BitConverter.Int32BitsToSingle(unchecked((int)CombineUInt32(registers, false)));
            return floatValue.ToString("R", CultureInfo.InvariantCulture);
        }

        var raw = DecodeRegisters(registers, dataType, false);
        return ((long)raw).ToString(CultureInfo.InvariantCulture);
    }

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
