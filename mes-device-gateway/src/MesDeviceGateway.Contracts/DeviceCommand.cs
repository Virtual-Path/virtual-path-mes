using System.Text.Json;
using System.Text.Json.Serialization;

namespace MesDeviceGateway.Models;

/// <summary>
/// Write command accepted by <c>POST /api/commands</c>.
/// Body: <c>{idempotencyKey, deviceId, address, dataType, value, readBack?}</c>.
/// </summary>
public sealed class DeviceCommandRequest
{
    /// <summary>Caller-generated unique key; recent keys are remembered and replayed.</summary>
    public string? IdempotencyKey { get; set; }

    /// <summary>Target device id (matches <c>AdapterConfig.DeviceId</c> or <c>AdapterConfig.Id</c>).</summary>
    public string? DeviceId { get; set; }

    /// <summary>Point address, e.g. <c>holding:40001</c>, <c>coil:00001</c> or an OPC UA NodeId.</summary>
    public string? Address { get; set; }

    /// <summary>Gateway data type, e.g. UInt16 / Int16 / UInt32 / Int32 / Float32 / Boolean.</summary>
    public string? DataType { get; set; }

    /// <summary>Target value. Accepts a JSON string ("50", "12.5", "true") or a JSON number.</summary>
    public JsonElement? Value { get; set; }

    /// <summary>Read the point back after writing (default true).</summary>
    public bool? ReadBack { get; set; }

    /// <summary>Normalised textual value (string or number accepted, booleans become true/false).</summary>
    [JsonIgnore]
    public string? ValueText
    {
        get
        {
            if (Value is not { } element)
            {
                return null;
            }

            return element.ValueKind switch
            {
                JsonValueKind.String => element.GetString(),
                JsonValueKind.Number => element.GetRawText(),
                JsonValueKind.True => "true",
                JsonValueKind.False => "false",
                _ => null
            };
        }
    }

    /// <summary>Whether the gateway should read the point back after writing (default true).</summary>
    [JsonIgnore]
    public bool ReadBackRequested => ReadBack ?? true;
}

/// <summary>
/// Acknowledgement returned by <c>POST /api/commands</c>:
/// <c>{accepted, acked, value, readbackValue, error}</c>.
/// </summary>
public sealed record DeviceCommandResponse(
    bool Accepted,
    bool Acked,
    string? Value,
    string? ReadbackValue,
    string? Error)
{
    public static DeviceCommandResponse Ok(string value, string? readbackValue)
        => new(true, true, value, readbackValue, null);

    public static DeviceCommandResponse Rejected(string error)
        => new(false, false, null, null, error);

    /// <summary>The command could not be attempted at all (e.g. adapter connection failed).</summary>
    public static DeviceCommandResponse Unavailable(string error)
        => new(false, false, null, null, error);

    public static DeviceCommandResponse Failed(string value, string? readbackValue, string error)
        => new(true, false, value, readbackValue, error);
}

/// <summary>Adapter-level write request passed to <see cref="Protocols.IDeviceProtocolAdapter.WriteAsync"/>.</summary>
public sealed record DeviceWriteRequest(string Address, string DataType, string Value, bool ReadBack);

/// <summary>
/// Adapter-level write outcome. <see cref="ErrorCode"/> is one of <c>unsupported</c>, <c>invalid</c>,
/// <c>not_found</c>, <c>readback_failed</c> or <c>write_failed</c> (informational; the HTTP response
/// only carries the <see cref="Error"/> text).
/// </summary>
public sealed record DeviceWriteResult(
    bool Acked,
    string? Value,
    string? ReadbackValue,
    string? Error,
    string? ErrorCode = null)
{
    public static DeviceWriteResult Success(string value, string? readbackValue)
        => new(true, value, readbackValue, null);

    public static DeviceWriteResult Unsupported(string error)
        => new(false, null, null, error, "unsupported");

    public static DeviceWriteResult Invalid(string error)
        => new(false, null, null, error, "invalid");

    public static DeviceWriteResult Failed(string? value, string? readbackValue, string error, string code = "write_failed")
        => new(false, value, readbackValue, error, code);

    public bool IsUnsupported => string.Equals(ErrorCode, "unsupported", StringComparison.OrdinalIgnoreCase);

    public bool IsInvalid => string.Equals(ErrorCode, "invalid", StringComparison.OrdinalIgnoreCase);

    public bool IsNotFound => string.Equals(ErrorCode, "not_found", StringComparison.OrdinalIgnoreCase);
}
