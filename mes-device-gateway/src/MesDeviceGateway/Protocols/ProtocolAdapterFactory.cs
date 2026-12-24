using MesDeviceGateway.Config;

namespace MesDeviceGateway.Protocols;

public static class ProtocolAdapterFactory
{
    public static IDeviceProtocolAdapter Create(AdapterConfig config)
    {
        return AdapterConfigValidator.NormalizeProtocol(config.Protocol) switch
        {
            AdapterConfigValidator.ModbusTcp => new ModbusTcpAdapter(config),
            AdapterConfigValidator.OpcUa => new OpcUaAdapter(config),
            AdapterConfigValidator.SecsGem => new SecsGemAdapter(config),
            AdapterConfigValidator.Sample => new SampleAdapter(config),
            _ => throw new NotSupportedException(
                $"Unsupported protocol '{config.Protocol}' for adapter '{config.Id}'.")
        };
    }
}
