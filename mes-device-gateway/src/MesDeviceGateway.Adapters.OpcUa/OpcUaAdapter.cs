using System.Globalization;
using MesDeviceGateway.Config;
using MesDeviceGateway.Models;
using Opc.Ua;
using Opc.Ua.Client;
using Opc.Ua.Configuration;

namespace MesDeviceGateway.Protocols;

/// <summary>
/// OPC UA client adapter based on the official OPC Foundation .NET Standard client.
/// Reads configured NodeIds with a session and maps them to MES telemetry metrics.
/// </summary>
public sealed class OpcUaAdapter : IDeviceProtocolAdapter
{
    private readonly object _sessionLock = new();
    private Session? _session;

    public OpcUaAdapter(AdapterConfig config)
    {
        Config = config;
    }

    public AdapterConfig Config { get; }

    public bool IsConnected
    {
        get
        {
            lock (_sessionLock)
            {
                return _session?.Connected == true;
            }
        }
    }

    public bool SupportsWrite => true;

    public async Task ConnectAsync(CancellationToken cancellationToken)
    {
        var options = Config.OpcUa
            ?? throw new InvalidOperationException($"Adapter '{Config.Id}' is missing OpcUa options.");
        await DisconnectAsync().ConfigureAwait(false);

        var timeout = Math.Max(100, Config.TimeoutMs);
        var useSecurity = !string.Equals(options.SecurityMode, "None", StringComparison.OrdinalIgnoreCase);
        var endpointDescription = CoreClientUtils.SelectEndpoint(options.EndpointUrl, useSecurity, timeout);
        if (useSecurity)
        {
            endpointDescription.SecurityMode = Enum.Parse<MessageSecurityMode>(options.SecurityMode, ignoreCase: true);
            endpointDescription.SecurityPolicyUri = ResolveSecurityPolicyUri(options.SecurityPolicy);
        }
        else
        {
            endpointDescription.SecurityMode = MessageSecurityMode.None;
            endpointDescription.SecurityPolicyUri = SecurityPolicies.None;
        }

        var endpointConfiguration = EndpointConfiguration.Create();
        endpointConfiguration.OperationTimeout = timeout;
        var endpoint = new ConfiguredEndpoint(null, endpointDescription, endpointConfiguration);

        var appConfig = CreateApplicationConfiguration(options, timeout);
        var app = new ApplicationInstance
        {
            ApplicationName = appConfig.ApplicationName,
            ApplicationType = ApplicationType.Client,
            ApplicationConfiguration = appConfig
        };
        await appConfig.Validate(ApplicationType.Client).ConfigureAwait(false);
        if (useSecurity)
        {
            await app.CheckApplicationInstanceCertificate(silent: true, minimumKeySize: 2048).ConfigureAwait(false);
        }

        var identity = string.IsNullOrWhiteSpace(options.Username)
            ? new UserIdentity()
            : new UserIdentity(options.Username, options.Password);

        var session = await Session.Create(
            appConfig,
            endpoint,
            false,
            string.IsNullOrWhiteSpace(options.ApplicationName) ? "Virtual Path MES Device Gateway" : options.ApplicationName,
            (uint)Math.Max(1000, options.SessionTimeoutMs),
            identity,
            null).ConfigureAwait(false);

        lock (_sessionLock)
        {
            _session = session;
        }
    }

