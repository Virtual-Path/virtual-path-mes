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
