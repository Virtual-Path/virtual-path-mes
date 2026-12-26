using System.Text.Json;
using MesDeviceGateway.Config;
using MesDeviceGateway.Models;
using MesDeviceGateway.Protocols;
using MesDeviceGateway.Services;
using Microsoft.Extensions.Logging.Abstractions;
using Xunit;

namespace MesDeviceGateway.Tests;

/// <summary>In-memory adapter used to exercise command routing without touching any network.</summary>
internal sealed class InMemoryWritableAdapter : IDeviceProtocolAdapter
{
    private readonly AdapterConfig _config;

    public InMemoryWritableAdapter(AdapterConfig config, bool supportsWrite = true)
    {
        _config = config;
        SupportsWrite = supportsWrite;
    }

    public AdapterConfig Config => _config;

    public bool IsConnected { get; private set; }

    public bool SupportsWrite { get; }

    public int ConnectCount { get; private set; }

    public int WriteCount { get; private set; }

    public bool Disposed { get; private set; }

    public List<DeviceWriteRequest> Requests { get; } = new();

    public Func<DeviceWriteRequest, DeviceWriteResult>? Behavior { get; set; }

    public Func<CancellationToken, Task>? ConnectBehavior { get; set; }

    public Dictionary<string, string> Values { get; } = new(StringComparer.OrdinalIgnoreCase);

    public async Task ConnectAsync(CancellationToken cancellationToken)
    {
        ConnectCount++;
        if (ConnectBehavior != null)
        {
            await ConnectBehavior(cancellationToken).ConfigureAwait(false);
        }

        IsConnected = true;
    }

    public Task<DeviceDataMessage> PollAsync(CancellationToken cancellationToken)
        => Task.FromResult(new DeviceDataMessage { DeviceId = _config.DeviceId, DataType = "fake" });

    public Task<DeviceWriteResult> WriteAsync(DeviceWriteRequest request, CancellationToken cancellationToken)
    {
        WriteCount++;
        Requests.Add(request);
        var result = Behavior != null
            ? Behavior(request)
            : DeviceWriteResult.Success(request.Value, request.ReadBack ? request.Value : null);
        if (result.Acked)
        {
            Values[request.Address] = result.Value ?? request.Value;
        }

        return Task.FromResult(result);
    }

    public ValueTask DisposeAsync()
    {
        IsConnected = false;
        Disposed = true;
        return ValueTask.CompletedTask;
    }
}

public class CommandTests
{
    private static AdapterConfig ModbusConfig(string deviceId = "DEV-MB-01", string id = "plc-1") => new()
    {
        Id = id,
        Protocol = "modbus-tcp",
        DeviceId = deviceId,
        TimeoutMs = 2000,
        ModbusTcp = new ModbusTcpAdapterOptions
        {
            Host = "127.0.0.1",
            Port = 502,
            UnitId = 1,
            Metrics = new List<ModbusMetricOptions> { new() { Name = "cycle", Address = "40001", DataType = "UInt16" } }
        }
    };

    private static AdapterConfig OpcUaConfig(string deviceId = "DEV-OPC-01") => new()
    {
        Id = "opc-1",
        Protocol = "opc-ua",
        DeviceId = deviceId,
        OpcUa = new OpcUaAdapterOptions
        {
            EndpointUrl = "opc.tcp://127.0.0.1:4840",
            Metrics = new List<OpcUaMetricOptions> { new() { Name = "speed", NodeId = "ns=2;s=Line1.Speed" } }
        }
    };

    private static AdapterConfig SecsConfig(string deviceId = "DEV-SECS-01") => new()
    {
        Id = "secs-1",
        Protocol = "secs-gem",
        DeviceId = deviceId,
        SecsGem = new SecsGemAdapterOptions
        {
            Host = "127.0.0.1",
            Port = 5001,
            Metrics = new List<SecsGemMetricOptions> { new() { Name = "temp", Svid = 1001 } }
        }
    };

    private static AdapterConfig SampleConfig(string deviceId = "DEV-SAMPLE-01") => new()
    {
        Id = "sample-1",
        Protocol = "sample",
        DeviceId = deviceId
    };

    private sealed class Harness
    {
        public GatewayConfig Config { get; } = new();
        public ActiveAdapterRegistry Active { get; } = new();
        public List<InMemoryWritableAdapter> Created { get; } = new();
        public List<AdapterConfig> FactoryCalls { get; } = new();
        public DeviceCommandService Service { get; }
        public Func<AdapterConfig, IDeviceProtocolAdapter> Factory { get; }

        public Harness(int cacheCapacity = 16, Func<AdapterConfig, IDeviceProtocolAdapter>? realFactoryFor = null)
        {
            Config.Adapters = new List<AdapterConfig>
            {
                ModbusConfig(), OpcUaConfig(), SecsConfig(), SampleConfig()
            };
            Factory = config =>
            {
                FactoryCalls.Add(config);
                if (config.Protocol is "secs-gem" or "sample")
                {
                    // real read-only adapters: the service must reject them before connecting
                    return ProtocolAdapterFactory.Create(config);
                }

                var fake = new InMemoryWritableAdapter(config);
                Created.Add(fake);
                return fake;
            };
            Service = new DeviceCommandService(Config, Active, NullLogger<DeviceCommandService>.Instance,
                Factory, new IdempotencyCache(cacheCapacity));
        }
    }

