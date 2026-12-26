package com.mes.dashboard.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Minimal HTTP client for the virtual-path-sim scenario API (M5 calibration).
 *
 * <p>Endpoints: {@code GET /api/v1/scenarios/{id}} and {@code PUT /api/v1/scenarios/{id}} on the
 * configured sim base URL ({@code sim.base-url} ← {@code SIM_SERVICE_URL}).</p>
 */
@Slf4j
@Component
public class SimScenarioClient {

    public static final String DEFAULT_BASE_URL = "http://localhost:8090";
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {
            };

    private final RestTemplate restTemplate;
    private final String baseUrl;

    public SimScenarioClient(@Qualifier("simRestTemplate") RestTemplate restTemplate,
                             @Value("${sim.base-url:http://localhost:8090}") String baseUrl) {
        this.restTemplate = restTemplate;
        String normalized = baseUrl == null || baseUrl.isBlank() ? DEFAULT_BASE_URL : baseUrl.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        this.baseUrl = normalized;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    /**
     * {@code GET /api/v1/scenarios/{scenarioId}}.
     *
     * @throws SimNotFoundException    when the scenario does not exist (HTTP 404)
     * @throws SimUnavailableException when sim is unreachable or returns an error
     */
    public Map<String, Object> getScenario(String scenarioId) {
        URI uri = scenarioUri(scenarioId);
        try {
            ResponseEntity<Map<String, Object>> response = restTemplate.exchange(uri, HttpMethod.GET, null, MAP_TYPE);
            Map<String, Object> body = response.getBody();
            if (body == null) {
                throw new SimUnavailableException("仿真服务返回空响应");
            }
            return unwrapScenario(body);
        } catch (HttpClientErrorException.NotFound e) {
            throw new SimNotFoundException("仿真方案不存在: " + scenarioId);
        } catch (HttpStatusCodeException e) {
            throw new SimUnavailableException("仿真服务返回 HTTP " + e.getStatusCode().value());
        } catch (ResourceAccessException e) {
            throw new SimUnavailableException("仿真服务不可用: " + e.getMessage());
        } catch (RestClientException e) {
            throw new SimUnavailableException("仿真服务调用失败: " + e.getMessage());
        }
    }

    /**
     * {@code PUT /api/v1/scenarios/{scenarioId}}.
     *
     * @return the updated scenario document; falls back to the submitted payload for ack-only responses
     * @throws SimNotFoundException    when the scenario does not exist (HTTP 404)
     * @throws SimUnavailableException when sim is unreachable or rejects the update
     */
    public Map<String, Object> putScenario(String scenarioId, Map<String, Object> scenario) {
        URI uri = scenarioUri(scenarioId);
        try {
            ResponseEntity<Map<String, Object>> response =
                    restTemplate.exchange(uri, HttpMethod.PUT, new HttpEntity<>(scenario), MAP_TYPE);
            Map<String, Object> body = response.getBody();
            if (body == null || body.isEmpty()) {
                return scenario;
            }
            Map<String, Object> unwrapped = unwrapScenario(body);
            // Ack-only bodies (e.g. { code: 200, message: "ok" }) fall back to the submitted document.
            if (!unwrapped.containsKey("zones") && !unwrapped.containsKey("scenarioId")) {
                return scenario;
            }
            return unwrapped;
        } catch (HttpClientErrorException.NotFound e) {
            throw new SimNotFoundException("仿真方案不存在: " + scenarioId);
        } catch (HttpStatusCodeException e) {
            throw new SimUnavailableException("仿真服务拒绝更新 (HTTP " + e.getStatusCode().value() + ")");
        } catch (ResourceAccessException e) {
            throw new SimUnavailableException("仿真服务不可用: " + e.getMessage());
        } catch (RestClientException e) {
            throw new SimUnavailableException("仿真服务调用失败: " + e.getMessage());
        }
    }

    private URI scenarioUri(String scenarioId) {
        String encoded = URLEncoder.encode(scenarioId == null ? "" : scenarioId.trim(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        return URI.create(baseUrl + "/api/v1/scenarios/" + encoded);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> unwrapScenario(Map<String, Object> body) {
        for (String key : new String[]{"scenario", "data"}) {
            Object nested = body.get(key);
            if (nested instanceof Map<?, ?> map) {
                Map<String, Object> candidate = (Map<String, Object>) map;
                if (candidate.containsKey("zones") || candidate.containsKey("scenarioId") || candidate.containsKey("scenario_id")) {
                    return candidate;
                }
            }
        }
        return new LinkedHashMap<>(body);
    }

    /** Thrown when the sim service reports HTTP 404 for a scenario. */
    public static class SimNotFoundException extends RuntimeException {
        public SimNotFoundException(String message) {
            super(message);
        }
    }

    /** Thrown when the sim service is unreachable, times out or returns an error status. */
    public static class SimUnavailableException extends RuntimeException {
        public SimUnavailableException(String message) {
            super(message);
        }
    }
}
