package com.mes.gateway.filter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Reactive Redis-backed API token validator for the gateway.
 *
 * <p>mes-auth writes active token metadata under {@code auth:api-token:<sha256(rawToken)>}.
 * The gateway checks this cache on the event loop; Java services and the AI service still
 * verify the database row as the final authority.</p>
 */
@Slf4j
@Component
public class RedisApiTokenAuthenticator implements ApiTokenAuthenticator {

    public static final String TOKEN_PREFIX = "mes_pat_";
    public static final String CACHE_KEY_PREFIX = "auth:api-token:";

    private final ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public RedisApiTokenAuthenticator(ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
    }

    public static boolean isApiToken(String token) {
        return token != null && token.startsWith(TOKEN_PREFIX);
    }

    @Override
    public Mono<ApiTokenPrincipal> authenticate(String rawToken) {
        if (!isApiToken(rawToken)) {
            return Mono.empty();
        }
        ReactiveStringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            return Mono.error(new IllegalStateException("API Token cache unavailable"));
        }
        String key = CACHE_KEY_PREFIX + sha256(rawToken);
        return redisTemplate.opsForValue().get(key)
                .flatMap(json -> parsePrincipal(json, rawToken));
    }

    private Mono<ApiTokenPrincipal> parsePrincipal(String json, String rawToken) {
        try {
            JsonNode node = objectMapper.readTree(json);
            long expiresAt = node.path("expiresAt").asLong(0L);
            String id = node.path("id").asText("");
            String name = node.path("name").asText("");
            String ownerUserId = node.path("ownerUserId").asText("");
            String tokenPrefix = node.path("tokenPrefix").asText("");
            if (expiresAt <= System.currentTimeMillis() || id.isBlank() || name.isBlank() || ownerUserId.isBlank()) {
                log.warn("Ignoring expired or malformed API token cache entry (prefix={})",
                        tokenPrefix.isBlank() ? safePrefix(rawToken) : tokenPrefix);
                return Mono.empty();
            }
            return Mono.just(new ApiTokenPrincipal(id, name, tokenPrefix, ownerUserId, expiresAt));
        } catch (Exception e) {
            log.warn("Failed to parse API token cache entry: {}", e.getMessage());
            return Mono.empty();
        }
    }

    private static String safePrefix(String rawToken) {
        return rawToken.length() <= 16 ? rawToken : rawToken.substring(0, 16);
    }

    static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
