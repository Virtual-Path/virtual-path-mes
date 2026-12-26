namespace MesDeviceGateway.Config;

/// <summary>
/// Edge protocol adapter configuration. One adapter polls one field device
/// (PLC, CNC, sensor gateway or SECS/GEM equipment) and publishes its metrics
/// through the existing cleansing / Kafka pipeline.
/// </summary>
public sealed class AdapterConfig
{
    /// <summary>Unique adapter id used in logs and status endpoints.</summary>
    public string Id { get; set; } = string.Empty;

    /// <summary>Protocol key: modbus-tcp, opc-ua or secs-gem.</summary>
    public string Protocol { get; set; } = string.Empty;

    /// <summary>Whether the adapter should be started. Templates ship disabled by default.</summary>
    public bool Enabled { get; set; } = true;

    /// <summary>MES device code written to Kafka (for example DEV-PLC-001).</summary>
    public string DeviceId { get; set; } = string.Empty;

    /// <summary>Optional display name for documentation and logs.</summary>
    public string DeviceName { get; set; } = string.Empty;

    /// <summary>Polling interval in milliseconds.</summary>
    public int PollIntervalMs { get; set; } = 2000;

    /// <summary>Connect / request timeout in milliseconds.</summary>
    public int TimeoutMs { get; set; } = 2000;

    public ModbusTcpAdapterOptions? ModbusTcp { get; set; }

    public OpcUaAdapterOptions? OpcUa { get; set; }

    public SecsGemAdapterOptions? SecsGem { get; set; }

    public SampleAdapterOptions? Sample { get; set; }
}

/// <summary>
/// Options for the reference sample adapter (synthetic telemetry, useful as a plugin template).
/// </summary>
public sealed class SampleAdapterOptions
{
    public double BaseValue { get; set; } = 25.0;

    public double Amplitude { get; set; } = 2.0;

    public string MetricName { get; set; } = "value";
}

public sealed class ModbusTcpAdapterOptions
{
    public string Host { get; set; } = "127.0.0.1";

    public int Port { get; set; } = 502;

    public byte UnitId { get; set; } = 1;

    /// <summary>Default register area: HoldingRegister, InputRegister, Coil or DiscreteInput.</summary>
    public string RegisterType { get; set; } = "HoldingRegister";

    public List<ModbusMetricOptions> Metrics { get; set; } = new();
}

public sealed class ModbusMetricOptions
{
    /// <summary>Metric name written to the telemetry data dictionary (for example temperature).</summary>
    public string Name { get; set; } = string.Empty;

    /// <summary>
    /// Modbus address. Supports 0-based offsets with <see cref="ModbusTcpAdapterOptions.RegisterType"/>,
    /// explicit prefixes (HR:0, IR:10, COIL:2, DI:3) and 5-digit reference addresses (40001, 30001, 10001, 00001).
    /// </summary>
    public string Address { get; set; } = string.Empty;

    /// <summary>UInt16, Int16, UInt32, Int32 or Float32 for register reads; ignored for bit reads.</summary>
    public string DataType { get; set; } = "UInt16";

    /// <summary>Swap the two 16-bit words for 32-bit values (some PLCs use low-word-first ordering).</summary>
    public bool SwapWords { get; set; }

    public double Scale { get; set; } = 1.0;

    public double Offset { get; set; }

    public string Unit { get; set; } = string.Empty;
}

public sealed class OpcUaAdapterOptions
{
    public string EndpointUrl { get; set; } = string.Empty;

    /// <summary>None, Sign or SignAndEncrypt.</summary>
    public string SecurityMode { get; set; } = "None";

    /// <summary>None or an OPC UA security policy URI (for example http://opcfoundation.org/UA/SecurityPolicy#Basic256Sha256).</summary>
    public string SecurityPolicy { get; set; } = "None";

    public string Username { get; set; } = string.Empty;

    public string Password { get; set; } = string.Empty;

    public string ApplicationName { get; set; } = "Virtual Path MES Device Gateway";

    public int SessionTimeoutMs { get; set; } = 30000;

    public List<OpcUaMetricOptions> Metrics { get; set; } = new();
}

public sealed class OpcUaMetricOptions
{
    public string Name { get; set; } = string.Empty;

    /// <summary>OPC UA NodeId string, for example ns=2;s=Line1.CNC.Temperature.</summary>
    public string NodeId { get; set; } = string.Empty;

    public double Scale { get; set; } = 1.0;

    public double Offset { get; set; }

    public string Unit { get; set; } = string.Empty;
}

public sealed class SecsGemAdapterOptions
{
    public string Host { get; set; } = "127.0.0.1";

    public int Port { get; set; } = 5000;

    /// <summary>HSMS session id / SECS device id.</summary>
    public ushort SessionId { get; set; }

    /// <summary>Active (gateway connects to equipment) or Passive (gateway listens for equipment).</summary>
    public string Mode { get; set; } = "Active";

    public int T3Ms { get; set; } = 45000;

    public int T5Ms { get; set; } = 10000;

    public int T6Ms { get; set; } = 5000;

    public List<SecsGemMetricOptions> Metrics { get; set; } = new();
}

public sealed class SecsGemMetricOptions
{
    public string Name { get; set; } = string.Empty;

    /// <summary>Status variable id requested through S1F3 and returned by S1F4.</summary>
    public uint Svid { get; set; }

    public double Scale { get; set; } = 1.0;

    public double Offset { get; set; }

    public string Unit { get; set; } = string.Empty;
}