    private static DeviceCommandRequest Req(
        string key,
        string deviceId,
        string address,
        string value,
        string? dataType = "UInt16",
        bool? readBack = null)
    {
        return new DeviceCommandRequest
        {
            IdempotencyKey = key,
            DeviceId = deviceId,
            Address = address,
            DataType = dataType,
            Value = JsonSerializer.SerializeToElement(value),
            ReadBack = readBack
        };
    }

    /* ==================== DeviceCommandService ==================== */

    [Fact]
    public async Task Execute_WritesThroughTransientAdapterAndReturnsAck()
    {
        var harness = new Harness();

        var result = await harness.Service.ExecuteAsync(
            Req("key-1", "DEV-MB-01", "holding:40001", "50"), CancellationToken.None);

        Assert.Equal(200, result.StatusCode);
        Assert.True(result.Body.Accepted);
        Assert.True(result.Body.Acked);
        Assert.Equal("50", result.Body.Value);
        Assert.Equal("50", result.Body.ReadbackValue);
        Assert.Null(result.Body.Error);

        var adapter = Assert.Single(harness.Created);
        Assert.Equal(1, adapter.ConnectCount);
        Assert.Equal(1, adapter.WriteCount);
        Assert.True(adapter.Disposed);
        var write = Assert.Single(adapter.Requests);
        Assert.Equal("holding:40001", write.Address);
        Assert.Equal("UInt16", write.DataType);
        Assert.Equal("50", write.Value);
        Assert.True(write.ReadBack);
        Assert.Equal(1, harness.Service.CachedCommandCount);
    }

    [Fact]
    public async Task Execute_ReusesLivePollingAdapterFromRegistryWithoutDisposingIt()
    {
        var harness = new Harness();
        var config = harness.Config.Adapters[0];
        var live = new InMemoryWritableAdapter(config);
        await live.ConnectAsync(CancellationToken.None);
        harness.Active.Register(config.DeviceId, live);

        var result = await harness.Service.ExecuteAsync(
            Req("key-live", "DEV-MB-01", "holding:40001", "77"), CancellationToken.None);

        Assert.Equal(200, result.StatusCode);
        Assert.True(result.Body.Acked);
        Assert.Equal(1, live.WriteCount);
        Assert.False(live.Disposed);
        Assert.Empty(harness.Created);
        Assert.Empty(harness.FactoryCalls);
    }

    [Fact]
    public async Task Execute_IgnoresDisconnectedActiveAdapterAndOpensTransientConnection()
    {
        var harness = new Harness();
        var config = harness.Config.Adapters[0];
        var stale = new InMemoryWritableAdapter(config);
        harness.Active.Register(config.DeviceId, stale); // never connected

        var result = await harness.Service.ExecuteAsync(
            Req("key-stale", "DEV-MB-01", "holding:40001", "5"), CancellationToken.None);

        Assert.Equal(200, result.StatusCode);
        Assert.Equal(0, stale.WriteCount);
        var transient = Assert.Single(harness.Created);
        Assert.Equal(1, transient.WriteCount);
        Assert.True(transient.Disposed);
    }

    [Fact]
    public async Task Execute_ReplaysCachedAckForSameIdempotencyKeyWithoutWritingAgain()
    {
        var harness = new Harness();
        var request = Req("key-dup", "DEV-MB-01", "holding:40001", "50");

        var first = await harness.Service.ExecuteAsync(request, CancellationToken.None);
        var second = await harness.Service.ExecuteAsync(request, CancellationToken.None);

        Assert.Equal(200, first.StatusCode);
        Assert.Equal(200, second.StatusCode);
        Assert.Equal(first.Body, second.Body);
        Assert.Equal(1, harness.Created.Count);
        Assert.Equal(1, harness.Created[0].WriteCount);
        Assert.Equal(1, harness.Service.CachedCommandCount);
    }

    [Fact]
    public async Task Execute_DifferentKeysWriteEachTime()
    {
        var harness = new Harness();
        await harness.Service.ExecuteAsync(Req("k1", "DEV-MB-01", "holding:40001", "50"), CancellationToken.None);
        await harness.Service.ExecuteAsync(Req("k2", "DEV-MB-01", "holding:40001", "60"), CancellationToken.None);
        Assert.Equal(2, harness.Created.Count);
        Assert.All(harness.Created, adapter => Assert.Equal(1, adapter.WriteCount));
    }

