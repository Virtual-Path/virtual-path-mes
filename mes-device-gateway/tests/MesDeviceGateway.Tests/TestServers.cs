using System.Buffers.Binary;
using System.Net;
using System.Net.Sockets;
using MesDeviceProtocols;

namespace MesDeviceGateway.Tests;

internal sealed class FakeModbusTcpServer : IAsyncDisposable
{
    private readonly TcpListener _listener;
    private readonly Func<byte, ushort, ushort, ushort[]> _registerProvider;
    private readonly Func<byte, ushort, ushort, bool[]>? _bitProvider;
    private readonly Func<byte, ushort, ushort[], bool>? _writeHandler;
    private readonly CancellationTokenSource _cts = new();
    private readonly Task _acceptTask;
    private readonly object _writesLock = new();
    private readonly List<(byte Function, ushort Address, ushort[] Values)> _writes = new();

    public int Port { get; }

    /// <summary>
    /// Optional <paramref name="writeHandler"/> receives (function, address, values) for FC05/06/16
    /// writes; FC05 passes the raw 16-bit coil value (0xFF00 / 0x0000). Returning false answers with
    /// Modbus exception 0x04 (slave device failure). When omitted, all writes are acknowledged.
    /// </summary>
    public FakeModbusTcpServer(
        Func<byte, ushort, ushort, ushort[]> registerProvider,
        Func<byte, ushort, ushort, bool[]>? bitProvider = null,
        Func<byte, ushort, ushort[], bool>? writeHandler = null)
    {
        _registerProvider = registerProvider;
        _bitProvider = bitProvider;
        _writeHandler = writeHandler;
        _listener = new TcpListener(IPAddress.Loopback, 0);
        _listener.Start();
        Port = ((IPEndPoint)_listener.LocalEndpoint).Port;
        _acceptTask = Task.Run(AcceptLoopAsync);
    }

    public IReadOnlyList<(byte Function, ushort Address, ushort[] Values)> Writes
    {
        get
        {
            lock (_writesLock)
            {
                return _writes.ToList();
            }
        }
    }

    private void RecordWrite(byte function, ushort address, ushort[] values)
    {
        lock (_writesLock)
        {
            _writes.Add((function, address, values));
        }
    }

    private async Task AcceptLoopAsync()
    {
        try
        {
            using var client = await _listener.AcceptTcpClientAsync(_cts.Token);
            var stream = client.GetStream();
            var header = new byte[7];
            while (!_cts.IsCancellationRequested)
            {
                await stream.ReadExactlyAsync(header, _cts.Token);
                var transactionId = BinaryPrimitives.ReadUInt16BigEndian(header.AsSpan(0, 2));
                var unitId = header[6];
                var length = BinaryPrimitives.ReadUInt16BigEndian(header.AsSpan(4, 2));
                if (length < 2)
                {
                    break;
                }

                var pdu = new byte[length - 1];
                await stream.ReadExactlyAsync(pdu, _cts.Token);
                var function = pdu[0];

                byte[] responsePdu;
                if (function is 1 or 2)
                {
                    var address = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(1, 2));
                    var quantity = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(3, 2));
                    var bits = _bitProvider?.Invoke(function, address, quantity) ?? new bool[quantity];
                    var byteCount = (quantity + 7) / 8;
                    responsePdu = new byte[2 + byteCount];
                    responsePdu[0] = function;
                    responsePdu[1] = (byte)byteCount;
                    for (var i = 0; i < quantity; i++)
                    {
                        if (bits[i])
                        {
                            responsePdu[2 + (i / 8)] |= (byte)(1 << (i % 8));
                        }
                    }
                }
                else if (function is 3 or 4)
                {
                    var address = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(1, 2));
                    var quantity = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(3, 2));
                    var registers = _registerProvider(function, address, quantity);
                    responsePdu = new byte[2 + (registers.Length * 2)];
                    responsePdu[0] = function;
                    responsePdu[1] = (byte)(registers.Length * 2);
                    for (var i = 0; i < registers.Length; i++)
                    {
                        BinaryPrimitives.WriteUInt16BigEndian(responsePdu.AsSpan(2 + (i * 2), 2), registers[i]);
                    }
                }
                else if (function is 5 or 6)
                {
                    var address = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(1, 2));
                    var value = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(3, 2));
                    RecordWrite(function, address, new[] { value });
                    var ok = _writeHandler?.Invoke(function, address, new[] { value }) ?? true;
                    responsePdu = ok ? pdu.ToArray() : new byte[] { (byte)(function | 0x80), 0x04 };
                }
                else if (function is 16)
                {
                    var address = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(1, 2));
                    var quantity = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(3, 2));
                    var values = new ushort[quantity];
                    for (var i = 0; i < quantity; i++)
                    {
                        values[i] = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(6 + (i * 2), 2));
                    }

                    RecordWrite(function, address, values);
                    var ok = _writeHandler?.Invoke(function, address, values) ?? true;
                    if (ok)
                    {
                        responsePdu = new byte[5];
                        responsePdu[0] = 16;
                        BinaryPrimitives.WriteUInt16BigEndian(responsePdu.AsSpan(1, 2), address);
                        BinaryPrimitives.WriteUInt16BigEndian(responsePdu.AsSpan(3, 2), quantity);
                    }
                    else
                    {
                        responsePdu = new byte[] { (byte)(function | 0x80), 0x04 };
                    }
                }
                else
                {
                    responsePdu = new byte[] { (byte)(function | 0x80), 0x01 };
                }

                var response = new byte[7 + responsePdu.Length];
                BinaryPrimitives.WriteUInt16BigEndian(response.AsSpan(0, 2), transactionId);
                BinaryPrimitives.WriteUInt16BigEndian(response.AsSpan(2, 2), 0);
                BinaryPrimitives.WriteUInt16BigEndian(response.AsSpan(4, 2), (ushort)(responsePdu.Length + 1));
                response[6] = unitId;
                responsePdu.CopyTo(response, 7);
                await stream.WriteAsync(response, _cts.Token);
                await stream.FlushAsync(_cts.Token);
            }
        }
        catch (OperationCanceledException)
        {
            // normal shutdown
        }
        catch (EndOfStreamException)
        {
            // client disconnected
        }
        catch (IOException)
        {
            // client disconnected
        }
    }

    public async ValueTask DisposeAsync()
    {
        _cts.Cancel();
        _listener.Stop();
        try
        {
            await _acceptTask;
        }
        catch
        {
            // ignore shutdown errors
        }

        _cts.Dispose();
    }
}