    public Task<DeviceDataMessage> PollAsync(CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        var options = Config.OpcUa
            ?? throw new InvalidOperationException($"Adapter '{Config.Id}' is missing OpcUa options.");
        var session = GetSession();

        var nodesToRead = new ReadValueIdCollection();
        foreach (var metric in options.Metrics)
        {
            NodeId nodeId;
            try
            {
                nodeId = NodeId.Parse(metric.NodeId);
            }
            catch (Exception ex)
            {
                throw new InvalidOperationException(
                    $"Invalid OPC UA NodeId '{metric.NodeId}' for metric '{metric.Name}'.", ex);
            }

            if (NodeId.IsNull(nodeId))
            {
                throw new InvalidOperationException(
                    $"Invalid OPC UA NodeId '{metric.NodeId}' for metric '{metric.Name}'.");
            }

            nodesToRead.Add(new ReadValueId
            {
                NodeId = nodeId,
                AttributeId = Attributes.Value
            });
        }

        session.Read(
            null,
            0,
            TimestampsToReturn.Neither,
            nodesToRead,
            out DataValueCollection results,
            out DiagnosticInfoCollection _);

        if (results == null || results.Count != options.Metrics.Count)
        {
            throw new InvalidOperationException("OPC UA read returned an unexpected number of values.");
        }

        var data = new Dictionary<string, object>();
        for (var i = 0; i < options.Metrics.Count; i++)
        {
            var metric = options.Metrics[i];
            var value = results[i];
            if (StatusCode.IsNotGood(value.StatusCode) || !TryConvertToDouble(value.Value, out var raw))
            {
                continue;
            }

            data[metric.Name] = raw * metric.Scale + metric.Offset;
        }

        if (data.Count == 0)
        {
            throw new InvalidOperationException("OPC UA read returned no good numeric values.");
        }

        return Task.FromResult(new DeviceDataMessage
        {
            DeviceId = Config.DeviceId,
            Timestamp = DateTime.UtcNow,
            DataType = "opc-ua",
            Data = data
        });
    }

    /// <summary>
    /// Writes one OPC UA node. The address is either a configured metric name or a raw NodeId
    /// (<c>ns=2;s=Line1.CNC.Program</c>). The current node value is read first (best effort) to
    /// infer the server-side data type so numeric values are written with the matching built-in
    /// type; <paramref name="DeviceWriteRequest.DataType"/> overrides the inferred type when given.
    /// When <see cref="DeviceWriteRequest.ReadBack"/> is set the node is read again and the value
    /// is returned in <c>ReadbackValue</c>.
    /// </summary>
    public Task<DeviceWriteResult> WriteAsync(DeviceWriteRequest request, CancellationToken cancellationToken)
    {
        cancellationToken.ThrowIfCancellationRequested();
        var options = Config.OpcUa
            ?? throw new InvalidOperationException($"Adapter '{Config.Id}' is missing OpcUa options.");
        if (!TryResolveNodeId(request.Address, options, out var nodeId))
        {
            return Task.FromResult(DeviceWriteResult.Invalid(
                $"Invalid OPC UA NodeId or metric name '{request.Address}'."));
        }

        var session = GetSession();

        object? currentValue = null;
        try
        {
            session.Read(
                null,
                0,
                TimestampsToReturn.Neither,
                new ReadValueIdCollection { new ReadValueId { NodeId = nodeId, AttributeId = Attributes.Value } },
                out DataValueCollection current,
                out DiagnosticInfoCollection _);
            if (current is { Count: > 0 } && StatusCode.IsGood(current[0].StatusCode))
            {
                currentValue = current[0].Value;
            }
        }
        catch
        {
            // Type inference is best effort; explicit dataType / auto conversion below still applies.
        }

        if (!TryConvertWriteValue(request.Value, request.DataType, currentValue, out var converted, out var conversionError))
        {
            return Task.FromResult(DeviceWriteResult.Invalid(conversionError ?? "Invalid OPC UA value."));
        }

        var written = FormatOpcValue(converted) ?? request.Value ?? string.Empty;
        try
        {
            session.Write(
                null,
                new WriteValueCollection
                {
                    new WriteValue
                    {
                        NodeId = nodeId,
                        AttributeId = Attributes.Value,
                        Value = new DataValue(new Variant(converted))
                    }
                },
                out StatusCodeCollection results,
                out DiagnosticInfoCollection _);
            if (results == null || results.Count == 0 || StatusCode.IsBad(results[0]))
            {
                var status = results is { Count: > 0 } ? results[0] : StatusCodes.BadUnexpectedError;
                return Task.FromResult(DeviceWriteResult.Failed(written, null, $"OPC UA write failed: {status}"));
            }
        }
        catch (Exception ex)
        {
            return Task.FromResult(DeviceWriteResult.Failed(written, null, $"OPC UA write failed: {ex.Message}"));
        }

        string? readback = null;
        if (request.ReadBack)
        {
            try
            {
                session.Read(
                    null,
                    0,
                    TimestampsToReturn.Neither,
                    new ReadValueIdCollection { new ReadValueId { NodeId = nodeId, AttributeId = Attributes.Value } },
                    out DataValueCollection back,
                    out DiagnosticInfoCollection _);
                if (back == null || back.Count == 0 || StatusCode.IsNotGood(back[0].StatusCode))
                {
                    return Task.FromResult(DeviceWriteResult.Failed(
                        written, null, "OPC UA read-back failed after write.", "readback_failed"));
                }

                readback = FormatOpcValue(back[0].Value);
            }
            catch (Exception ex)
            {
                return Task.FromResult(DeviceWriteResult.Failed(
                    written, null, $"OPC UA read-back failed after write: {ex.Message}", "readback_failed"));
            }
        }

        return Task.FromResult(DeviceWriteResult.Success(written, readback));
    }

