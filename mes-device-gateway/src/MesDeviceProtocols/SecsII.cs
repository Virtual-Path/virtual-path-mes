using System.Buffers.Binary;
using System.Globalization;
using System.Text;

namespace MesDeviceProtocols;

public enum SecsFormat : byte
{
    List = 0x00,
    Binary = 0x08,
    Boolean = 0x09,
    Ascii = 0x10,
    I8 = 0x18,
    I1 = 0x19,
    I2 = 0x1A,
    I4 = 0x1C,
    F8 = 0x20,
    F4 = 0x24,
    U8 = 0x28,
    U1 = 0x29,
    U2 = 0x2A,
    U4 = 0x2C
}

/// <summary>
/// Minimal SECS-II item encoder / decoder for S1F3 / S1F4 status polling.
/// Supports lists, ASCII, binary, boolean and standard numeric item types.
/// </summary>
public sealed class SecsItem
{
    private SecsItem(SecsFormat format, object? value = null, IReadOnlyList<SecsItem>? items = null)
    {
        Format = format;
        Value = value;
        Items = items;
    }

    public SecsFormat Format { get; }

    public object? Value { get; }

    public IReadOnlyList<SecsItem>? Items { get; }

    public static SecsItem List(params SecsItem[] items) => new(SecsFormat.List, items: items);

    public static SecsItem List(IEnumerable<SecsItem> items) => new(SecsFormat.List, items: items.ToList());

    public static SecsItem Ascii(string value) => new(SecsFormat.Ascii, value);

    public static SecsItem Binary(byte[] value) => new(SecsFormat.Binary, value);

    public static SecsItem Boolean(bool value) => new(SecsFormat.Boolean, value);

    public static SecsItem U1(byte value) => new(SecsFormat.U1, value);

    public static SecsItem U2(ushort value) => new(SecsFormat.U2, value);

    public static SecsItem U4(uint value) => new(SecsFormat.U4, value);

    public static SecsItem U8(ulong value) => new(SecsFormat.U8, value);

    public static SecsItem I1(sbyte value) => new(SecsFormat.I1, value);

    public static SecsItem I2(short value) => new(SecsFormat.I2, value);

    public static SecsItem I4(int value) => new(SecsFormat.I4, value);

    public static SecsItem I8(long value) => new(SecsFormat.I8, value);

    public static SecsItem F4(float value) => new(SecsFormat.F4, value);

    public static SecsItem F8(double value) => new(SecsFormat.F8, value);

    public byte[] Encode()
    {
        var output = new List<byte>();
        EncodeTo(output);
        return output.ToArray();
    }

    public double ToDouble()
    {
        return Format switch
        {
            SecsFormat.U1 or SecsFormat.U2 or SecsFormat.U4 or SecsFormat.U8 or
            SecsFormat.I1 or SecsFormat.I2 or SecsFormat.I4 or SecsFormat.I8 or
            SecsFormat.F4 or SecsFormat.F8 => Convert.ToDouble(Value, CultureInfo.InvariantCulture),
            SecsFormat.Boolean => Value is true ? 1d : 0d,
            SecsFormat.Ascii when double.TryParse((string?)Value, NumberStyles.Float, CultureInfo.InvariantCulture, out var parsed) => parsed,
            _ => throw new InvalidOperationException($"SECS item format {Format} cannot be converted to a number.")
        };
    }

    public static SecsItem Decode(byte[] data)
    {
        if (data == null || data.Length == 0)
        {
            throw new InvalidOperationException("SECS-II data is empty.");
        }

        var offset = 0;
        var item = DecodeAt(data, ref offset);
        if (offset != data.Length)
        {
            throw new InvalidOperationException($"SECS-II data has {data.Length - offset} trailing byte(s).");
        }

        return item;
    }

    private void EncodeTo(List<byte> output)
    {
        switch (Format)
        {
            case SecsFormat.List:
            {
                var items = Items ?? Array.Empty<SecsItem>();
                WriteHeader(output, Format, items.Count);
                foreach (var item in items)
                {
                    item.EncodeTo(output);
                }

                break;
            }
            case SecsFormat.Ascii:
            {
                var bytes = Encoding.ASCII.GetBytes((string)(Value ?? string.Empty));
                WriteHeader(output, Format, bytes.Length);
                output.AddRange(bytes);
                break;
            }
            case SecsFormat.Binary:
            {
                var bytes = (byte[])(Value ?? Array.Empty<byte>());
                WriteHeader(output, Format, bytes.Length);
                output.AddRange(bytes);
                break;
            }
            case SecsFormat.Boolean:
            {
                WriteHeader(output, Format, 1);
                output.Add((bool)(Value ?? false) ? (byte)1 : (byte)0);
                break;
            }
            default:
            {
                WriteHeader(output, Format, 1);
                WriteNumber(output, Format, Value);
                break;
            }
        }
    }

    private static void WriteHeader(List<byte> output, SecsFormat format, int length)
    {
        var lengthBytes = length <= 0xFF ? 1 : length <= 0xFFFF ? 2 : 3;
        if (length > 0xFFFFFF)
        {
            throw new InvalidOperationException("SECS-II item is too large.");
        }

        output.Add((byte)(((byte)format << 2) | lengthBytes));
        for (var i = lengthBytes - 1; i >= 0; i--)
        {
            output.Add((byte)((length >> (8 * i)) & 0xFF));
        }
    }

