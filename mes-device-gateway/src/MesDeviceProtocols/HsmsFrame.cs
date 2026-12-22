using System.Buffers.Binary;
using System.Net.Sockets;

namespace MesDeviceProtocols;

public readonly record struct HsmsFrame(
    ushort SessionId,
    byte Stream,
    byte Function,
    byte PType,
    byte SType,
    byte[] Data);

/// <summary>
/// Shared HSMS-SS frame reader / writer used by the gateway client and the
/// WPF simulator's passive HSMS endpoint.
/// </summary>
public static class HsmsFrameCodec
{
    public const byte STypeData = 0;
    public const byte STypeSelectRequest = 1;
    public const byte STypeSelectResponse = 2;
    public const byte STypeLinktestRequest = 5;
    public const byte STypeLinktestResponse = 6;
    public const byte STypeSeparateRequest = 9;
    public const ushort ControlSessionId = 0xFFFF;

    public static async Task WriteFrameAsync(NetworkStream stream, HsmsFrame frame, CancellationToken cancellationToken)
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

        await stream.WriteAsync(bytes, cancellationToken).ConfigureAwait(false);
        await stream.FlushAsync(cancellationToken).ConfigureAwait(false);
    }

    public static async Task<HsmsFrame> ReadFrameAsync(NetworkStream stream, CancellationToken cancellationToken)
    {
        var lengthBytes = new byte[4];
        await stream.ReadExactlyAsync(lengthBytes, cancellationToken).ConfigureAwait(false);
        var length = BinaryPrimitives.ReadUInt32BigEndian(lengthBytes);
        if (length is < 10 or > 16 * 1024 * 1024)
        {
            throw new IOException($"HSMS frame length {length} is out of range.");
        }

        var rest = new byte[length - 4];
        await stream.ReadExactlyAsync(rest, cancellationToken).ConfigureAwait(false);
        var sessionId = BinaryPrimitives.ReadUInt16BigEndian(rest.AsSpan(0, 2));
        var data = rest.Length > 6 ? rest[6..] : Array.Empty<byte>();
        return new HsmsFrame(sessionId, rest[2], rest[3], rest[4], rest[5], data);
    }
}