    [Fact]
    public async Task Execute_ValidatesRequiredFieldsWithoutCaching()
    {
        var harness = new Harness();

        var nullBody = await harness.Service.ExecuteAsync(null, CancellationToken.None);
        Assert.Equal(400, nullBody.StatusCode);
        Assert.Contains("request body", nullBody.Body.Error);
        Assert.False(nullBody.Body.Accepted);

        var cases = new (DeviceCommandRequest Request, string Field)[]
        {
            (new DeviceCommandRequest { DeviceId = "DEV-MB-01", Address = "holding:40001", Value = JsonSerializer.SerializeToElement("1") }, "idempotencyKey"),
            (new DeviceCommandRequest { IdempotencyKey = "k", DeviceId = " ", Address = "holding:40001", Value = JsonSerializer.SerializeToElement("1") }, "deviceId"),
            (new DeviceCommandRequest { IdempotencyKey = "k", DeviceId = "DEV-MB-01", Address = "", Value = JsonSerializer.SerializeToElement("1") }, "address"),
            (new DeviceCommandRequest { IdempotencyKey = "k", DeviceId = "DEV-MB-01", Address = "holding:40001", Value = JsonSerializer.SerializeToElement("  ") }, "value"),
            (new DeviceCommandRequest { IdempotencyKey = "k", DeviceId = "DEV-MB-01", Address = "holding:40001" }, "value"),
            (new DeviceCommandRequest { IdempotencyKey = new string('k', 161), DeviceId = "DEV-MB-01", Address = "holding:40001", Value = JsonSerializer.SerializeToElement("1") }, "idempotencyKey"),
        };

        foreach (var (request, field) in cases)
        {
            var result = await harness.Service.ExecuteAsync(request, CancellationToken.None);
            Assert.Equal(400, result.StatusCode);
            Assert.False(result.Body.Accepted);
            Assert.False(result.Body.Acked);
            Assert.Contains(field, result.Body.Error!);
        }

        Assert.Equal(0, harness.Service.CachedCommandCount);
        Assert.Empty(harness.FactoryCalls);
    }

    [Fact]
    public async Task Execute_AcceptsNumericJsonValueAndDefaultsDataType()
    {
        var harness = new Harness();
        var request = new DeviceCommandRequest
        {
            IdempotencyKey = "key-num",
            DeviceId = "DEV-MB-01",
            Address = "holding:40001",
            DataType = null,
            Value = JsonSerializer.SerializeToElement(617)
        };

        var result = await harness.Service.ExecuteAsync(request, CancellationToken.None);

        Assert.Equal(200, result.StatusCode);
        var write = Assert.Single(harness.Created[0].Requests);
        Assert.Equal("617", write.Value);
        Assert.Equal("UInt16", write.DataType); // blank dataType defaults to UInt16
    }

    [Fact]
    public async Task Execute_UnknownDeviceReturns404AndIsNotCached()
    {
        var harness = new Harness();
        var result = await harness.Service.ExecuteAsync(
            Req("key-404", "DEV-UNKNOWN", "holding:40001", "1"), CancellationToken.None);

        Assert.Equal(404, result.StatusCode);
        Assert.False(result.Body.Accepted);
        Assert.Contains("unknown device", result.Body.Error);
        Assert.Contains("DEV-UNKNOWN", result.Body.Error);
        Assert.Equal(0, harness.Service.CachedCommandCount);
        Assert.Empty(harness.FactoryCalls);
    }

    [Fact]
    public async Task Execute_ResolvesDeviceIdAndAdapterIdCaseInsensitively()
    {
        var harness = new Harness();
        Assert.NotNull(harness.Service.ResolveAdapterConfig("dev-mb-01"));
        Assert.NotNull(harness.Service.ResolveAdapterConfig("PLC-1"));
        Assert.Null(harness.Service.ResolveAdapterConfig("nope"));
        Assert.Null(harness.Service.ResolveAdapterConfig(null));

        var result = await harness.Service.ExecuteAsync(
            Req("key-alias", "plc-1", "holding:40001", "9"), CancellationToken.None);
        Assert.Equal(200, result.StatusCode);
        Assert.Equal("DEV-MB-01", harness.Created[0].Config.DeviceId);
    }

    [Fact]
    public async Task Execute_UnsupportedProtocolReturns422AndCachesWithoutConnecting()
    {
        var harness = new Harness();

        var secs = await harness.Service.ExecuteAsync(
            Req("key-secs", "DEV-SECS-01", "svid:1001", "5"), CancellationToken.None);
        Assert.Equal(422, secs.StatusCode);
        Assert.False(secs.Body.Accepted);
        Assert.False(secs.Body.Acked);
        Assert.Contains("unsupported", secs.Body.Error);
        Assert.Contains("secs-gem", secs.Body.Error);

        // cached: same key replays the 422 without creating another adapter
        var replay = await harness.Service.ExecuteAsync(
            Req("key-secs", "DEV-SECS-01", "svid:1001", "5"), CancellationToken.None);
        Assert.Equal(422, replay.StatusCode);
        Assert.Equal(secs.Body, replay.Body);
        Assert.Single(harness.FactoryCalls);
        Assert.Empty(harness.Created);

        // a read-only custom adapter is rejected the same way
        var readOnly = new InMemoryWritableAdapter(harness.Config.Adapters[3], supportsWrite: false);
        await readOnly.ConnectAsync(CancellationToken.None);
        harness.Active.Register("DEV-SAMPLE-01", readOnly);
        var sample = await harness.Service.ExecuteAsync(
            Req("key-sample", "DEV-SAMPLE-01", "holding:1", "1"), CancellationToken.None);
        Assert.Equal(422, sample.StatusCode);
        Assert.Contains("unsupported", sample.Body.Error);
        Assert.Equal(0, readOnly.WriteCount);
    }

