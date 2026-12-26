package com.mes.dashboard.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the device gateway command client.
 *
 * <p>Base URL comes from {@code mes.device-gateway.command-url} (env {@code DEVICE_GATEWAY_URL}),
 * default {@code http://localhost:5000}; timeout from {@code mes.device-gateway.timeout-ms}
 * (default 3000 ms).</p>
 */
@Configuration
public class DispatchGatewayConfig {

    @Bean
    public DeviceCommandClient deviceCommandClient(
            @Value("${mes.device-gateway.command-url:${DEVICE_GATEWAY_URL:http://localhost:5000}}") String baseUrl,
            @Value("${mes.device-gateway.timeout-ms:3000}") int timeoutMs,
            ObjectMapper objectMapper) {
        return new HttpDeviceCommandClient(baseUrl, timeoutMs, objectMapper);
    }
}