    /// <summary>Resolves a metric name (configured in <c>OpcUa.Metrics</c>) or a raw NodeId string.</summary>
    public static bool TryResolveNodeId(string? address, OpcUaAdapterOptions? options, out NodeId nodeId)
    {
        nodeId = NodeId.Null;
        if (string.IsNullOrWhiteSpace(address))
        {
            return false;
        }

        var text = address.Trim();
        var metric = options?.Metrics?.FirstOrDefault(m =>
            !string.IsNullOrWhiteSpace(m.Name) && string.Equals(m.Name.Trim(), text, StringComparison.OrdinalIgnoreCase));
        var nodeText = metric != null ? metric.NodeId : text;
        try
        {
            nodeId = NodeId.Parse(nodeText);
            return !NodeId.IsNull(nodeId);
        }
        catch
        {
            nodeId = NodeId.Null;
            return false;
        }
    }

    /// <summary>
    /// Converts a textual command value into a CLR value suitable for an OPC UA Variant.
    /// When <paramref name="dataType"/> is blank the type is inferred from the node's current
    /// value, falling back to number → boolean → string auto-detection.
    /// </summary>
    public static bool TryConvertWriteValue(
        string? rawValue,
        string? dataType,
        object? currentValue,
        out object converted,
        out string? error)
    {
        converted = string.Empty;
        error = null;
        var text = rawValue?.Trim();
        if (string.IsNullOrEmpty(text))
        {
            error = "OPC UA value is required.";
            return false;
        }

        var requestedType = (dataType ?? string.Empty).Trim().ToLowerInvariant();
        if (requestedType is "" or "auto")
        {
            requestedType = InferTypeName(currentValue);
        }

        if (requestedType is "" or "auto")
        {
            // No hint at all: try number, then boolean, then string.
            if (double.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out var autoNumber))
            {
                converted = autoNumber;
                return true;
            }

            if (bool.TryParse(text, out var autoBool))
            {
                converted = autoBool;
                return true;
            }

            converted = text;
            return true;
        }

