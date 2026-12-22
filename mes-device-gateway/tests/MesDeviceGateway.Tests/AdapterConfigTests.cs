using MesDeviceGateway.Config;
using MesDeviceGateway.Protocols;
using MesDeviceGateway.Services;
using Xunit;

namespace MesDeviceGateway.Tests;

public class AdapterConfigTests
{
    public static IEnumerable<object[]> TemplateFiles()
    {
        var directory = Path.Combine(AppContext.BaseDirectory, "templates");
        foreach (var file in Directory.GetFiles(directory, "*.json").OrderBy(f => f))
        {
            yield return new object[] { Path.GetFileName(file) };
        }
    }

    [Theory]
    [MemberData(nameof(TemplateFiles))]
    public void Templates_AreValidAndDisabledByDefault(string fileName)
    {
        var path = Path.Combine(AppContext.BaseDirectory, "templates", fileName);
        var adapters = AdapterConfigLoader.LoadFile(path);

        Assert.NotEmpty(adapters);
        var ids = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var adapter in adapters)
        {
            Assert.False(adapter.Enabled, $"{fileName}: template adapters must be disabled by default");
            Assert.True(ids.Add(adapter.Id), $"{fileName}: duplicate adapter id {adapter.Id}");
            Assert.Empty(AdapterConfigValidator.Validate(adapter));
        }
    }

    [Fact]
    public void LocalSimulatorTemplate_CoversModbusAndSecsGem()
    {
        var path = Path.Combine(AppContext.BaseDirectory, "templates", "local-wpf-simulator.json");
        var adapters = AdapterConfigLoader.LoadFile(path);
        Assert.Contains(adapters, adapter => adapter.Protocol == "modbus-tcp");
        Assert.Contains(adapters, adapter => adapter.Protocol == "secs-gem");
    }

    [Fact]
    public void Loader_AcceptsObjectWithAdaptersArray()
    {
        const string json = """
        {
          "Adapters": [
            {
              "Id": "mb",
              "Protocol": "modbus-tcp",
              "DeviceId": "DEV-1",
              "ModbusTcp": {
                "Host": "127.0.0.1",
                "Metrics": [{ "Name": "temperature", "Address": "40001" }]
              }
            }
          ]
        }
        """;

        var adapters = AdapterConfigLoader.Parse(json);
        Assert.Single(adapters);
        Assert.Empty(AdapterConfigValidator.Validate(adapters[0]));
    }

    [Fact]
    public void Validator_ReportsProtocolSpecificErrors()
    {
        var config = new AdapterConfig
        {
            Id = "bad-opcua",
            Protocol = "opc-ua",
            DeviceId = "invalid device id",
            PollIntervalMs = 10,
            OpcUa = new OpcUaAdapterOptions
            {
                EndpointUrl = "http://not-opcua",
                Metrics = new List<OpcUaMetricOptions>()
            }
        };

        var errors = AdapterConfigValidator.Validate(config);
        Assert.Contains(errors, error => error.Contains("DeviceId", StringComparison.Ordinal));
        Assert.Contains(errors, error => error.Contains("EndpointUrl", StringComparison.Ordinal));
        Assert.Contains(errors, error => error.Contains("Metrics", StringComparison.Ordinal));
        Assert.Contains(errors, error => error.Contains("PollIntervalMs", StringComparison.Ordinal));

        var secureConfig = new AdapterConfig
        {
            Id = "secure-opcua",
            Protocol = "opc-ua",
            DeviceId = "DEV-SECURE",
            OpcUa = new OpcUaAdapterOptions
            {
                EndpointUrl = "opc.tcp://127.0.0.1:4840",
                SecurityMode = "SignAndEncrypt",
                SecurityPolicy = "None",
                Metrics = new List<OpcUaMetricOptions>
                {
                    new() { Name = "temperature", NodeId = "ns=2;s=Temperature" }
                }
            }
        };
        Assert.Contains(
            AdapterConfigValidator.Validate(secureConfig),
            error => error.Contains("SecurityPolicy", StringComparison.Ordinal));
    }

    [Fact]
    public void OpcUaValueConverter_HandlesNumericBooleanAndString()
    {
        Assert.True(OpcUaAdapter.TryConvertToDouble(42, out var i));
        Assert.Equal(42d, i);
        Assert.True(OpcUaAdapter.TryConvertToDouble(true, out var b));
        Assert.Equal(1d, b);
        Assert.True(OpcUaAdapter.TryConvertToDouble("12.5", out var s));
        Assert.Equal(12.5d, s);
        Assert.False(OpcUaAdapter.TryConvertToDouble("not-a-number", out _));
        Assert.False(OpcUaAdapter.TryConvertToDouble(null, out _));
    }

    [Fact]
    public void StatusRegistry_TracksPollSuccessAndFailure()
    {
        var registry = new AdapterStatusRegistry();
        registry.Register(new AdapterConfig { Id = "a1", Protocol = "modbus-tcp", DeviceId = "DEV-1" });
        registry.MarkConnected("a1");
        registry.MarkPollSuccess("a1");
        registry.MarkFailure("a1", "timeout");

        var status = Assert.Single(registry.Snapshot());
        Assert.Equal("a1", status.Id);
        Assert.False(status.Connected);
        Assert.Equal(1, status.SuccessCount);
        Assert.Equal(1, status.FailureCount);
        Assert.Equal("timeout", status.LastError);
    }
}
