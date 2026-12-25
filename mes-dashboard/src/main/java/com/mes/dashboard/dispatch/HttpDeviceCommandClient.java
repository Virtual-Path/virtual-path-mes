package com.mes.dashboard.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * HTTP implementation of {@link DeviceCommandClient} calling the .NET device gateway
 * endpoint {@code POST {baseUrl}/api/commands}.
 *
 * <p>Contract: request {@code {idempotencyKey, deviceId, address, dataType, value, readBack}}
 * and response {@code {accepted, acked, value, readbackValue, error}}. Any transport or
 * parsing failure is converted into a failed {@link DeviceCommandResult} so that a single
 * unreachable device never aborts the whole batch; the batch service marks that command FAILED.</p>
 */
@Slf4j
public class HttpDeviceCommandClient implements DeviceCommandClient {

    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public HttpDeviceCommandClient(String baseUrl, int timeoutMs, ObjectMapper objectMapper) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        int timeout = Math.max(100, timeoutMs);
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .build();
        this.objectMapper = objectMapper;
    }

    @Override
    public DeviceCommandResult send(DeviceCommandRequest request) {
        try {
            DeviceCommandResult result = restClient.post()
                    .uri("/api/commands")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(DeviceCommandResult.class);
            if (result == null) {
                return DeviceCommandResult.failure("Device gateway returned an empty response");
            }
            return result;
        } catch (RestClientResponseException e) {
            String body = e.getResponseBodyAsString();
            if (body != null && !body.isBlank()) {
                try {
                    DeviceCommandResult parsed = objectMapper.readValue(body, DeviceCommandResult.class);
                    if (parsed != null && parsed.getError() != null && !parsed.getError().isBlank()) {
                        return parsed;
                    }
                } catch (Exception ignored) {
                    // fall through to generic HTTP error
                }
            }
            return DeviceCommandResult.failure("Device gateway HTTP " + e.getStatusCode().value() + ": "
                    + (body == null || body.isBlank() ? e.getStatusText() : truncate(body)));
        } catch (Exception e) {
            log.warn("Device gateway command failed: {}", e.getMessage());
            return DeviceCommandResult.failure("Device gateway unreachable: " + e.getMessage());
        }
    }

    private static String truncate(String value) {
        return value.length() <= 300 ? value : value.substring(0, 300);
    }
}