    private static void WriteNumber(List<byte> output, SecsFormat format, object? value)
    {
        Span<byte> buffer = stackalloc byte[8];
        switch (format)
        {
            case SecsFormat.U1:
                output.Add(Convert.ToByte(value, CultureInfo.InvariantCulture));
                break;
            case SecsFormat.U2:
                BinaryPrimitives.WriteUInt16BigEndian(buffer, Convert.ToUInt16(value, CultureInfo.InvariantCulture));
                output.AddRange(buffer[..2].ToArray());
                break;
            case SecsFormat.U4:
                BinaryPrimitives.WriteUInt32BigEndian(buffer, Convert.ToUInt32(value, CultureInfo.InvariantCulture));
                output.AddRange(buffer[..4].ToArray());
                break;
            case SecsFormat.U8:
                BinaryPrimitives.WriteUInt64BigEndian(buffer, Convert.ToUInt64(value, CultureInfo.InvariantCulture));
                output.AddRange(buffer.ToArray());
                break;
            case SecsFormat.I1:
                output.Add(unchecked((byte)Convert.ToSByte(value, CultureInfo.InvariantCulture)));
                break;
            case SecsFormat.I2:
                BinaryPrimitives.WriteInt16BigEndian(buffer, Convert.ToInt16(value, CultureInfo.InvariantCulture));
                output.AddRange(buffer[..2].ToArray());
                break;
            case SecsFormat.I4:
                BinaryPrimitives.WriteInt32BigEndian(buffer, Convert.ToInt32(value, CultureInfo.InvariantCulture));
                output.AddRange(buffer[..4].ToArray());
                break;
            case SecsFormat.I8:
                BinaryPrimitives.WriteInt64BigEndian(buffer, Convert.ToInt64(value, CultureInfo.InvariantCulture));
                output.AddRange(buffer.ToArray());
                break;
            case SecsFormat.F4:
                BinaryPrimitives.WriteSingleBigEndian(buffer, Convert.ToSingle(value, CultureInfo.InvariantCulture));
                output.AddRange(buffer[..4].ToArray());
                break;
            case SecsFormat.F8:
                BinaryPrimitives.WriteDoubleBigEndian(buffer, Convert.ToDouble(value, CultureInfo.InvariantCulture));
                output.AddRange(buffer.ToArray());
                break;
            default:
                throw new InvalidOperationException($"Unsupported SECS numeric format {format}.");
        }
    }

    private static SecsItem DecodeAt(ReadOnlySpan<byte> data, ref int offset)
    {
        if (offset >= data.Length)
        {
            throw new InvalidOperationException("Unexpected end of SECS-II data.");
        }

        var formatByte = data[offset++];
        var lengthBytes = formatByte & 0x03;
        if (lengthBytes == 0)
        {
            throw new InvalidOperationException("SECS-II length byte count cannot be zero.");
        }

        var format = (SecsFormat)(formatByte >> 2);
        var length = 0;
        for (var i = 0; i < lengthBytes; i++)
        {
            if (offset >= data.Length)
            {
                throw new InvalidOperationException("Unexpected end of SECS-II length.");
            }

            length = (length << 8) | data[offset++];
        }

        switch (format)
        {
            case SecsFormat.List:
            {
                var items = new List<SecsItem>(length);
                for (var i = 0; i < length; i++)
                {
                    items.Add(DecodeAt(data, ref offset));
                }

                return new SecsItem(format, items: items);
            }
            case SecsFormat.Ascii:
            {
                EnsureAvailable(data, offset, length);
                var text = Encoding.ASCII.GetString(data.Slice(offset, length));
                offset += length;
                return new SecsItem(format, text);
            }
            case SecsFormat.Binary:
            {
                EnsureAvailable(data, offset, length);
                var bytes = data.Slice(offset, length).ToArray();
                offset += length;
                return new SecsItem(format, bytes);
            }
            case SecsFormat.Boolean:
            {
                EnsureAvailable(data, offset, length);
                var value = length > 0 && data[offset] != 0;
                offset += length;
                return new SecsItem(format, value);
            }
            default:
            {
                var size = FormatSize(format);
                EnsureAvailable(data, offset, length * size);
                var value = ReadNumber(data.Slice(offset, size), format);
                offset += length * size;
                return new SecsItem(format, value);
            }
        }
    }

    private static int FormatSize(SecsFormat format) => format switch
    {
        SecsFormat.U1 or SecsFormat.I1 => 1,
        SecsFormat.U2 or SecsFormat.I2 => 2,
        SecsFormat.U4 or SecsFormat.I4 or SecsFormat.F4 => 4,
        SecsFormat.U8 or SecsFormat.I8 or SecsFormat.F8 => 8,
        _ => throw new InvalidOperationException($"Unsupported SECS format {format}.")
    };

    private static object ReadNumber(ReadOnlySpan<byte> data, SecsFormat format) => format switch
    {
        SecsFormat.U1 => data[0],
        SecsFormat.U2 => BinaryPrimitives.ReadUInt16BigEndian(data),
        SecsFormat.U4 => BinaryPrimitives.ReadUInt32BigEndian(data),
        SecsFormat.U8 => BinaryPrimitives.ReadUInt64BigEndian(data),
        SecsFormat.I1 => unchecked((sbyte)data[0]),
        SecsFormat.I2 => BinaryPrimitives.ReadInt16BigEndian(data),
        SecsFormat.I4 => BinaryPrimitives.ReadInt32BigEndian(data),
        SecsFormat.I8 => BinaryPrimitives.ReadInt64BigEndian(data),
        SecsFormat.F4 => BinaryPrimitives.ReadSingleBigEndian(data),
        SecsFormat.F8 => BinaryPrimitives.ReadDoubleBigEndian(data),
        _ => throw new InvalidOperationException($"Unsupported SECS numeric format {format}.")
    };

    private static void EnsureAvailable(ReadOnlySpan<byte> data, int offset, int count)
    {
        if (count < 0 || offset < 0 || offset + count > data.Length)
        {
            throw new InvalidOperationException("SECS-II item length exceeds available data.");
        }
    }
}
