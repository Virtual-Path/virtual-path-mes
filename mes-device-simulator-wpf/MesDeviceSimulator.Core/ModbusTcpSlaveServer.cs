using System.Buffers.Binary;
using System.IO;
using System.Net;
using System.Net.Sockets;

namespace MESDeviceSimulator.Core;

/// <summary>
/// Minimal Modbus TCP slave exposing simulated devices as holding/input registers
/// and coils so the gateway Modbus adapter can be tested end to end locally.
/// Unit id 1 maps to the first simulated device, unit id 2 to the second, etc.
/// Holding register map: 0 temperature*10 (Int16), 1 speed, 2 pressure*100, 3 power*10.
/// Coil 0 is true while the device status is ONLINE.
/// </summary>
public sealed class ModbusTcpSlaveServer : IAsyncDisposable
{
    private readonly SimulationSnapshotStore _store;
    private readonly IPAddress _bindAddress;
    private readonly int _configuredPort;
    private TcpListener? _listener;
    private CancellationTokenSource? _cts;
    private Task? _acceptTask;

    public ModbusTcpSlaveServer(SimulationSnapshotStore store, int port = 1502, string bindAddress = "127.0.0.1")
    {
        _store = store;
        _configuredPort = port;
        _bindAddress = ResolveBindAddress(bindAddress);
    }

    public bool IsRunning { get; private set; }

    public int Port { get; private set; }

    public void Start()
    {
        if (IsRunning)
        {
            return;
        }

        var listener = new TcpListener(_bindAddress, _configuredPort);
        listener.Start();
        _listener = listener;
        Port = ((IPEndPoint)listener.LocalEndpoint).Port;
        _cts = new CancellationTokenSource();
        IsRunning = true;
        _acceptTask = Task.Run(() => AcceptLoopAsync(listener, _cts.Token));
    }

    public async Task StopAsync()
    {
        if (!IsRunning && _listener == null)
        {
            return;
        }

        try
        {
            _cts?.Cancel();
        }
        catch
        {
            // ignore cancellation errors
        }

        try
        {
            _listener?.Stop();
        }
        catch
        {
            // ignore close errors
        }

        if (_acceptTask != null)
        {
            try
            {
                await _acceptTask.ConfigureAwait(false);
            }
            catch
            {
                // ignore shutdown errors
            }
        }

        _acceptTask = null;
        _listener = null;
        _cts?.Dispose();
        _cts = null;
        IsRunning = false;
    }

    private async Task AcceptLoopAsync(TcpListener listener, CancellationToken cancellationToken)
    {
        try
        {
            while (!cancellationToken.IsCancellationRequested)
            {
                var client = await listener.AcceptTcpClientAsync(cancellationToken).ConfigureAwait(false);
                client.NoDelay = true;
                _ = HandleClientAsync(client, cancellationToken);
            }
        }
        catch (OperationCanceledException)
        {
            // normal shutdown
        }
        catch (ObjectDisposedException)
        {
            // listener stopped
        }
        catch (SocketException)
        {
            // listener stopped
        }
        finally
        {
            IsRunning = false;
        }
    }

    private async Task HandleClientAsync(TcpClient client, CancellationToken cancellationToken)
    {
        using (client)
        {
            try
            {
                var stream = client.GetStream();
                var request = new byte[12];
                while (!cancellationToken.IsCancellationRequested)
                {
                    await stream.ReadExactlyAsync(request, cancellationToken).ConfigureAwait(false);
                    var transactionId = BinaryPrimitives.ReadUInt16BigEndian(request.AsSpan(0, 2));
                    var unitId = request[6];
                    var function = request[7];
                    var address = BinaryPrimitives.ReadUInt16BigEndian(request.AsSpan(8, 2));
                    var quantity = BinaryPrimitives.ReadUInt16BigEndian(request.AsSpan(10, 2));

                    var pdu = BuildResponse(unitId, function, address, quantity);
                    var response = new byte[7 + pdu.Length];
                    BinaryPrimitives.WriteUInt16BigEndian(response.AsSpan(0, 2), transactionId);
                    BinaryPrimitives.WriteUInt16BigEndian(response.AsSpan(2, 2), 0);
                    BinaryPrimitives.WriteUInt16BigEndian(response.AsSpan(4, 2), (ushort)(pdu.Length + 1));
                    response[6] = unitId;
                    pdu.CopyTo(response, 7);
                    await stream.WriteAsync(response, cancellationToken).ConfigureAwait(false);
                    await stream.FlushAsync(cancellationToken).ConfigureAwait(false);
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
            catch (SocketException)
            {
                // client disconnected
            }
        }
    }

    private byte[] BuildResponse(byte unitId, byte function, ushort address, ushort quantity)
    {
        var index = unitId == 0 ? 0 : unitId - 1;
        var device = _store.GetByIndex(index);
        if (device == null)
        {
            return Exception(function, 0x02);
        }

        if (function is 3 or 4)
        {
            if (quantity is 0 or > 125)
            {
                return Exception(function, 0x03);
            }

            var pdu = new byte[2 + (quantity * 2)];
            pdu[0] = function;
            pdu[1] = (byte)(quantity * 2);
            for (var i = 0; i < quantity; i++)
            {
                var register = ReadRegister(device, address + i);
                BinaryPrimitives.WriteUInt16BigEndian(pdu.AsSpan(2 + (i * 2), 2), register);
            }

            return pdu;
        }

        if (function is 1 or 2)
        {
            if (quantity is 0 or > 2000)
            {
                return Exception(function, 0x03);
            }

            var byteCount = (quantity + 7) / 8;
            var pdu = new byte[2 + byteCount];
            pdu[0] = function;
            pdu[1] = (byte)byteCount;
            var running = string.Equals(device.Status, "ONLINE", StringComparison.OrdinalIgnoreCase);
            for (var i = 0; i < quantity; i++)
            {
                var bitAddress = address + i;
                if (bitAddress == 0 && running)
                {
                    pdu[2] |= 0x01;
                }
            }

            return pdu;
        }

        return Exception(function, 0x01);
    }

    private static ushort ReadRegister(SimulatedTelemetry device, int address) => address switch
    {
        0 => unchecked((ushort)(short)Math.Round(device.Temperature * 10)),
        1 => ClampUInt16(Math.Round(device.Speed)),
        2 => ClampUInt16(Math.Round(device.Pressure * 100)),
        3 => ClampUInt16(Math.Round(device.Power * 10)),
        _ => 0
    };

    private static ushort ClampUInt16(double value) => (ushort)Math.Clamp(value, 0, ushort.MaxValue);

    private static byte[] Exception(byte function, byte code) => new[] { (byte)(function | 0x80), code };

    private static IPAddress ResolveBindAddress(string host)
    {
        if (IPAddress.TryParse(host, out var address))
        {
            return address;
        }

        return string.Equals(host, "localhost", StringComparison.OrdinalIgnoreCase)
            ? IPAddress.Loopback
            : IPAddress.Any;
    }

    public async ValueTask DisposeAsync()
    {
        await StopAsync().ConfigureAwait(false);
    }
}
