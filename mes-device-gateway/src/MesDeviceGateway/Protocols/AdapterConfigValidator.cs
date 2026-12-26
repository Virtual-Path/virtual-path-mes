using MesDeviceGateway.Config;

namespace MesDeviceGateway.Protocols;

public static class AdapterConfigValidator
{
    public const string ModbusTcp = "modbus-tcp";
    public const string OpcUa = "opc-ua";
    public const string SecsGem = "secs-gem";
    public const string Sample = "sample";

    public static IReadOnlyList<string> Validate(AdapterConfig? config)
    {
        var errors = new List<string>();
        if (config == null)
        {
            errors.Add("Adapter config is null.");
            return errors;
        }

        if (string.IsNullOrWhiteSpace(config.Id))
        {
            errors.Add("Id is required.");
        }

        if (string.IsNullOrWhiteSpace(config.DeviceId))
        {
            errors.Add("DeviceId is required.");
        }
        else if (!System.Text.RegularExpressions.Regex.IsMatch(config.DeviceId, "^[A-Za-z0-9_-]{1,32}$"))
        {
            errors.Add("DeviceId must be 1-32 characters using letters, digits, underscore or hyphen.");
        }

        if (config.PollIntervalMs < 100)
        {
            errors.Add("PollIntervalMs must be at least 100 ms.");
        }

        if (config.TimeoutMs < 100)
        {
            errors.Add("TimeoutMs must be at least 100 ms.");
        }

        var protocol = NormalizeProtocol(config.Protocol);
        switch (protocol)
        {
            case ModbusTcp:
                ValidateModbus(config.ModbusTcp, errors);
                break;
            case OpcUa:
                ValidateOpcUa(config.OpcUa, errors);
                break;
            case SecsGem:
                ValidateSecsGem(config.SecsGem, errors);
                break;
            case Sample:
                if (config.Sample is { } sample)
                {
                    if (double.IsNaN(sample.BaseValue) || double.IsInfinity(sample.BaseValue))
                    {
                        errors.Add("Sample.BaseValue must be a finite number.");
                    }
                    if (double.IsNaN(sample.Amplitude) || double.IsInfinity(sample.Amplitude))
                    {
                        errors.Add("Sample.Amplitude must be a finite number.");
                    }
                    if (!string.IsNullOrWhiteSpace(sample.MetricName) && !System.Text.RegularExpressions.Regex.IsMatch(sample.MetricName, "^[A-Za-z0-9_-]{1,64}$"))
                    {
                        errors.Add("Sample.MetricName must be 1-64 characters using letters, digits, underscore or hyphen.");
                    }
                }
                break;
            default:
                errors.Add($"Unsupported protocol '{config.Protocol}'. Supported protocols: {ModbusTcp}, {OpcUa}, {SecsGem}, {Sample}.");
                break;
        }

        return errors;
    }

    public static string NormalizeProtocol(string? protocol) => (protocol ?? string.Empty).Trim().ToLowerInvariant();

