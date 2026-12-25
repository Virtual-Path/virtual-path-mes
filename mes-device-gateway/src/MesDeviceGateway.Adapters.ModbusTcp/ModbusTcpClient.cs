using System.Buffers.Binary;
using System.Globalization;
using System.Net.Sockets;

namespace MesDeviceGateway.Protocols;

public enum ModbusRegisterType
{
    Coil,
    DiscreteInput,
    HoldingRegister,
    InputRegister
}

public readonly record struct ModbusAddress(ModbusRegisterType Type, ushort Offset);

/// <summary>
/// Parses Modbus addresses from 0-based offsets, explicit prefixes (HR:/IR:/COIL:/DI:)
/// or 5-digit reference notation (40001, 30001, 10001, 00001).
/// </summary>
public static class ModbusAddressParser
{
    public static bool TryParse(string? text, string? defaultRegisterType, out ModbusAddress address)
    {
        address = default;
        if (string.IsNullOrWhiteSpace(text))
        {
            return false;
        }

        var value = text.Trim();
        var colon = value.IndexOf(':');
        if (colon > 0)
        {
            var prefix = value[..colon].Trim().ToUpperInvariant();
            var offsetText = value[(colon + 1)..].Trim();
            if (!int.TryParse(offsetText, NumberStyles.Integer, CultureInfo.InvariantCulture, out var raw) ||
                raw < 0 || raw > 65535)
            {
                return false;
            }

            var type = prefix switch
            {
                "HR" or "HOLDING" or "HOLDINGREGISTER" => ModbusRegisterType.HoldingRegister,
                "IR" or "INPUT" or "INPUTREGISTER" => ModbusRegisterType.InputRegister,
                "COIL" => ModbusRegisterType.Coil,
                "DI" or "DISCRETE" or "DISCRETEINPUT" => ModbusRegisterType.DiscreteInput,
                _ => (ModbusRegisterType?)null
            };

            if (type == null)
            {
                return false;
            }

            address = new ModbusAddress(type.Value, NormalizeTypedOffset(type.Value, raw, offsetText.Length));
            return true;
        }

        if (!int.TryParse(value, NumberStyles.Integer, CultureInfo.InvariantCulture, out var numeric) ||
            numeric < 0 || numeric > 99999)
        {
            return false;
        }

        if (numeric is >= 40001 and <= 49999)
        {
            address = new ModbusAddress(ModbusRegisterType.HoldingRegister, (ushort)(numeric - 40001));
            return true;
        }

        if (numeric is >= 30001 and <= 39999)
        {
            address = new ModbusAddress(ModbusRegisterType.InputRegister, (ushort)(numeric - 30001));
            return true;
        }

        if (numeric is >= 10001 and <= 19999)
        {
            address = new ModbusAddress(ModbusRegisterType.DiscreteInput, (ushort)(numeric - 10001));
            return true;
        }

        if (value.Length == 5 && value[0] == '0' && numeric is >= 1 and <= 9999)
        {
            address = new ModbusAddress(ModbusRegisterType.Coil, (ushort)(numeric - 1));
            return true;
        }

        if (numeric <= ushort.MaxValue &&
            Enum.TryParse<ModbusRegisterType>(defaultRegisterType, ignoreCase: true, out var defaultType))
        {
            address = new ModbusAddress(defaultType, (ushort)numeric);
            return true;
        }

        return false;
    }

    /// <summary>
    /// Prefix-qualified addresses accept both 0-based offsets (<c>holding:5</c>) and 5-digit
    /// reference notation (<c>holding:40001</c> → offset 0, <c>coil:00001</c> → offset 0), mirroring
    /// the untyped reference rules so <c>holding:40011</c> resolves to holding offset 10.
    /// </summary>
    private static ushort NormalizeTypedOffset(ModbusRegisterType type, int raw, int digits)
    {
        if (digits == 5)
        {
            switch (type)
            {
                case ModbusRegisterType.HoldingRegister when raw is >= 40001 and <= 49999:
                    return (ushort)(raw - 40001);
                case ModbusRegisterType.InputRegister when raw is >= 30001 and <= 39999:
                    return (ushort)(raw - 30001);
                case ModbusRegisterType.DiscreteInput when raw is >= 10001 and <= 19999:
                    return (ushort)(raw - 10001);
                case ModbusRegisterType.Coil when raw is >= 1 and <= 9999:
                    return (ushort)(raw - 1);
            }
        }

        return (ushort)raw;
    }
}