    [Fact]
    public async Task Execute_DeviceWriteFailureReturns502AndReplaysCachedFailure()
    {
        var harness = new Harness();
        var adapter = new InMemoryWritableAdapter(harness.Config.Adapters[0])
        {
            Behavior = request => DeviceWriteResult.Failed(request.Value, null, "device busy")
        };
        await adapter.ConnectAsync(CancellationToken.None);
        harness.Active.Register("DEV-MB-01", adapter);

        var request = Req("key-fail", "DEV-MB-01", "holding:40001", "50");
        var first = await harness.Service.ExecuteAsync(request, CancellationToken.None);
        var second = await harness.Service.ExecuteAsync(request, CancellationToken.None);

        Assert.Equal(502, first.StatusCode);
        Assert.True(first.Body.Accepted);
        Assert.False(first.Body.Acked);
        Assert.Equal("50", first.Body.Value);
        Assert.Equal("device busy", first.Body.Error);
        Assert.Equal(first.StatusCode, second.StatusCode);
        Assert.Equal(first.Body, second.Body);
        Assert.Equal(1, adapter.WriteCount);
    }

    [Fact]
    public async Task Execute_AdapterWriteExceptionAndInvalidPointAreMapped()
    {
        var harness = new Harness();
        var adapter = new InMemoryWritableAdapter(harness.Config.Adapters[0])
        {
            Behavior = request => request.Address == "holding:bad"
                ? DeviceWriteResult.Invalid("Invalid Modbus address 'holding:bad'.")
                : throw new InvalidOperationException("wire broke")
        };
        await adapter.ConnectAsync(CancellationToken.None);
        harness.Active.Register("DEV-MB-01", adapter);

        var invalid = await harness.Service.ExecuteAsync(
            Req("key-invalid", "DEV-MB-01", "holding:bad", "1"), CancellationToken.None);
        Assert.Equal(400, invalid.StatusCode);
        Assert.False(invalid.Body.Accepted);
        Assert.Contains("Invalid Modbus address", invalid.Body.Error);

        var thrown = await harness.Service.ExecuteAsync(
            Req("key-throw", "DEV-MB-01", "holding:40001", "1"), CancellationToken.None);
        Assert.Equal(502, thrown.StatusCode);
        Assert.True(thrown.Body.Accepted);
        Assert.False(thrown.Body.Acked);
        Assert.Contains("wire broke", thrown.Body.Error);
    }

    [Fact]
    public async Task Execute_TransientConnectFailureReturns502AndDisposesAdapter()
    {
        var harness = new Harness();
        var adapter = new InMemoryWritableAdapter(harness.Config.Adapters[0])
        {
            ConnectBehavior = _ => throw new TimeoutException("connect timed out")
        };
        harness.Active.Register("DEV-OPC-01", adapter); // disconnected -> transient path uses a new adapter
        harness.Created.Add(adapter);
        var service = new DeviceCommandService(harness.Config, new ActiveAdapterRegistry(),
            NullLogger<DeviceCommandService>.Instance, _ => adapter, new IdempotencyCache());

        var result = await service.ExecuteAsync(Req("key-conn", "DEV-OPC-01", "speed", "5", "Double"), CancellationToken.None);

        Assert.Equal(502, result.StatusCode);
        Assert.False(result.Body.Accepted);
        Assert.False(result.Body.Acked);
        Assert.Contains("connect timed out", result.Body.Error);
        Assert.True(adapter.Disposed);
        Assert.Equal(0, adapter.WriteCount);
        Assert.Equal(1, service.CachedCommandCount);
    }

    [Fact]
    public async Task Execute_ReadBackFalseIsForwardedAndYieldsNoReadback()
    {
        var harness = new Harness();
        var result = await harness.Service.ExecuteAsync(
            Req("key-noread", "DEV-MB-01", "holding:40001", "50", readBack: false), CancellationToken.None);

        Assert.Equal(200, result.StatusCode);
        Assert.True(result.Body.Acked);
        Assert.Equal("50", result.Body.Value);
        Assert.Null(result.Body.ReadbackValue);
        Assert.False(harness.Created[0].Requests[0].ReadBack);
    }

    [Fact]
    public void Request_ValueTextAndReadBackDefaultsHandleEveryJsonShape()
    {
        static DeviceCommandRequest Parse(string json) =>
            JsonSerializer.Deserialize<DeviceCommandRequest>(json, new JsonSerializerOptions(JsonSerializerDefaults.Web))!;

        Assert.Equal("50", Parse("{\"value\":\"50\"}").ValueText);
        Assert.Equal("12.5", Parse("{\"value\":12.5}").ValueText);
        Assert.Equal("true", Parse("{\"value\":true}").ValueText);
        Assert.Equal("false", Parse("{\"value\":false}").ValueText);
        Assert.Null(Parse("{}").ValueText);
        Assert.Null(Parse("{\"value\":{\"a\":1}}").ValueText);
        Assert.True(Parse("{}").ReadBackRequested);
        Assert.False(Parse("{\"readBack\":false}").ReadBackRequested);
        Assert.True(Parse("{\"readBack\":true}").ReadBackRequested);
    }

    /* ==================== IdempotencyCache ==================== */

