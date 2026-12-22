using MesDeviceGateway.Config;
using MesDeviceGateway.Protocols;
using MesDeviceProtocols;
using Xunit;

namespace MesDeviceGateway.Tests;

public class SecsGemTests
{
    [Fact]
    public void SecsItem_RoundTripsListAndPrimitiveValues()
    {
        var item = SecsItem.List(
            SecsItem.U2(1001),
            SecsItem.Ascii("RUN"),
            SecsItem.Boolean(true),
            SecsItem.F4(12.5f));

        var encoded = item.Encode();
        var decoded = SecsItem.Decode(encoded);

        Assert.Equal(SecsFormat.List, decoded.Format);
        Assert.NotNull(decoded.Items);
        Assert.Equal(4, decoded.Items!.Count);
        Assert.Equal(1001d, decoded.Items[0].ToDouble());
        Assert.Equal("RUN", decoded.Items[1].Value);
        Assert.Equal(1d, decoded.Items[2].ToDouble());
        Assert.Equal(12.5d, decoded.Items[3].ToDouble(), 3);
    }

    [Fact]
    public void SecsItem_EncodesKnownU2ListBytes()
    {
        var item = SecsItem.List(SecsItem.U2(1001));
        Assert.Equal(new byte[] { 0x01, 0x01, 0xA9, 0x01, 0x03, 0xE9 }, item.Encode());
    }

    [Fact]
    public async Task Adapter_PollsStatusVariablesThroughS1F3S1F4()
    {
        await using var server = new FakeHsmsServer(svids =>
        {
            Assert.Equal(new uint[] { 1001, 1002, 1003, 1004 }, svids);
            return new double[] { 456, 1200, 150, 500 };
        });

        var config = new AdapterConfig
        {
            Id = "secs-test",
            Protocol = "secs-gem",
            DeviceId = "DEV-SECS-TEST",
            TimeoutMs = 3000,
            SecsGem = new SecsGemAdapterOptions
            {
                Host = "127.0.0.1",
                Port = server.Port,
                SessionId = 0,
                Mode = "Active",
                T5Ms = 3000,
                Metrics = new List<SecsGemMetricOptions>
                {
                    new() { Name = "temperature", Svid = 1001, Scale = 0.1 },
                    new() { Name = "speed", Svid = 1002 },
                    new() { Name = "pressure", Svid = 1003, Scale = 0.01 },
                    new() { Name = "power", Svid = 1004, Scale = 0.1 }
                }
            }
        };

        Assert.Empty(AdapterConfigValidator.Validate(config));
        await using var adapter = new SecsGemAdapter(config);
        await adapter.ConnectAsync(CancellationToken.None);
        var message = await adapter.PollAsync(CancellationToken.None);

        Assert.Equal("DEV-SECS-TEST", message.DeviceId);
        Assert.Equal("secs-gem", message.DataType);
        Assert.Equal(45.6, Convert.ToDouble(message.Data["temperature"]), 3);
        Assert.Equal(1200d, Convert.ToDouble(message.Data["speed"]), 3);
        Assert.Equal(1.5, Convert.ToDouble(message.Data["pressure"]), 3);
        Assert.Equal(50d, Convert.ToDouble(message.Data["power"]), 3);
    }
}