public sealed class ModbusException : Exception
{
    public byte Function { get; }

    public byte ExceptionCode { get; }

    public ModbusException(byte function, byte exceptionCode)
        : base($"Modbus exception: function=0x{function:X2}, code=0x{exceptionCode:X2} ({Describe(exceptionCode)})")
    {
        Function = function;
        ExceptionCode = exceptionCode;
    }

    private static string Describe(byte code) => code switch
    {
        0x01 => "Illegal Function",
        0x02 => "Illegal Data Address",
        0x03 => "Illegal Data Value",
        0x04 => "Slave Device Failure",
        0x05 => "Acknowledge",
        0x06 => "Slave Device Busy",
        0x08 => "Memory Parity Error",
        0x0A => "Gateway Path Unavailable",
        0x0B => "Gateway Target Device Failed To Respond",
        _ => "Unknown"
    };
}

/// <summary>
/// Minimal Modbus TCP master supporting function codes 01, 02, 03, 04 (reads),
/// 05 (write single coil), 06 (write single register) and 16 (write multiple registers).
/// Implemented without external dependencies so the gateway can talk to PLCs and
/// remote I/O out of the box.
/// </summary>
public sealed class ModbusTcpClient : IAsyncDisposable
{
    private readonly SemaphoreSlim _gate = new(1, 1);
    private TcpClient? _tcp;
    private NetworkStream? _stream;
    private ushort _transactionId;
    private bool _disposed;

    public bool IsConnected => !_disposed && _tcp?.Connected == true && _stream != null;

    public async Task ConnectAsync(string host, int port, int timeoutMs, CancellationToken cancellationToken)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        await DisposeConnectionAsync().ConfigureAwait(false);

        var tcp = new TcpClient
        {
            NoDelay = true
        };

