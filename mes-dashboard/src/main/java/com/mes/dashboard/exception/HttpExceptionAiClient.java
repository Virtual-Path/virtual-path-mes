package com.mes.dashboard.exception;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.dashboard.entity.ExceptionCase;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Calls the mes-ai-service predictive endpoint
 * {@code POST {AI_SERVICE_URL}/api/v1/predict/device/fault} with the numeric facts as history.
 *
 * <p>Disabled (returns {@code null} immediately) when {@code AI_SERVICE_URL} is blank. Uses a
 * short timeout; every failure is swallowed and returns {@code null} so that exception handling
 * never blocks on the AI service.</p>
 */
@Slf4j
public class HttpExceptionAiClient implements ExceptionAiClient {

    private static final int MAX_HISTORY_POINTS = 50;

    private final String baseUrl;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    public HttpExceptionAiClient(String baseUrl, int timeoutMs, ObjectMapper objectMapper) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        int timeout = Math.max(100, timeoutMs);
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        this.restClient = RestClient.builder().requestFactory(factory).build();
        this.objectMapper = objectMapper;
    }

    @Override
    public String suggest(ExceptionCase exceptionCase, Map<String, Object> facts) {
        if (!StringUtils.hasText(baseUrl) || facts == null || facts.isEmpty()) {
            return null;
        }
        List<Map<String, Double>> history = new ArrayList<>();
        for (Map.Entry<String, Object> entry : facts.entrySet()) {
            Double numeric = toDouble(entry.getValue());
            if (numeric != null) {
                Map<String, Double> point = new LinkedHashMap<>();
                point.put(entry.getKey(), numeric);
                history.add(point);
                if (history.size() >= MAX_HISTORY_POINTS) {
                    break;
                }
            }
        }
        if (history.isEmpty()) {
            return null;
        }
        try {
            String deviceCode = StringUtils.hasText(exceptionCase.getDeviceId())
                    ? exceptionCase.getDeviceId().trim() : "EXCEPTION";
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("device_code", deviceCode);
            body.put("history_data", history);
            body.put("hours_ahead", 24);
            String raw = restClient.post()
                    .uri(baseUrl + "/api/v1/predict/device/fault")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            return parseSuggestion(raw);
        } catch (Exception e) {
            log.debug("AI diagnostic suggestion unavailable ({}): {}", baseUrl, e.getMessage());
            return null;
        }
    }

    String parseSuggestion(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(raw);
            JsonNode payload = root.has("data") && root.get("data").isObject() ? root.get("data") : root;
            JsonNode prediction = payload.get("prediction");
            if (prediction == null || !prediction.isTextual() || prediction.asText().isBlank()) {
                return null;
            }
            StringBuilder text = new StringBuilder("AI 诊断：").append(prediction.asText().trim());
            JsonNode probability = payload.get("fault_probability");
            if (probability != null && probability.isNumber()) {
                long pct = Math.round(probability.asDouble() * 100.0);
                text.append("（故障概率 ").append(pct).append("%）");
            }
            JsonNode riskFactors = payload.get("risk_factors");
            if (riskFactors != null && riskFactors.isArray() && !riskFactors.isEmpty()) {
                List<String> factors = new ArrayList<>();
                for (JsonNode factor : riskFactors) {
                    if (factor.isTextual() && !factor.asText().isBlank()) {
                        factors.add(factor.asText().trim());
                    }
                }
                if (!factors.isEmpty()) {
                    text.append("；风险因素：").append(String.join("、", factors));
                }
            }
            return text.toString();
        } catch (Exception e) {
            log.debug("Failed to parse AI diagnostic response: {}", e.getMessage());
            return null;
        }
    }

    private static Double toDouble(Object value) {
        if (value instanceof Number number) {
            double d = number.doubleValue();
            return Double.isNaN(d) || Double.isInfinite(d) ? null : d;
        }
        if (value instanceof String str && !str.isBlank()) {
            try {
                return Double.parseDouble(str.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