    [Fact]
    public void IdempotencyCache_IsBoundedAndEvictsOldestEntry()
    {
        var cache = new IdempotencyCache(capacity: 2);
        cache.Set("a", DeviceCommandResponse.Ok("1", "1"));
        cache.Set("b", DeviceCommandResponse.Ok("2", "2"));
        cache.Set("c", DeviceCommandResponse.Ok("3", "3"));

        Assert.Equal(2, cache.Count);
        Assert.False(cache.TryGet("a", out _));
        Assert.True(cache.TryGet("b", out var b));
        Assert.Equal("2", b.Value);
        Assert.True(cache.TryGet("c", out _));

        // overwriting an existing key refreshes it without growing the cache
        cache.Set("b", DeviceCommandResponse.Ok("22", "22"));
        cache.Set("d", DeviceCommandResponse.Ok("4", "4"));
        Assert.Equal(2, cache.Count);
        Assert.True(cache.TryGet("b", out var refreshed));
        Assert.Equal("22", refreshed.Value);
        Assert.False(cache.TryGet("c", out _));
    }

    [Fact]
    public void IdempotencyCache_ExpiresEntriesAfterTtl()
    {
        var now = new DateTimeOffset(2026, 1, 1, 0, 0, 0, TimeSpan.Zero);
        var cache = new IdempotencyCache(capacity: 8, ttl: TimeSpan.FromMinutes(1), clock: () => now);
        cache.Set("a", DeviceCommandResponse.Ok("1", "1"));
        now = now.AddSeconds(59);
        Assert.True(cache.TryGet("a", out _));
        now = now.AddSeconds(2);
        Assert.False(cache.TryGet("a", out _));
        Assert.Equal(0, cache.Count);
        Assert.Throws<ArgumentOutOfRangeException>(() => new IdempotencyCache(capacity: 0));
    }

    [Fact]
    public async Task Execute_CacheCapacityEvictsOldKeysSoTheyExecuteAgain()
    {
        var harness = new Harness(cacheCapacity: 2);
        var request = Req("key-old", "DEV-MB-01", "holding:40001", "1");
        await harness.Service.ExecuteAsync(request, CancellationToken.None);
        await harness.Service.ExecuteAsync(Req("key-2", "DEV-MB-01", "holding:40001", "2"), CancellationToken.None);
        await harness.Service.ExecuteAsync(Req("key-3", "DEV-MB-01", "holding:40001", "3"), CancellationToken.None);

        await harness.Service.ExecuteAsync(request, CancellationToken.None); // key-old was evicted -> writes again
        Assert.Equal(4, harness.Created.Count);
        Assert.Equal(4, harness.Created.Sum(a => a.WriteCount));
    }

    /* ==================== Modbus TCP write path ==================== */

    [Theory]
    [InlineData("holding:40001", ModbusRegisterType.HoldingRegister, 0)]
    [InlineData("holding:40011", ModbusRegisterType.HoldingRegister, 10)]
    [InlineData("HOLDING:40021", ModbusRegisterType.HoldingRegister, 20)]
    [InlineData("coil:00001", ModbusRegisterType.Coil, 0)]
    [InlineData("coil:00005", ModbusRegisterType.Coil, 4)]
    [InlineData("input:30001", ModbusRegisterType.InputRegister, 0)]
    [InlineData("di:10001", ModbusRegisterType.DiscreteInput, 0)]
    [InlineData("HR:5", ModbusRegisterType.HoldingRegister, 5)]
    [InlineData("holding:5", ModbusRegisterType.HoldingRegister, 5)]
    [InlineData("holding:4001", ModbusRegisterType.HoldingRegister, 4001)]
    public void ModbusAddressParser_PrefixAddressesAcceptOffsetsAndFiveDigitReferences(
        string text, ModbusRegisterType expectedType, int expectedOffset)
    {
        Assert.True(ModbusAddressParser.TryParse(text, "HoldingRegister", out var address));
        Assert.Equal(expectedType, address.Type);
        Assert.Equal(expectedOffset, address.Offset);
    }

    private static AdapterConfig WriteConfig(int port, string deviceId = "DEV-MB-W") => new()
    {
        Id = "modbus-write",
        Protocol = "modbus-tcp",
        DeviceId = deviceId,
        TimeoutMs = 2000,
        ModbusTcp = new ModbusTcpAdapterOptions
        {
            Host = "127.0.0.1",
            Port = port,
            UnitId = 1,
            RegisterType = "HoldingRegister",
            Metrics = new List<ModbusMetricOptions> { new() { Name = "cycle", Address = "40001", DataType = "UInt16" } }
        }
    };

    [Fact]
    public async Task ModbusAdapter_WritesSingleRegisterFc06AndReadsBack()
    {
        var holding = new ushort[16];
        var coils = new bool[8];
        await using var server = new FakeModbusTcpServer(
            (_, address, quantity) => Enumerable.Range(0, quantity).Select(i => holding[address + i]).ToArray(),
            (_, address, quantity) => Enumerable.Range(0, quantity).Select(i => coils[address + i]).ToArray(),
            (function, address, values) =>
            {
                if (function == 6) holding[address] = values[0];
                return true;
            });

        await using var adapter = new ModbusTcpAdapter(WriteConfig(server.Port));
        Assert.True(adapter.SupportsWrite);
        await adapter.ConnectAsync(CancellationToken.None);

        var result = await adapter.WriteAsync(new DeviceWriteRequest("holding:40001", "UInt16", "50", true), CancellationToken.None);

        Assert.True(result.Acked);
        Assert.Equal("50", result.Value);
        Assert.Equal("50", result.ReadbackValue);
        Assert.Equal(50, holding[0]);
        var write = Assert.Single(server.Writes);
        Assert.Equal(6, write.Function);
        Assert.Equal(0, write.Address);
        Assert.Equal(new ushort[] { 50 }, write.Values);
    }

