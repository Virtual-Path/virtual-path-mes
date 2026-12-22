using System.Net;
using System.Net.Sockets;
using MesDeviceProtocols;

namespace MesDeviceGateway.Protocols;

/// <summary>
/// Minimal HSMS-SS (SEMI E37) connection supporting Select / Linktest handshakes
/// and SECS-II S1F3 / S1F4 status polling in Active or Passive mode.
/// </summary>
public sealed class HsmsGemClient : IAsyncDisposable
{
    private readonly SemaphoreSlim _gate = new(1, 1);
    private TcpClient? _tcp;
    private NetworkStream? _stream;
    private TcpListener? _listener;
    private ushort _sessionId;
    private bool _disposed;

    public bool IsConnected => !_disposed && _tcp?.Connected == true && _stream != null;

    public async Task ConnectAsync(
        MesDeviceGateway.Config.SecsGemAdapterOptions options,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        await DisposeConnectionAsync().ConfigureAwait(false);

        _sessionId = options.SessionId;
        var passive = string.Equals(options.Mode, "Passive", StringComparison.OrdinalIgnoreCase);

        if (passive)
        {
            var address = ResolveBindAddress(options.Host);
            var listener = new TcpListener(address, options.Port);
            listener.Start();
            _listener = listener;

            using var acceptCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
            acceptCts.CancelAfter(Math.Max(100, options.T5Ms > 0 ? options.T5Ms : timeoutMs));
            try
            {
                var tcp = await listener.AcceptTcpClientAsync(acceptCts.Token).ConfigureAwait(false);
                tcp.NoDelay = true;
                _tcp = tcp;
                _stream = tcp.GetStream();

                var selectRequest = await ReadFrameAsync(acceptCts.Token).ConfigureAwait(false);
                if (selectRequest.SType != HsmsFrameCodec.STypeSelectRequest)
                {
                    throw new IOException($"HSMS passive handshake expected Select.req, got SType={selectRequest.SType}.");
                }

                await SendFrameAsync(
                    new HsmsFrame(HsmsFrameCodec.ControlSessionId, 0xFF, 0, 0, HsmsFrameCodec.STypeSelectResponse, Array.Empty<byte>()),
                    acceptCts.Token).ConfigureAwait(false);
            }
            catch (OperationCanceledException) when (!cancellationToken.IsCancellationRequested)
            {
                throw new TimeoutException($"HSMS passive listen on {options.Host}:{options.Port} timed out waiting for equipment.");
            }
            catch
            {
                await DisposeConnectionAsync().ConfigureAwait(false);
                throw;
            }
        }
        else
        {
            var tcp = new TcpClient
            {
                NoDelay = true
            };

            using var connectCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
            connectCts.CancelAfter(Math.Max(100, timeoutMs));
            try
            {
                await tcp.ConnectAsync(options.Host, options.Port, connectCts.Token).ConfigureAwait(false);
                _tcp = tcp;
                _stream = tcp.GetStream();

                using var selectCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
                selectCts.CancelAfter(Math.Max(100, options.T5Ms > 0 ? options.T5Ms : timeoutMs));
                await SendFrameAsync(
                    new HsmsFrame(HsmsFrameCodec.ControlSessionId, 0xFF, 0, 0, HsmsFrameCodec.STypeSelectRequest, Array.Empty<byte>()),
                    selectCts.Token).ConfigureAwait(false);

                var selectResponse = await ReadFrameAsync(selectCts.Token).ConfigureAwait(false);
                if (selectResponse.SType != HsmsFrameCodec.STypeSelectResponse ||
                    selectResponse.Function is not (0 or 1))
                {
                    throw new IOException(
                        $"HSMS Select.req rejected or unexpected response (SType={selectResponse.SType}, status={selectResponse.Function}).");
                }
            }
            catch (OperationCanceledException) when (!cancellationToken.IsCancellationRequested)
            {
                tcp.Dispose();
                throw new TimeoutException($"HSMS connect/select to {options.Host}:{options.Port} timed out.");
            }
            catch
            {
                tcp.Dispose();
                await DisposeConnectionAsync().ConfigureAwait(false);
                throw;
            }
        }
    }

