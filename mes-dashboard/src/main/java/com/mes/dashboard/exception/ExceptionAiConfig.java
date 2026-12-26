package com.mes.dashboard.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the optional AI diagnostic client.
 *
 * <p>Endpoint base URL comes from {@code AI_SERVICE_URL} (or {@code mes.ai.url}); blank disables
 * external calls and only the deterministic rule-based suggestion is used. Timeout defaults to
 * 1500 ms ({@code mes.ai.timeout-ms}).</p>
 */
@Configuration
public class ExceptionAiConfig {

    @Bean
    public ExceptionAiClient exceptionAiClient(
            @Value("${AI_SERVICE_URL:${mes.ai.url:}}") String baseUrl,
            @Value("${mes.ai.timeout-ms:1500}") int timeoutMs,
            ObjectMapper objectMapper) {
        return new HttpExceptionAiClient(baseUrl, timeoutMs, objectMapper);
    }
}