    [Fact]
    public async Task ModbusAdapter_WritesCoilFc05WithTrueAndFalse()
    {
        var coils = new bool[8];
        await using var server = new FakeModbusTcpServer(
            (_, _, quantity) => new ushort[quantity],
            (_, address, quantity) => Enumerable.Range(0, quantity).Select(i => coils[address + i]).ToArray(),
            (function, address, values) =>
            {
                if (function == 5) coils[address] = values[0] == 0xFF00;
                return true;
            });

        await using var adapter = new ModbusTcpAdapter(WriteConfig(server.Port));
        await adapter.ConnectAsync(CancellationToken.None);

        var on = await adapter.WriteAsync(new DeviceWriteRequest("coil:00001", "Boolean", "1", true), CancellationToken.None);
        Assert.True(on.Acked);
        Assert.Equal("1", on.Value);
        Assert.Equal("1", on.ReadbackValue);
        Assert.True(coils[0]);

        var off = await adapter.WriteAsync(new DeviceWriteRequest("coil:00001", "Boolean", "false", true), CancellationToken.None);
        Assert.True(off.Acked);
        Assert.Equal("0", off.Value);
        Assert.Equal("0", off.ReadbackValue);
        Assert.False(coils[0]);

        Assert.Equal(2, server.Writes.Count);
        Assert.All(server.Writes, write => Assert.Equal(5, write.Function));
        Assert.Equal(0xFF00, server.Writes[0].Values[0]);
        Assert.Equal(0x0000, server.Writes[1].Values[0]);
    }

    [Fact]
    public async Task ModbusAdapter_WritesFloat32AndUInt32WithFc16HighWordFirst()
    {
        var holding = new ushort[32];
        await using var server = new FakeModbusTcpServer(
            (_, address, quantity) => Enumerable.Range(0, quantity).Select(i => holding[address + i]).ToArray(),
            null,
            (function, address, values) =>
            {
                if (function == 16)
                {
                    for (var i = 0; i < values.Length; i++) holding[address + i] = values[i];
                }

                return true;
            });

        await using var adapter = new ModbusTcpAdapter(WriteConfig(server.Port));
        await adapter.ConnectAsync(CancellationToken.None);

        // 12.5f = 0x41480000 -> address holding:40010 = offset 9
        var floatResult = await adapter.WriteAsync(
            new DeviceWriteRequest("holding:40010", "Float32", "12.5", true), CancellationToken.None);
        Assert.True(floatResult.Acked);
        Assert.Equal("12.5", floatResult.Value);
        Assert.Equal("12.5", floatResult.ReadbackValue);
        Assert.Equal(0x4148, holding[9]);
        Assert.Equal(0x0000, holding[10]);

        // 70000 = 0x00011170 -> high word 1, low word 0x1170 = 4464; address holding:40020 = offset 19
        var uintResult = await adapter.WriteAsync(
            new DeviceWriteRequest("holding:40020", "UInt32", "70000", true), CancellationToken.None);
        Assert.True(uintResult.Acked);
        Assert.Equal("70000", uintResult.Value);
        Assert.Equal("70000", uintResult.ReadbackValue);
        Assert.Equal(1, holding[19]);
        Assert.Equal(4464, holding[20]);

        Assert.Equal(2, server.Writes.Count);
        Assert.All(server.Writes, write => Assert.Equal(16, write.Function));
        Assert.Equal(9, server.Writes[0].Address);
        Assert.Equal(new ushort[] { 0x4148, 0x0000 }, server.Writes[0].Values);
        Assert.Equal(19, server.Writes[1].Address);
        Assert.Equal(new ushort[] { 1, 4464 }, server.Writes[1].Values);
    }

    [Fact]
    public async Task ModbusAdapter_RejectsInvalidWritesWithoutTouchingTheWire()
    {
        await using var server = new FakeModbusTcpServer((_, _, quantity) => new ushort[quantity]);
        await using var adapter = new ModbusTcpAdapter(WriteConfig(server.Port));
        await adapter.ConnectAsync(CancellationToken.None);

        var cases = new (DeviceWriteRequest Request, string ErrorPart)[]
        {
            (new DeviceWriteRequest("input:30001", "UInt16", "1", false), "read-only"),
            (new DeviceWriteRequest("di:10001", "UInt16", "1", false), "read-only"),
            (new DeviceWriteRequest("not-an-address", "UInt16", "1", false), "Invalid Modbus address"),
            (new DeviceWriteRequest("holding:40001", "UInt16", "abc", false), "finite number"),
            (new DeviceWriteRequest("holding:40001", "UInt16", "70000", false), "out of range"),
            (new DeviceWriteRequest("holding:40001", "UInt16", "-1", false), "out of range"),
            (new DeviceWriteRequest("holding:40001", "Int16", "40000", false), "out of range"),
            (new DeviceWriteRequest("holding:40001", "Bogus", "1", false), "Unsupported Modbus data type"),
            (new DeviceWriteRequest("coil:00001", "Boolean", "maybe", false), "not a valid coil value"),
        };

        foreach (var (request, errorPart) in cases)
        {
            var result = await adapter.WriteAsync(request, CancellationToken.None);
            Assert.False(result.Acked, $"expected rejection for {request.Address} {request.Value}");
            Assert.True(result.IsInvalid, $"expected invalid result for {request.Address} {request.Value}");
            Assert.Contains(errorPart, result.Error);
        }

        Assert.Empty(server.Writes);
    }