        switch (requestedType)
        {
            case "boolean" or "bool":
                if (bool.TryParse(text, out var boolValue))
                {
                    converted = boolValue;
                    return true;
                }

                if (text == "1" || text == "0")
                {
                    converted = text == "1";
                    return true;
                }

                error = $"Value '{rawValue}' is not a valid Boolean.";
                return false;

            case "string" or "text":
                converted = text;
                return true;

            case "byte":
                return TryConvertInteger(text, byte.MinValue, byte.MaxValue, rawValue, out converted, out error, v => (byte)v);
            case "sbyte":
                return TryConvertInteger(text, sbyte.MinValue, sbyte.MaxValue, rawValue, out converted, out error, v => (sbyte)v);
            case "int16" or "short":
                return TryConvertInteger(text, short.MinValue, short.MaxValue, rawValue, out converted, out error, v => (short)v);
            case "uint16" or "ushort":
                return TryConvertInteger(text, ushort.MinValue, ushort.MaxValue, rawValue, out converted, out error, v => (ushort)v);
            case "int32" or "int":
                return TryConvertInteger(text, int.MinValue, int.MaxValue, rawValue, out converted, out error, v => (int)v);
            case "uint32" or "uint":
                return TryConvertInteger(text, uint.MinValue, uint.MaxValue, rawValue, out converted, out error, v => (uint)v);
            case "int64" or "long":
                if (long.TryParse(text, NumberStyles.Integer, CultureInfo.InvariantCulture, out var longValue))
                {
                    converted = longValue;
                    return true;
                }

                error = $"Value '{rawValue}' is not a valid Int64.";
                return false;

            case "uint64" or "ulong":
                if (ulong.TryParse(text, NumberStyles.Integer, CultureInfo.InvariantCulture, out var ulongValue))
                {
                    converted = ulongValue;
                    return true;
                }

                error = $"Value '{rawValue}' is not a valid UInt64.";
                return false;

            case "float" or "float32" or "single":
                if (float.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out var floatValue) &&
                    !float.IsNaN(floatValue) && !float.IsInfinity(floatValue))
                {
                    converted = floatValue;
                    return true;
                }

                error = $"Value '{rawValue}' is not a valid Float.";
                return false;