    /// <summary>
    /// Sends S1F3 (Selected Equipment Status Request) and returns the S1F4 data item.
    /// </summary>
    public async Task<SecsItem?> RequestStatusAsync(
        IReadOnlyList<uint> svids,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        var useU4 = svids.Any(id => id > ushort.MaxValue);
        var request = SecsItem.List(svids.Select(id => useU4 ? SecsItem.U4(id) : SecsItem.U2((ushort)id)));
        return await RequestAsync(1, 3, request, timeoutMs, cancellationToken).ConfigureAwait(false);
    }

    public async Task<SecsItem?> RequestAsync(
        byte stream,
        byte function,
        SecsItem? data,
        int timeoutMs,
        CancellationToken cancellationToken)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        if (!IsConnected)
        {
            throw new InvalidOperationException("HSMS connection is not established.");
        }

        await _gate.WaitAsync(cancellationToken).ConfigureAwait(false);
        try
        {
            using var timeoutCts = CancellationTokenSource.CreateLinkedTokenSource(cancellationToken);
            timeoutCts.CancelAfter(Math.Max(100, timeoutMs));
            var token = timeoutCts.Token;

            await SendFrameAsync(
                new HsmsFrame(_sessionId, stream, function, 0, HsmsFrameCodec.STypeData, data?.Encode() ?? Array.Empty<byte>()),
                token).ConfigureAwait(false);

            try
            {
                while (true)
                {
                    var frame = await ReadFrameAsync(token).ConfigureAwait(false);
                    if (frame.SType == HsmsFrameCodec.STypeData)
                    {
                        if (frame.Stream == stream && frame.Function == (byte)(function + 1))
                        {
                            return frame.Data.Length == 0 ? null : SecsItem.Decode(frame.Data);
                        }

                        continue;
                    }

                    if (frame.SType == HsmsFrameCodec.STypeLinktestRequest)
                    {
                        await SendFrameAsync(
                            new HsmsFrame(HsmsFrameCodec.ControlSessionId, 0xFF, 0, 0, HsmsFrameCodec.STypeLinktestResponse, Array.Empty<byte>()),
                            token).ConfigureAwait(false);
                        continue;
                    }

                    if (frame.SType == HsmsFrameCodec.STypeSelectRequest)
                    {
                        await SendFrameAsync(
                            new HsmsFrame(HsmsFrameCodec.ControlSessionId, 0xFF, 0, 0, HsmsFrameCodec.STypeSelectResponse, Array.Empty<byte>()),
                            token).ConfigureAwait(false);
                        continue;
                    }

                    if (frame.SType == HsmsFrameCodec.STypeSeparateRequest)
                    {
                        throw new IOException("HSMS Separate.req received; session terminated.");
                    }
                }
            }
            catch (OperationCanceledException) when (!cancellationToken.IsCancellationRequested)
            {
                throw new TimeoutException($"HSMS {stream}F{function} request timed out after {timeoutMs} ms.");
            }
        }
        finally
        {
            _gate.Release();
        }
    }

    private Task SendFrameAsync(HsmsFrame frame, CancellationToken cancellationToken)
    {
        var stream = _stream ?? throw new InvalidOperationException("HSMS connection is not established.");
        return HsmsFrameCodec.WriteFrameAsync(stream, frame, cancellationToken);
    }

    private Task<HsmsFrame> ReadFrameAsync(CancellationToken cancellationToken)
    {
        var stream = _stream ?? throw new InvalidOperationException("HSMS connection is not established.");
        return HsmsFrameCodec.ReadFrameAsync(stream, cancellationToken);
    }

    private static IPAddress ResolveBindAddress(string host)
    {
        if (IPAddress.TryParse(host, out var address))
        {
            return address;
        }

        if (string.Equals(host, "localhost", StringComparison.OrdinalIgnoreCase))
        {
            return IPAddress.Loopback;
        }

        return IPAddress.Any;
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

        try
        {
            _listener?.Stop();
        }
        catch
        {
            // ignore close errors
        }

        _stream = null;
        _tcp = null;
        _listener = null;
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