    [Fact]
    public async Task ModbusAdapter_WriteSingleRegisterRejectsExceptionResponse()
    {
        await using var server = new FakeModbusTcpServer(
            (_, _, quantity) => new ushort[quantity],
            null,
            (_, _, _) => false); // reply Modbus exception 0x04

        await using var adapter = new ModbusTcpAdapter(WriteConfig(server.Port));
        await adapter.ConnectAsync(CancellationToken.None);

        var ex = await Assert.ThrowsAsync<ModbusException>(() =>
            adapter.WriteAsync(new DeviceWriteRequest("holding:40001", "UInt16", "5", true), CancellationToken.None));
        Assert.Equal(0x06, ex.Function);
        Assert.Equal(0x04, ex.ExceptionCode);
    }

    [Fact]
    public async Task DeviceCommandService_EndToEndWithRealModbusAdapter()
    {
        var holding = new ushort[64];
        await using var server = new FakeModbusTcpServer(
            (_, address, quantity) => Enumerable.Range(0, quantity).Select(i => holding[address + i]).ToArray(),
            null,
            (function, address, values) =>
            {
                if (function == 6) holding[address] = values[0];
                return true;
            });

        var config = new GatewayConfig { Adapters = new List<AdapterConfig> { WriteConfig(server.Port, "line-mes-01") } };
        var service = new DeviceCommandService(config, new ActiveAdapterRegistry(), NullLogger<DeviceCommandService>.Instance);

        // holding:40011 -> holding offset 10, matching the MES station-0 orderQty slot.
        var result = await service.ExecuteAsync(Req("dsp-1-004", "line-mes-01", "holding:40011", "617"), CancellationToken.None);

        Assert.Equal(200, result.StatusCode);
        Assert.True(result.Body.Accepted);
        Assert.True(result.Body.Acked);
        Assert.Equal("617", result.Body.Value);
        Assert.Equal("617", result.Body.ReadbackValue);
        Assert.Equal(617, holding[10]);
        var write = Assert.Single(server.Writes);
        Assert.Equal(6, write.Function);
        Assert.Equal(10, write.Address);

        // replay same key: no second write reaches the device
        var replay = await service.ExecuteAsync(Req("dsp-1-004", "line-mes-01", "holding:40011", "617"), CancellationToken.None);
        Assert.Equal(result.Body, replay.Body);
        Assert.Single(server.Writes);
    }

    [Fact]
    public async Task DeviceCommandService_RealModbusExceptionBecomes502WithDeviceError()
    {
        await using var server = new FakeModbusTcpServer(
            (_, _, quantity) => new ushort[quantity],
            null,
            (_, _, _) => false);
        var config = new GatewayConfig { Adapters = new List<AdapterConfig> { WriteConfig(server.Port, "DEV-MB-ERR") } };
        var service = new DeviceCommandService(config, new ActiveAdapterRegistry(), NullLogger<DeviceCommandService>.Instance);

        var result = await service.ExecuteAsync(Req("err-1", "DEV-MB-ERR", "holding:40001", "5"), CancellationToken.None);

        Assert.Equal(502, result.StatusCode);
        Assert.True(result.Body.Accepted);
        Assert.False(result.Body.Acked);
        Assert.Equal("5", result.Body.Value);
        Assert.Contains("Modbus exception", result.Body.Error);
    }

    /* ==================== OPC UA helpers / read-only protocols ==================== */

