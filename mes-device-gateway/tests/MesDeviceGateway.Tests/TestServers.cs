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
    private readonly CancellationTokenSource _cts = new();
    private readonly Task _acceptTask;

    public int Port { get; }

    public FakeModbusTcpServer(
        Func<byte, ushort, ushort, ushort[]> registerProvider,
        Func<byte, ushort, ushort, bool[]>? bitProvider = null)
    {
        _registerProvider = registerProvider;
        _bitProvider = bitProvider;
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
            var header = new byte[7];
            var pdu = new byte[5];
            while (!_cts.IsCancellationRequested)
            {
                await stream.ReadExactlyAsync(header, _cts.Token);
                await stream.ReadExactlyAsync(pdu, _cts.Token);

                var transactionId = BinaryPrimitives.ReadUInt16BigEndian(header.AsSpan(0, 2));
                var unitId = header[6];
                var function = pdu[0];
                var address = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(1, 2));
                var quantity = BinaryPrimitives.ReadUInt16BigEndian(pdu.AsSpan(3, 2));

                byte[] responsePdu;
                if (function is 1 or 2)
                {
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
                    var registers = _registerProvider(function, address, quantity);
                    responsePdu = new byte[2 + (registers.Length * 2)];
                    responsePdu[0] = function;
                    responsePdu[1] = (byte)(registers.Length * 2);
                    for (var i = 0; i < registers.Length; i++)
                    {
                        BinaryPrimitives.WriteUInt16BigEndian(responsePdu.AsSpan(2 + (i * 2), 2), registers[i]);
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
