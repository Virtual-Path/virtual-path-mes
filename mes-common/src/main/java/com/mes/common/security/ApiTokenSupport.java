package com.mes.common.security;

import com.mes.common.entity.SysApiToken;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared helpers for scoped API tokens.
 *
 * <p>Token format: {@code mes_pat_<base64url(32 random bytes)>}. The gateway caches
 * token metadata in Redis under {@code auth:api-token:<sha256(rawToken)>} (same hash
 * as {@code sys_api_token.token_hash}). Gateways and AI service use the cache for fast
 * validation, while Java services always verify the database row.</p>
 */
public final class ApiTokenSupport {

    public static final String TOKEN_PREFIX = "mes_pat_";
    public static final String CACHE_KEY_PREFIX = "auth:api-token:";
    private static final int TOKEN_BYTES = 32;
    private static final int PREFIX_LENGTH = 16;
    private static final Pattern SCOPE_PATTERN = Pattern.compile("^[A-Za-z0-9:_-]{1,100}$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private ApiTokenSupport() {
    }

    public static boolean isApiToken(String token) {
        return token != null && token.startsWith(TOKEN_PREFIX);
    }

    public static String newRawToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String prefixOf(String rawToken) {
        if (rawToken == null) {
            return "";
        }
        return rawToken.length() <= PREFIX_LENGTH ? rawToken : rawToken.substring(0, PREFIX_LENGTH);
    }

    public static String hash(String rawToken) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((rawToken == null ? "" : rawToken).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static String cacheKey(String tokenHash) {
        return CACHE_KEY_PREFIX + tokenHash;
    }

    public static boolean isValidScope(String scope) {
        return scope != null && SCOPE_PATTERN.matcher(scope.trim()).matches();
    }

    public static Set<String> parseScopes(String csv) {
        if (csv == null || csv.isBlank()) {
            return Collections.emptySet();
        }
        Set<String> scopes = new LinkedHashSet<>();
        for (String part : csv.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && isValidScope(trimmed)) {
                scopes.add(trimmed);
            }
        }
        return Collections.unmodifiableSet(scopes);
    }

    public static String normalizeScopes(Collection<String> scopes) {
        if (scopes == null) {
            return "";
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String scope : scopes) {
            if (scope == null || scope.isBlank()) {
                continue;
            }
            String trimmed = scope.trim();
            if (!isValidScope(trimmed)) {
                throw new IllegalArgumentException("Invalid scope: " + scope);
            }
            normalized.add(trimmed);
        }
        return String.join(",", normalized);
    }

    public static boolean isActive(SysApiToken token, LocalDateTime now) {
        if (token == null || token.getDeleted() != null && token.getDeleted() != 0) {
            return false;
        }
        if (token.getRevokedAt() != null || token.getExpiresAt() == null) {
            return false;
        }
        return token.getExpiresAt().isAfter(now == null ? LocalDateTime.now() : now);
    }
}