internal sealed class FakeHsmsServer : IAsyncDisposable
{
    private readonly TcpListener _listener;
    private readonly Func<IReadOnlyList<uint>, IReadOnlyList<double>> _statusProvider;
    private readonly CancellationTokenSource _cts = new();
    private readonly Task _acceptTask;

    public int Port { get; }

    public FakeHsmsServer(Func<IReadOnlyList<uint>, IReadOnlyList<double>> statusProvider)
    {
        _statusProvider = statusProvider;
        _listener = new TcpListener(IPAddress.Loopback, 0);
        _listener.Start();
        Port = ((IPEndPoint)_listener.LocalEndpoint).Port;
        _acceptTask = Task.Run(AcceptLoopAsync);
    }

    private async Task AcceptLoopAsync()
    {
        try
        {
            using var client = await _listener.AcceptTcpClientAsync(_cts.Token);
            var stream = client.GetStream();
            while (!_cts.IsCancellationRequested)
            {
                var frame = await ReadFrameAsync(stream, _cts.Token);
                if (frame.SType == 1)
                {
                    await WriteFrameAsync(stream, new HsmsFrame(0xFFFF, 0xFF, 0, 0, 2, Array.Empty<byte>()), _cts.Token);
                }
                else if (frame.SType == 0 && frame.Stream == 1 && frame.Function == 3)
                {
                    var request = SecsItem.Decode(frame.Data);
                    var svids = new List<uint>();
                    if (request.Items != null)
                    {
                        foreach (var item in request.Items)
                        {
                            svids.Add((uint)item.ToDouble());
                        }
                    }

                    var values = _statusProvider(svids);
                    var reply = SecsItem.List(values.Select(value => SecsItem.U2((ushort)Math.Round(value))));
                    await WriteFrameAsync(
                        stream,
                        new HsmsFrame(frame.SessionId, 1, 4, 0, 0, reply.Encode()),
                        _cts.Token);
                }
                else if (frame.SType == 5)
                {
                    await WriteFrameAsync(stream, new HsmsFrame(0xFFFF, 0xFF, 0, 0, 6, Array.Empty<byte>()), _cts.Token);
                }
            }
        }
        catch (OperationCanceledException)
        {
            // normal shutdown
        }
        catch (EndOfStreamException)
        {
            // client disconnected
        }
        catch (IOException)
        {
            // client disconnected
        }
    }

    private static async Task<HsmsFrame> ReadFrameAsync(NetworkStream stream, CancellationToken ct)
    {
        var lengthBytes = new byte[4];
        await stream.ReadExactlyAsync(lengthBytes, ct);
        var length = BinaryPrimitives.ReadUInt32BigEndian(lengthBytes);
        var rest = new byte[length - 4];
        await stream.ReadExactlyAsync(rest, ct);
        return new HsmsFrame(
            BinaryPrimitives.ReadUInt16BigEndian(rest.AsSpan(0, 2)),
            rest[2],
            rest[3],
            rest[4],
            rest[5],
            rest.Length > 6 ? rest[6..] : Array.Empty<byte>());
    }

    private static async Task WriteFrameAsync(NetworkStream stream, HsmsFrame frame, CancellationToken ct)
    {
        var length = 10 + frame.Data.Length;
        var bytes = new byte[length];
        BinaryPrimitives.WriteUInt32BigEndian(bytes.AsSpan(0, 4), (uint)length);
        BinaryPrimitives.WriteUInt16BigEndian(bytes.AsSpan(4, 2), frame.SessionId);
        bytes[6] = frame.Stream;
        bytes[7] = frame.Function;
        bytes[8] = frame.PType;
        bytes[9] = frame.SType;
        frame.Data.CopyTo(bytes, 10);
        await stream.WriteAsync(bytes, ct);
        await stream.FlushAsync(ct);
    }

    public async ValueTask DisposeAsync()
    {
        _cts.Cancel();
        _listener.Stop();
        try
        {
            await _acceptTask;
        }
        catch
        {
            // ignore shutdown errors
        }

        _cts.Dispose();
    }
}