            case "double" or "float64":
                if (double.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out var doubleValue) &&
                    !double.IsNaN(doubleValue) && !double.IsInfinity(doubleValue))
                {
                    converted = doubleValue;
                    return true;
                }

                error = $"Value '{rawValue}' is not a valid Double.";
                return false;

            default:
                error = $"Unsupported OPC UA data type '{dataType}'.";
                return false;
        }
    }

    /// <summary>Formats an OPC UA value as invariant text for command acks and read-back values.</summary>
    public static string? FormatOpcValue(object? value)
    {
        switch (value)
        {
            case null:
                return null;
            case bool boolean:
                return boolean ? "true" : "false";
            case string text:
                return text;
            case float single:
                return single.ToString("R", CultureInfo.InvariantCulture);
            case double number:
                return number.ToString("R", CultureInfo.InvariantCulture);
            case IFormattable formattable:
                return formattable.ToString(null, CultureInfo.InvariantCulture);
            default:
                return value.ToString();
        }
    }

    private static bool TryConvertInteger(
        string text,
        long min,
        long max,
        string? rawValue,
        out object converted,
        out string? error,
        Func<long, object> cast)
    {
        converted = string.Empty;
        error = null;
        if (!double.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out var number) ||
            double.IsNaN(number) || double.IsInfinity(number))
        {
            error = $"Value '{rawValue}' is not a valid integer.";
            return false;
        }

        var rounded = Math.Round(number, MidpointRounding.AwayFromZero);
        if (rounded < min || rounded > max)
        {
            error = $"Value '{rawValue}' is out of range ({min}..{max}).";
            return false;
        }

        converted = cast((long)rounded);
        return true;
    }

    private static string InferTypeName(object? currentValue)
    {
        return currentValue switch
        {
            bool => "boolean",
            sbyte => "sbyte",
            byte => "byte",
            short => "int16",
            ushort => "uint16",
            int => "int32",
            uint => "uint32",
            long => "int64",
            ulong => "uint64",
            float => "float",
            double => "double",
            string => "string",
            _ => string.Empty
        };
    }

    public Task DisconnectAsync()
    {
        Session? session;
        lock (_sessionLock)
        {
            session = _session;
            _session = null;
        }

        if (session == null)
        {
            return Task.CompletedTask;
        }

        try
        {
            session.Close();
        }
        catch
        {
            // ignore close errors; the host will recreate the session
        }
        finally
        {
            session.Dispose();
        }

        return Task.CompletedTask;
    }

    public async ValueTask DisposeAsync()
    {
        await DisconnectAsync().ConfigureAwait(false);
    }

    public static bool TryConvertToDouble(object? value, out double result)
    {
        switch (value)
        {
            case null:
                result = 0;
                return false;
            case bool boolean:
                result = boolean ? 1d : 0d;
                return true;
            case byte or sbyte or short or ushort or int or uint or long or ulong or float or double or decimal:
                result = Convert.ToDouble(value, CultureInfo.InvariantCulture);
                return true;
            case string text when double.TryParse(text, NumberStyles.Float, CultureInfo.InvariantCulture, out var parsed):
                result = parsed;
                return true;
            default:
                result = 0;
                return false;
        }
    }

    private Session GetSession()
    {
        lock (_sessionLock)
        {
            if (_session?.Connected != true)
            {
                throw new InvalidOperationException("OPC UA session is not connected.");
            }

            return _session;
        }
    }

    private static string ResolveSecurityPolicyUri(string? policy)
    {
        if (string.IsNullOrWhiteSpace(policy) || string.Equals(policy, "None", StringComparison.OrdinalIgnoreCase))
        {
            return SecurityPolicies.None;
        }

        if (policy.StartsWith("http", StringComparison.OrdinalIgnoreCase))
        {
            return policy;
        }

        return policy.ToLowerInvariant() switch
        {
            "basic128rsa15" => "http://opcfoundation.org/UA/SecurityPolicy#Basic128Rsa15",
            "basic256" => "http://opcfoundation.org/UA/SecurityPolicy#Basic256",
            "basic256sha256" => "http://opcfoundation.org/UA/SecurityPolicy#Basic256Sha256",
            "aes128_sha256_rsa15" => "http://opcfoundation.org/UA/SecurityPolicy#Aes128_Sha256_RsaOaep",
            "aes256_sha256_rsapss" => "http://opcfoundation.org/UA/SecurityPolicy#Aes256_Sha256_RsaPss",
            _ => policy
        };
    }

    private static ApplicationConfiguration CreateApplicationConfiguration(OpcUaAdapterOptions options, int timeoutMs)
    {
        var pkiRoot = Path.Combine(Path.GetTempPath(), "virtual-path-mes", "device-gateway", "pki");
        foreach (var subDirectory in new[] { "own", "issuer", "trusted", "rejected" })
        {
            Directory.CreateDirectory(Path.Combine(pkiRoot, subDirectory));
        }

        return new ApplicationConfiguration
        {
            ApplicationName = string.IsNullOrWhiteSpace(options.ApplicationName)
                ? "Virtual Path MES Device Gateway"
                : options.ApplicationName,
            ApplicationUri = $"urn:{Utils.GetHostName()}:VirtualPathMES:DeviceGateway",
            ApplicationType = ApplicationType.Client,
            SecurityConfiguration = new SecurityConfiguration
            {
                ApplicationCertificate = new CertificateIdentifier
                {
                    StoreType = CertificateStoreType.Directory,
                    StorePath = Path.Combine(pkiRoot, "own"),
                    SubjectName = "CN=Virtual Path MES Device Gateway"
                },
                TrustedIssuerCertificates = new CertificateTrustList
                {
                    StoreType = CertificateStoreType.Directory,
                    StorePath = Path.Combine(pkiRoot, "issuer")
                },
                TrustedPeerCertificates = new CertificateTrustList
                {
                    StoreType = CertificateStoreType.Directory,
                    StorePath = Path.Combine(pkiRoot, "trusted")
                },
                RejectedCertificateStore = new CertificateTrustList
                {
                    StoreType = CertificateStoreType.Directory,
                    StorePath = Path.Combine(pkiRoot, "rejected")
                },
                AutoAcceptUntrustedCertificates = true,
                AddAppCertToTrustedStore = true,
                MinimumCertificateKeySize = 2048
            },
            TransportConfigurations = new TransportConfigurationCollection(),
            TransportQuotas = new TransportQuotas
            {
                OperationTimeout = timeoutMs
            },
            ClientConfiguration = new ClientConfiguration
            {
                DefaultSessionTimeout = Math.Max(1000, options.SessionTimeoutMs)
            },
            TraceConfiguration = new TraceConfiguration()
        };
    }
}