    private static void ValidateModbus(ModbusTcpAdapterOptions? options, List<string> errors)
    {
        if (options == null)
        {
            errors.Add("ModbusTcp options are required for modbus-tcp adapters.");
            return;
        }

        if (string.IsNullOrWhiteSpace(options.Host))
        {
            errors.Add("ModbusTcp.Host is required.");
        }

        if (options.Port is < 1 or > 65535)
        {
            errors.Add("ModbusTcp.Port must be between 1 and 65535.");
        }

        if (!Enum.TryParse<ModbusRegisterType>(options.RegisterType, ignoreCase: true, out _))
        {
            errors.Add("ModbusTcp.RegisterType must be HoldingRegister, InputRegister, Coil or DiscreteInput.");
        }

        if (options.Metrics == null || options.Metrics.Count == 0)
        {
            errors.Add("ModbusTcp.Metrics must contain at least one metric.");
            return;
        }

        var names = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var metric in options.Metrics)
        {
            if (string.IsNullOrWhiteSpace(metric.Name))
            {
                errors.Add("ModbusTcp metric Name is required.");
            }
            else if (!names.Add(metric.Name))
            {
                errors.Add($"Duplicate ModbusTcp metric name '{metric.Name}'.");
            }

            if (!ModbusAddressParser.TryParse(metric.Address, options.RegisterType, out _))
            {
                errors.Add($"Invalid ModbusTcp address '{metric.Address}' for metric '{metric.Name}'.");
            }

            if (!ModbusTcpAdapter.IsSupportedDataType(metric.DataType))
            {
                errors.Add($"Unsupported ModbusTcp DataType '{metric.DataType}' for metric '{metric.Name}'.");
            }
        }
    }

    private static void ValidateOpcUa(OpcUaAdapterOptions? options, List<string> errors)
    {
        if (options == null)
        {
            errors.Add("OpcUa options are required for opc-ua adapters.");
            return;
        }

        if (string.IsNullOrWhiteSpace(options.EndpointUrl) ||
            !Uri.TryCreate(options.EndpointUrl, UriKind.Absolute, out var uri) ||
            !string.Equals(uri.Scheme, "opc.tcp", StringComparison.OrdinalIgnoreCase))
        {
            errors.Add("OpcUa.EndpointUrl must be an absolute opc.tcp:// URL.");
        }

        if (!IsValidOpcUaSecurityMode(options.SecurityMode))
        {
            errors.Add("OpcUa.SecurityMode must be None, Sign or SignAndEncrypt.");
        }
        else if (!string.Equals(options.SecurityMode, "None", StringComparison.OrdinalIgnoreCase) &&
                 (string.IsNullOrWhiteSpace(options.SecurityPolicy) ||
                  string.Equals(options.SecurityPolicy, "None", StringComparison.OrdinalIgnoreCase)))
        {
            errors.Add("OpcUa.SecurityPolicy is required when SecurityMode is not None (for example Basic256Sha256).");
        }

        if (options.Metrics == null || options.Metrics.Count == 0)
        {
            errors.Add("OpcUa.Metrics must contain at least one metric.");
            return;
        }

        var names = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var metric in options.Metrics)
        {
            if (string.IsNullOrWhiteSpace(metric.Name))
            {
                errors.Add("OpcUa metric Name is required.");
            }
            else if (!names.Add(metric.Name))
            {
                errors.Add($"Duplicate OpcUa metric name '{metric.Name}'.");
            }

            if (string.IsNullOrWhiteSpace(metric.NodeId))
            {
                errors.Add($"OpcUa NodeId is required for metric '{metric.Name}'.");
            }
        }
    }

    private static void ValidateSecsGem(SecsGemAdapterOptions? options, List<string> errors)
    {
        if (options == null)
        {
            errors.Add("SecsGem options are required for secs-gem adapters.");
            return;
        }

        if (string.IsNullOrWhiteSpace(options.Host))
        {
            errors.Add("SecsGem.Host is required.");
        }

        if (options.Port is < 1 or > 65535)
        {
            errors.Add("SecsGem.Port must be between 1 and 65535.");
        }

        if (!string.Equals(options.Mode, "Active", StringComparison.OrdinalIgnoreCase) &&
            !string.Equals(options.Mode, "Passive", StringComparison.OrdinalIgnoreCase))
        {
            errors.Add("SecsGem.Mode must be Active or Passive.");
        }

        if (options.Metrics == null || options.Metrics.Count == 0)
        {
            errors.Add("SecsGem.Metrics must contain at least one metric.");
            return;
        }

        var names = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var svids = new HashSet<uint>();
        foreach (var metric in options.Metrics)
        {
            if (string.IsNullOrWhiteSpace(metric.Name))
            {
                errors.Add("SecsGem metric Name is required.");
            }
            else if (!names.Add(metric.Name))
            {
                errors.Add($"Duplicate SecsGem metric name '{metric.Name}'.");
            }

            if (metric.Svid == 0)
            {
                errors.Add($"SecsGem Svid is required for metric '{metric.Name}'.");
            }
            else if (!svids.Add(metric.Svid))
            {
                errors.Add($"Duplicate SecsGem Svid {metric.Svid}.");
            }
        }
    }

    private static bool IsValidOpcUaSecurityMode(string? value)
        => string.Equals(value, "None", StringComparison.OrdinalIgnoreCase) ||
           string.Equals(value, "Sign", StringComparison.OrdinalIgnoreCase) ||
           string.Equals(value, "SignAndEncrypt", StringComparison.OrdinalIgnoreCase);
}
