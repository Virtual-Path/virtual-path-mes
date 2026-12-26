using MesDeviceGateway.Config;
using MesDeviceGateway.Protocols;
using Xunit;

namespace MesDeviceGateway.Tests;

public class SampleAdapterTests
{
    [Fact]
    public async Task SampleAdapter_ConnectsPollsAndStreamsDeterministicValues()
    {
        var config = new AdapterConfig
        {
            Id = "sample-1",
            Protocol = "sample",
            DeviceId = "DEV-SAMPLE-1",
            Sample = new SampleAdapterOptions { BaseValue = 30, Amplitude = 2, MetricName = "temperature" }
        };
        Assert.Empty(AdapterConfigValidator.Validate(config));
        var adapter = ProtocolAdapterFactory.Create(config);
        Assert.IsType<SampleAdapter>(adapter);
        Assert.False(adapter.IsConnected);

        await adapter.ConnectAsync(CancellationToken.None);
        Assert.True(adapter.IsConnected);
        var first = await adapter.PollAsync(CancellationToken.None);
        var second = await adapter.PollAsync(CancellationToken.None);

        Assert.Equal("DEV-SAMPLE-1", first.DeviceId);
        Assert.Equal("sample", first.DataType);
        Assert.True(first.Data.ContainsKey("temperature"));
        Assert.NotEqual(first.Data["temperature"], second.Data["temperature"]);
        Assert.InRange(Convert.ToDouble(first.Data["temperature"]), 28d, 32d);

        await adapter.DisposeAsync();
        Assert.False(adapter.IsConnected);
    }

    [Fact]
    public async Task SampleAdapter_RejectsPollBeforeConnect()
    {
        var config = new AdapterConfig { Id = "sample-2", Protocol = "sample", DeviceId = "DEV-SAMPLE-2" };
        var adapter = new SampleAdapter(config);
        await Assert.ThrowsAsync<InvalidOperationException>(() => adapter.PollAsync(CancellationToken.None));
    }
}