    [Fact]
    public void OpcUaAdapter_ConvertsWriteValuesByExplicitTypeOrInference()
    {
        Assert.True(OpcUaAdapter.TryConvertWriteValue("true", "Boolean", null, out var b, out _));
        Assert.Equal(true, b);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("1", "Boolean", null, out var b1, out _));
        Assert.Equal(true, b1);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("50", "UInt16", null, out var u16, out _));
        Assert.Equal((ushort)50, u16);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("-5", "Int16", null, out var i16, out _));
        Assert.Equal((short)-5, i16);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("70000", "UInt32", null, out var u32, out _));
        Assert.Equal(70000u, u32);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("-70000", "Int32", null, out var i32, out _));
        Assert.Equal(-70000, i32);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("12.5", "Double", null, out var dbl, out _));
        Assert.Equal(12.5d, dbl);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("12.5", "Float", null, out var flt, out _));
        Assert.Equal(12.5f, flt);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("RUN", "String", null, out var str, out _));
        Assert.Equal("RUN", str);

        // inference from the node's current value
        Assert.True(OpcUaAdapter.TryConvertWriteValue("42", null, 41.0d, out var inferredDouble, out _));
        Assert.Equal(42.0d, inferredDouble);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("42", "auto", (ushort)1, out var inferredU16, out _));
        Assert.Equal((ushort)42, inferredU16);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("true", null, false, out var inferredBool, out _));
        Assert.Equal(true, inferredBool);
        // no hint at all: number -> boolean -> string
        Assert.True(OpcUaAdapter.TryConvertWriteValue("3.5", null, null, out var autoNumber, out _));
        Assert.Equal(3.5d, autoNumber);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("true", null, null, out var autoBool, out _));
        Assert.Equal(true, autoBool);
        Assert.True(OpcUaAdapter.TryConvertWriteValue("hello", null, null, out var autoText, out _));
        Assert.Equal("hello", autoText);
    }

    [Fact]
    public void OpcUaAdapter_RejectsInvalidWriteValues()
    {
        Assert.False(OpcUaAdapter.TryConvertWriteValue("", "Double", null, out _, out var emptyError));
        Assert.Contains("required", emptyError);
        Assert.False(OpcUaAdapter.TryConvertWriteValue("abc", "UInt16", null, out _, out var intError));
        Assert.Contains("integer", intError);
        Assert.False(OpcUaAdapter.TryConvertWriteValue("70000", "UInt16", null, out _, out var rangeError));
        Assert.Contains("out of range", rangeError);
        Assert.False(OpcUaAdapter.TryConvertWriteValue("maybe", "Boolean", null, out _, out var boolError));
        Assert.Contains("Boolean", boolError);
        Assert.False(OpcUaAdapter.TryConvertWriteValue("1", "Bogus", null, out _, out var typeError));
        Assert.Contains("Unsupported", typeError);
        Assert.False(OpcUaAdapter.TryConvertWriteValue("NaN", "Double", null, out _, out _));
    }

    [Fact]
    public void OpcUaAdapter_FormatsValuesAndResolvesNodeIds()
    {
        Assert.Equal("true", OpcUaAdapter.FormatOpcValue(true));
        Assert.Equal("false", OpcUaAdapter.FormatOpcValue(false));
        Assert.Equal("12.5", OpcUaAdapter.FormatOpcValue(12.5f));
        Assert.Equal("50", OpcUaAdapter.FormatOpcValue(50));
        Assert.Equal("hello", OpcUaAdapter.FormatOpcValue("hello"));
        Assert.Null(OpcUaAdapter.FormatOpcValue(null));

        var options = new OpcUaAdapterOptions
        {
            Metrics = new List<OpcUaMetricOptions> { new() { Name = "speed", NodeId = "ns=2;s=Line1.Speed" } }
        };
        Assert.True(OpcUaAdapter.TryResolveNodeId("speed", options, out var byName));
        Assert.Equal("ns=2;s=Line1.Speed", byName.ToString());
        Assert.True(OpcUaAdapter.TryResolveNodeId("ns=3;i=1001", options, out var raw));
        Assert.Equal("ns=3;i=1001", raw.ToString());
        Assert.False(OpcUaAdapter.TryResolveNodeId("", options, out _));
        Assert.False(OpcUaAdapter.TryResolveNodeId("not a node id", options, out _));
        Assert.True(OpcUaAdapter.TryResolveNodeId("ns=2;s=missing", new OpcUaAdapterOptions(), out _));
    }

    [Fact]
    public async Task ProtocolAdapters_DeclareWriteSupportAndReadOnlyOnesReturnUnsupported()
    {
        var opc = new OpcUaAdapter(OpcUaConfig());
        Assert.True(opc.SupportsWrite);
        await using var modbus = new ModbusTcpAdapter(ModbusConfig());
        Assert.True(modbus.SupportsWrite);

        IDeviceProtocolAdapter secs = new SecsGemAdapter(SecsConfig());
        Assert.False(secs.SupportsWrite);
        var secsResult = await secs.WriteAsync(new DeviceWriteRequest("svid:1001", "UInt16", "1", false), CancellationToken.None);
        Assert.False(secsResult.Acked);
        Assert.True(secsResult.IsUnsupported);
        Assert.Contains("unsupported", secsResult.Error);
        Assert.Contains("SECS/GEM", secsResult.Error);
        await secs.DisposeAsync();

        IDeviceProtocolAdapter sample = new SampleAdapter(SampleConfig());
        Assert.False(sample.SupportsWrite);
        var sampleResult = await sample.WriteAsync(new DeviceWriteRequest("holding:1", "UInt16", "1", false), CancellationToken.None);
        Assert.False(sampleResult.Acked);
        Assert.True(sampleResult.IsUnsupported);
        Assert.Contains("unsupported", sampleResult.Error);
        await sample.DisposeAsync();
    }

    [Fact]
    public void ActiveAdapterRegistry_TracksByDeviceIdAndOnlyUnregistersSameInstance()
    {
        var registry = new ActiveAdapterRegistry();
        var config = ModbusConfig();
        var first = new InMemoryWritableAdapter(config);
        var second = new InMemoryWritableAdapter(config);

        registry.Register(null, first);
        registry.Register("  ", first);
        Assert.Equal(0, registry.Count);

        registry.Register("DEV-A", first);
        Assert.True(registry.TryGet("dev-a", out var found));
        Assert.Same(first, found);

        registry.Register("DEV-A", second);
        registry.Unregister("DEV-A", first); // stale instance must not remove the newer one
        Assert.True(registry.TryGet("DEV-A", out found));
        Assert.Same(second, found);

        registry.Unregister("DEV-A", second);
        Assert.False(registry.TryGet("DEV-A", out _));
        Assert.Equal(0, registry.Count);
    }
}