        using var timeoutCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
        timeoutCts.CancelAfter(Math.Max(100, timeoutMs));
        try
        {
            await tcp.ConnectAsync(host, port, timeoutCts.Token).ConfigureAwait(false);
            _tcp = tcp;
            _stream = tcp.GetStream();
        }
        catch (OperationCanceledException) when (!cancellationToken.IsCancellationRequested)
        {
            tcp.Dispose();
            throw new TimeoutException($"Modbus TCP connect to {host}:{port} timed out after {timeoutMs} ms.");
        }
        catch
        {
            tcp.Dispose();
            throw;
        }
    }

    public async Task<bool[]> ReadBitsAsync(
        ModbusRegisterType type,
        byte unitId,
        ushort address,
        ushort count,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        if (type is not (ModbusRegisterType.Coil or ModbusRegisterType.DiscreteInput))
        {
            throw new ArgumentOutOfRangeException(nameof(type), "Bit reads require Coil or DiscreteInput.");
        }

        if (count is < 1 or > 2000)
        {
            throw new ArgumentOutOfRangeException(nameof(count), "Bit read count must be between 1 and 2000.");
        }

        var function = type == ModbusRegisterType.Coil ? (byte)0x01 : (byte)0x02;
        var pdu = await RequestAsync(function, unitId, address, count, timeoutMs, cancellationToken).ConfigureAwait(false);
        if (pdu.Length < 2)
        {
            throw new IOException("Modbus bit response is too short.");
        }

        var byteCount = pdu[1];
        var expected = (count + 7) / 8;
        if (byteCount < expected || pdu.Length < 2 + byteCount)
        {
            throw new IOException($"Modbus bit response byte count mismatch: expected {expected}, got {byteCount}.");
        }

        var bits = new bool[count];
        for (var i = 0; i < count; i++)
        {
            bits[i] = (pdu[2 + (i / 8)] & (1 << (i % 8))) != 0;
        }

        return bits;
    }

    public async Task<ushort[]> ReadRegistersAsync(
        ModbusRegisterType type,
        byte unitId,
        ushort address,
        ushort count,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        if (type is not (ModbusRegisterType.HoldingRegister or ModbusRegisterType.InputRegister))
        {
            throw new ArgumentOutOfRangeException(nameof(type), "Register reads require HoldingRegister or InputRegister.");
        }

        if (count is < 1 or > 125)
        {
            throw new ArgumentOutOfRangeException(nameof(count), "Register read count must be between 1 and 125.");
        }

        var function = type == ModbusRegisterType.HoldingRegister ? (byte)0x03 : (byte)0x04;
        var pdu = await RequestAsync(function, unitId, address, count, timeoutMs, cancellationToken).ConfigureAwait(false);
        if (pdu.Length < 2)
        {
            throw new IOException("Modbus register response is too short.");
        }

        var byteCount = pdu[1];
        if (byteCount != count * 2 || pdu.Length < 2 + byteCount)
        {
            throw new IOException($"Modbus register response byte count mismatch: expected {count * 2}, got {byteCount}.");
        }

        var registers = new ushort[count];
        for (var i = 0; i < count; i++)
        {
            registers[i] = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(2 + (i * 2), 2));
        }

        return registers;
    }

    /// <summary>Function 05: write a single coil (value true → 0xFF00, false → 0x0000).</summary>
    public async Task WriteSingleCoilAsync(
        byte unitId,
        ushort address,
        bool value,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        var pdu = new byte[5];
        pdu[0] = 0x05;
        BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(1, 2), address);
        var raw = value ? (ushort)0xFF00 : (ushort)0x0000;
        BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(3, 2), raw);

        var response = await SendPduAsync(0x05, unitId, pdu, timeoutMs, cancellationToken).ConfigureAwait(false);
        if (response.Length < 5)
        {
            throw new IOException("Modbus write single coil response is too short.");
        }

        var echoAddress = BinaryPrimitives.ReadUInt16BigEndian(response.AsSpan(1, 2));
        var echoValue = BinaryPrimitives.ReadUInt16BigEndian(response.AsSpan(3, 2));
        if (echoAddress != address || echoValue != raw)
        {
            throw new IOException(
                $"Modbus write single coil echo mismatch: expected address={address} value=0x{raw:X4}, " +
                $"got address={echoAddress} value=0x{echoValue:X4}.");
        }
    }

    /// <summary>Function 06: write a single holding register.</summary>
    public async Task WriteSingleRegisterAsync(
        byte unitId,
        ushort address,
        ushort value,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        var pdu = new byte[5];
        pdu[0] = 0x06;
        BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(1, 2), address);
        BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(3, 2), value);

        var response = await SendPduAsync(0x06, unitId, pdu, timeoutMs, cancellationToken).ConfigureAwait(false);
        if (response.Length < 5)
        {
            throw new IOException("Modbus write single register response is too short.");
        }

        var echoAddress = BinaryPrimitives.ReadUInt16BigEndian(response.AsSpan(1, 2));
        var echoValue = BinaryPrimitives.ReadUInt16BigEndian(response.AsSpan(3, 2));
        if (echoAddress != address || echoValue != value)
        {
            throw new IOException(
                $"Modbus write single register echo mismatch: expected address={address} value={value}, " +
                $"got address={echoAddress} value={echoValue}.");
        }
    }

    /// <summary>Function 16 (0x10): write consecutive holding registers (1..123 registers).</summary>
    public async Task WriteMultipleRegistersAsync(
        byte unitId,
        ushort address,
        ushort[] values,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        ArgumentNullException.ThrowIfNull(values);
        if (values.Length is < 1 or > 123)
        {
            throw new ArgumentOutOfRangeException(nameof(values), "Register write count must be between 1 and 123.");
        }

        var pdu = new byte[6 + (values.Length * 2)];
        pdu[0] = 0x10;
        BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(1, 2), address);
        BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(3, 2), (ushort)values.Length);
        pdu[5] = (byte)(values.Length * 2);
        for (var i = 0; i < values.Length; i++)
        {
            BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(6 + (i * 2), 2), values[i]);
        }

        var response = await SendPduAsync(0x10, unitId, pdu, timeoutMs, cancellationToken).ConfigureAwait(false);
        if (response.Length < 5)
        {
            throw new IOException("Modbus write multiple registers response is too short.");
        }

        var echoAddress = BinaryPrimitives.ReadUInt16BigEndian(response.AsSpan(1, 2));
        var echoQuantity = BinaryPrimitives.ReadUInt16BigEndian(response.AsSpan(3, 2));
        if (echoAddress != address || echoQuantity != values.Length)
        {
            throw new IOException(
                $"Modbus write multiple registers echo mismatch: expected address={address} quantity={values.Length}, " +
                $"got address={echoAddress} quantity={echoQuantity}.");
        }
    }

    private Task<byte[]> RequestAsync(
        byte function,
        byte unitId,
        ushort address,
        ushort quantity,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        var pdu = new byte[5];
        pdu[0] = function;
        BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(1, 2), address);
        BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(3, 2), quantity);
        return SendPduAsync(function, unitId, pdu, timeoutMs, cancellationToken);
    }

    private async Task<byte[]> SendPduAsync(
        byte function,
        byte unitId,
        byte[] requestPdu,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        var stream = _stream ?? throw new InvalidOperationException("Modbus TCP client is not connected.");

        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            using var timeoutCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
            timeoutCts.CancelAfter(Math.Max(100, timeoutMs));
            var token = timeoutCts.Token;

            var transactionId = unchecked(++_transactionId);
            var request = new byte[7 + requestPdu.Length];
            BinaryPrimitives.WriteUInt16BigEndian(request.AsSpan(0, 2), transactionId);
            BinaryPrimitives.WriteUInt16BigEndian(request.AsSpan(2, 2), 0);
            BinaryPrimitives.WriteUInt16BigEndian(request.AsSpan(4, 2), (ushort)(requestPdu.Length + 1));
            request[6] = unitId;
            requestPdu.CopyTo(request, 7);

            try
            {
                await stream.WriteAsync(request, token).ConfigureAwait(false);
                await stream.FlushAsync(token).ConfigureAwait(false);

                var header = new byte[7];
                await stream.ReadExactlyAsync(header, token).ConfigureAwait(false);

                var responseTransactionId = BinaryPrimitives.ReadUInt16BigEndian(header.AsSpan(0, 2));
                if (responseTransactionId != transactionId)
                {
                    throw new IOException(
                        $"Modbus transaction id mismatch: expected {transactionId}, got {responseTransactionId}.");
                }

                var protocolId = BinaryPrimitives.ReadUInt16BigEndian(header.AsSpan(2, 2));
                if (protocolId != 0)
                {
                    throw new IOException($"Modbus protocol id must be 0, got {protocolId}.");
                }

                var length = BinaryPrimitives.ReadUInt16BigEndian(header.AsSpan(4, 2));
                if (length is < 2 or > 260)
                {
                    throw new IOException($"Modbus response length {length} is out of range.");
                }

                var pdu = new byte[length - 1];
                await stream.ReadExactlyAsync(pdu, token).ConfigureAwait(false);

                if ((pdu[0] & 0x80) != 0)
                {
                    var code = pdu.Length > 1 ? pdu[1] : (byte)0;
                    throw new ModbusException(function, code);
                }

                if (pdu[0] != function)
                {
                    throw new IOException($"Modbus function mismatch: expected 0x{function:X2}, got 0x{pdu[0]:X2}.");
                }

                return pdu;
            }
            catch (OperationCanceledException) when (!cancellationToken.IsCancellationRequested)
            {
                throw new TimeoutException($"Modbus TCP request timed out after {timeoutMs} ms.");
            }
            catch (EndOfStreamException ex)
            {
                throw new IOException("Modbus TCP connection closed by remote device.", ex);
            }
        }
        finally
        {
            _gate.Release();
        }
    }

    private Task DisposeConnectionAsync()
    {
        try
        {
            _stream?.Dispose();
        }
        catch
        {
            // ignore close errors
        }

        try
        {
            _tcp?.Dispose();
        }
        catch
        {
            // ignore close errors
        }

        _stream = null;
        _tcp = null;
        return Task.CompletedTask;
    }

    public async ValueTask DisposeAsync()
    {
        if (_disposed)
        {
            return;
        }

        _disposed = true;
        await DisposeConnectionAsync().ConfigureAwait(false);
        _gate.Dispose();
    }
}
