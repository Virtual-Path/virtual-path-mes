package com.mes.dashboard.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;

/**
 * M5: dedicated {@link RestTemplate} for the virtual-path-sim HTTP API.
 *
 * <p>Base URL comes from {@code sim.base-url} which defaults to {@code SIM_SERVICE_URL}
 * (same environment variable as the AI orchestrator); in Docker it is
 * {@code http://mes-sim:8090}. Sim native endpoints are {@code /api/v1/scenarios/...}.</p>
 */
@Configuration
public class SimClientConfig {

    @Bean
    public RestTemplate simRestTemplate(RestTemplateBuilder builder,
                                        @Value("${sim.connect-timeout-ms:2000}") long connectTimeoutMs,
                                        @Value("${sim.read-timeout-ms:5000}") long readTimeoutMs) {
        return builder
                .setConnectTimeout(Duration.ofMillis(Math.max(100L, connectTimeoutMs)))
                .setReadTimeout(Duration.ofMillis(Math.max(100L, readTimeoutMs)))
                .build();
    }
}
