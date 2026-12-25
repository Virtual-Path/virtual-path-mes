package com.mes.gateway.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mes.gateway.config.OpenApiProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Aggregates service OpenAPI documents behind the gateway into one document
 * with gateway-facing path prefixes.
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class OpenApiController {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final OpenApiProperties properties;
    private final WebClient.Builder webClientBuilder;

    @GetMapping("/api/openapi")
    public Mono<Map<String, Object>> aggregated(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        List<OpenApiProperties.ServiceTarget> targets = properties.getServices();
        if (targets == null || targets.isEmpty()) {
            return Mono.just(toMap(baseDocument(List.of(), List.of())));
        }
        List<Mono<ServiceDoc>> calls = new ArrayList<>();
        for (OpenApiProperties.ServiceTarget target : targets) {
            calls.add(fetch(target, authorization)
                    .map(doc -> new ServiceDoc(target, doc))
                    .onErrorResume(e -> {
                        log.warn("Failed to fetch OpenAPI from {} ({}): {}", target.getName(), target.getUrl(), e.getMessage());
                        return Mono.empty();
                    }));
        }
        return Flux.merge(calls).collectList().map(docs -> {
            List<String> errors = new ArrayList<>();
            for (OpenApiProperties.ServiceTarget target : targets) {
                boolean ok = docs.stream().anyMatch(d -> d.target.getName().equals(target.getName()));
                if (!ok) {
                    errors.add(target.getName());
                }
            }
            ObjectNode root = baseDocument(docs, errors);
            return toMap(root);
        });
    }

    private Map<String, Object> toMap(ObjectNode node) {
        return MAPPER.convertValue(node, new TypeReference<Map<String, Object>>() {});
    }

    private ObjectNode baseDocument(List<ServiceDoc> docs, List<String> failedServices) {
        ObjectNode root = MAPPER.createObjectNode();
        root.put("openapi", "3.0.1");
        ObjectNode info = root.putObject("info");
        info.put("title", properties.getTitle());
        info.put("version", properties.getVersion());
        info.put("description", "Unified Virtual Path MES API aggregated through mes-gateway");
        ArrayNode servers = root.putArray("servers");
        servers.addObject().put("url", "/");
        ObjectNode paths = root.putObject("paths");
        ArrayNode tags = root.putArray("tags");
        Map<String, Boolean> tagSeen = new LinkedHashMap<>();
        ObjectNode components = root.putObject("components");
        ObjectNode schemas = components.putObject("schemas");
        ObjectNode securitySchemes = components.putObject("securitySchemes");
        ObjectNode bearer = securitySchemes.putObject("bearerAuth");
        bearer.put("type", "http");
        bearer.put("scheme", "bearer");
        bearer.put("bearerFormat", "JWT or mes_pat API token");

        for (ServiceDoc serviceDoc : docs) {
            JsonNode doc = serviceDoc.doc;
            JsonNode sourcePaths = doc.path("paths");
            if (sourcePaths.isObject()) {
                sourcePaths.fields().forEachRemaining(entry -> {
                    String gatewayPath = gatewayPath(serviceDoc.target, entry.getKey());
                    paths.set(gatewayPath, prefixOperations(entry.getValue(), serviceDoc.target.getName(), tagSeen));
                });
            }
            JsonNode sourceSchemas = doc.path("components").path("schemas");
            if (sourceSchemas.isObject()) {
                sourceSchemas.fields().forEachRemaining(entry -> {
                    if (!schemas.has(entry.getKey())) {
                        schemas.set(entry.getKey(), entry.getValue());
                    }
                });
            }
        }
        tagSeen.forEach((name, ignored) -> tags.addObject().put("name", name));
        ArrayNode failed = root.putArray("failedServices");
        failedServices.forEach(failed::add);
        return root;
    }

    private JsonNode prefixOperations(JsonNode operations, String serviceName, Map<String, Boolean> tagSeen) {
        if (!operations.isObject()) {
            return operations;
        }
        ObjectNode result = MAPPER.createObjectNode();
        operations.fields().forEachRemaining(entry -> {
            JsonNode operation = entry.getValue();
            if (!operation.isObject()) {
                result.set(entry.getKey(), operation);
                return;
            }
            ObjectNode copy = ((ObjectNode) operation).deepCopy();
            ArrayNode tags = copy.putArray("tags");
            String defaultTag = serviceName;
            boolean hasServiceTag = false;
            JsonNode originalTags = operation.get("tags");
            if (originalTags != null && originalTags.isArray() && !originalTags.isEmpty()) {
                for (JsonNode tag : originalTags) {
                    String name = tag.asText(defaultTag);
                    tags.add(name);
                    tagSeen.putIfAbsent(name, Boolean.TRUE);
                    if (serviceName.equals(name)) {
                        hasServiceTag = true;
                    }
                }
                if (!hasServiceTag) {
                    String qualified = serviceName + " / " + originalTags.get(0).asText();
                    tags.removeAll();
                    tags.add(qualified);
                    tagSeen.putIfAbsent(qualified, Boolean.TRUE);
                }
            } else {
                String qualified = serviceName;
                tags.add(qualified);
                tagSeen.putIfAbsent(qualified, Boolean.TRUE);
            }
            result.set(entry.getKey(), copy);
        });
        return result;
    }

    private Mono<JsonNode> fetch(OpenApiProperties.ServiceTarget target, String authorization) {
        String url = trimTrailingSlash(target.getUrl()) + (StringUtils.hasText(target.getDocsPath()) ? target.getDocsPath() : "/v3/api-docs");
        return webClientBuilder.build().get()
                .uri(url)
                .headers(h -> {
                    if (StringUtils.hasText(authorization)) {
                        h.set(HttpHeaders.AUTHORIZATION, authorization);
                    }
                })
                .retrieve()
                .bodyToMono(String.class)
                .timeout(Duration.ofSeconds(4))
                .map(this::readTree);
    }

    private JsonNode readTree(String body) {
        try {
            return MAPPER.readTree(body);
        } catch (Exception e) {
            throw new IllegalStateException("Invalid OpenAPI JSON", e);
        }
    }

    /**
     * Maps a downstream OpenAPI path to the gateway-facing path. When the route rewrites the
     * downstream path (see {@link OpenApiProperties.ServiceTarget#getStripPathPrefix()}), the
     * rewritten leading segment is removed before the gateway prefix is applied.
     */
    static String gatewayPath(OpenApiProperties.ServiceTarget target, String path) {
        String prefix = normalizePrefix(target.getPathPrefix());
        String stripped = stripLeading(path, target.getStripPathPrefix());
        return joinPath(prefix, stripped);
    }

    private static String stripLeading(String path, String stripPrefix) {
        if (!StringUtils.hasText(stripPrefix)) {
            return path;
        }
        String normalizedPath = path.startsWith("/") ? path : "/" + path;
        String normalizedStrip = normalizePrefix(stripPrefix);
        if (normalizedPath.equals(normalizedStrip)) {
            return "";
        }
        if (normalizedPath.startsWith(normalizedStrip + "/")) {
            return normalizedPath.substring(normalizedStrip.length());
        }
        return path;
    }

    private static String normalizePrefix(String prefix) {
        if (!StringUtils.hasText(prefix)) {
            return "/api";
        }
        String normalized = prefix.trim();
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        return normalized.endsWith("/") ? normalized.substring(0, normalized.length() - 1) : normalized;
    }

    private static String joinPath(String prefix, String path) {
        String suffix = path.startsWith("/") ? path : "/" + path;
        String joined = ("/".equals(prefix) ? "" : prefix) + suffix;
        return joined.replaceAll("/{2,}", "/");
    }

    private String trimTrailingSlash(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    private record ServiceDoc(OpenApiProperties.ServiceTarget target, JsonNode doc) {
    }
}
