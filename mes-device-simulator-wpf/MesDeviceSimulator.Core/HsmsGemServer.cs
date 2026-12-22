using System.IO;
using System.Net;
using System.Net.Sockets;
using MesDeviceProtocols;

namespace MESDeviceSimulator.Core;

/// <summary>
/// Minimal passive HSMS-SS endpoint for local SECS/GEM adapter testing.
/// Handles Select / Linktest, S1F1 -> S1F2 and S1F3 -> S1F4 status polling for the
/// first simulated device. SVID map: 1001 temperature*10, 1002 speed,
/// 1003 pressure*100, 1004 power*10.
/// </summary>
public sealed class HsmsGemServer : IAsyncDisposable
{
    private readonly SimulationSnapshotStore _store;
    private readonly IPAddress _bindAddress;
    private readonly int _configuredPort;
    private TcpListener? _listener;
    private CancellationTokenSource? _cts;
    private Task? _acceptTask;

    public HsmsGemServer(SimulationSnapshotStore store, int port = 5000, string bindAddress = "127.0.0.1")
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
                while (!cancellationToken.IsCancellationRequested)
                {
                    var frame = await HsmsFrameCodec.ReadFrameAsync(stream, cancellationToken).ConfigureAwait(false);
                    switch (frame.SType)
                    {
                        case HsmsFrameCodec.STypeSelectRequest:
                            await HsmsFrameCodec.WriteFrameAsync(
                                stream,
                                new HsmsFrame(HsmsFrameCodec.ControlSessionId, 0xFF, 0, 0, HsmsFrameCodec.STypeSelectResponse, Array.Empty<byte>()),
                                cancellationToken).ConfigureAwait(false);
                            break;
                        case HsmsFrameCodec.STypeLinktestRequest:
                            await HsmsFrameCodec.WriteFrameAsync(
                                stream,
                                new HsmsFrame(HsmsFrameCodec.ControlSessionId, 0xFF, 0, 0, HsmsFrameCodec.STypeLinktestResponse, Array.Empty<byte>()),
                                cancellationToken).ConfigureAwait(false);
                            break;
                        case HsmsFrameCodec.STypeSeparateRequest:
                            return;
                        case HsmsFrameCodec.STypeData:
                            await HandleDataAsync(stream, frame, cancellationToken).ConfigureAwait(false);
                            break;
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
            catch (SocketException)
            {
                // client disconnected
            }
        }
    }

    private async Task HandleDataAsync(NetworkStream stream, HsmsFrame frame, CancellationToken cancellationToken)
    {
        if (frame.Stream == 1 && frame.Function == 1)
        {
            var reply = SecsItem.List().Encode();
            await HsmsFrameCodec.WriteFrameAsync(
                stream,
                new HsmsFrame(frame.SessionId, 1, 2, 0, 0, reply),
                cancellationToken).ConfigureAwait(false);
            return;
        }

        if (frame.Stream == 1 && frame.Function == 3)
        {
            var svids = new List<uint>();
            if (frame.Data.Length > 0)
            {
                var request = SecsItem.Decode(frame.Data);
                if (request.Items != null)
                {
                    foreach (var item in request.Items)
                    {
                        svids.Add((uint)Math.Round(item.ToDouble()));
                    }
                }
            }

            var device = _store.GetByIndex(0);
            var values = svids.Select(svid => SecsItem.U2(ReadSvid(device, svid)));
            var reply = SecsItem.List(values).Encode();
            await HsmsFrameCodec.WriteFrameAsync(
                stream,
                new HsmsFrame(frame.SessionId, 1, 4, 0, 0, reply),
                cancellationToken).ConfigureAwait(false);
        }
    }

    private static ushort ReadSvid(SimulatedTelemetry? device, uint svid)
    {
        if (device == null)
        {
            return 0;
        }

        var value = svid switch
        {
            1001 => Math.Round(device.Temperature * 10),
            1002 => Math.Round(device.Speed),
            1003 => Math.Round(device.Pressure * 100),
            1004 => Math.Round(device.Power * 10),
            _ => 0
        };

        return (ushort)Math.Clamp(value, 0, ushort.MaxValue);
    }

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
