package com.mes.auth.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.auth.entity.User;
import com.mes.auth.mapper.UserMapper;
import com.mes.common.exception.BizException;
import com.mes.common.exception.ErrorCode;
import com.mes.common.service.AuditService;
import com.mes.common.utils.JwtUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Generic OIDC Authorization Code login (discovery from issuer or explicit endpoints).
 *
 * <p>State is stored in Redis for multi-replica validation; the code is exchanged
 * server-side and userinfo is fetched with the resulting access token. The IdP
 * must be configured by the operator through {@code mes.oidc.*} / environment variables.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OidcAuthService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String STATE_KEY_PREFIX = "auth:oidc:state:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final StringRedisTemplate redisTemplate;
    private final JwtUtils jwtUtils;
    private final UserMapper userMapper;
    private final AuditService auditService;

    @Value("${mes.oidc.enabled:false}")
    private boolean enabled;

    @Value("${mes.oidc.provider-name:OIDC}")
    private String providerName;

    @Value("${mes.oidc.issuer-uri:}")
    private String issuerUri;

    @Value("${mes.oidc.authorization-endpoint:}")
    private String authorizationEndpoint;

    @Value("${mes.oidc.token-endpoint:}")
    private String tokenEndpoint;

    @Value("${mes.oidc.userinfo-endpoint:}")
    private String userinfoEndpoint;

    @Value("${mes.oidc.client-id:}")
    private String clientId;

    @Value("${mes.oidc.client-secret:}")
    private String clientSecret;

    @Value("${mes.oidc.redirect-uri:http://localhost:9090/api/auth/oidc/callback}")
    private String redirectUri;

    @Value("${mes.oidc.frontend-callback-url:http://localhost:3000/oidc/callback}")
    private String frontendCallbackUrl;

    @Value("${mes.oidc.scope:openid profile email}")
    private String scope;

    @Value("${mes.oidc.auto-provision:true}")
    private boolean autoProvision;

    private volatile long discoveryCachedAt = 0L;
    private volatile Map<String, String> discoveredEndpoints = Map.of();

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public boolean isEnabled() {
        return enabled && StringUtils.hasText(clientId)
                && (StringUtils.hasText(issuerUri)
                || (StringUtils.hasText(authorizationEndpoint) && StringUtils.hasText(tokenEndpoint)));
    }

    public Map<String, Object> publicConfig() {
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("enabled", isEnabled());
        config.put("providerName", StringUtils.hasText(providerName) ? providerName : "OIDC");
        config.put("loginUrl", "/api/auth/oidc/authorize");
        return config;
    }

    public String buildAuthorizeUrl() {
        if (!isEnabled()) {
            throw new BizException(400, "OIDC 登录未启用");
        }
        Map<String, String> endpoints = resolveEndpoints();
        String authorize = endpoints.get("authorization_endpoint");
        if (!StringUtils.hasText(authorize)) {
            throw new BizException(500, "OIDC 提供方缺少 authorization_endpoint");
        }
        String state = randomToken();
        try {
            redisTemplate.opsForValue().set(STATE_KEY_PREFIX + state, "1", Duration.ofMinutes(5));
        } catch (Exception e) {
            log.error("保存 OIDC state 到 Redis 失败（fail-closed）: {}", e.getMessage());
            throw new BizException(503, "登录服务暂不可用，请稍后重试");
        }
        StringBuilder url = new StringBuilder(authorize);
        url.append(authorize.contains("?") ? "&" : "?");
        url.append("response_type=code");
        url.append("&client_id=").append(enc(clientId));
        url.append("&redirect_uri=").append(enc(redirectUri));
        url.append("&scope=").append(enc(StringUtils.hasText(scope) ? scope.trim() : "openid profile email"));
        url.append("&state=").append(enc(state));
        return url.toString();
    }

    public Map<String, Object> handleCallback(String code, String state) {
        if (!isEnabled()) {
            throw new BizException(400, "OIDC 登录未启用");
        }
        if (!StringUtils.hasText(code) || !StringUtils.hasText(state)) {
            throw new BizException(400, "OIDC 回调缺少 code 或 state");
        }
        String stateKey = STATE_KEY_PREFIX + state;
        try {
            String stored = redisTemplate.opsForValue().get(stateKey);
            redisTemplate.delete(stateKey);
            if (!StringUtils.hasText(stored)) {
                throw new BizException(400, "OIDC state 无效或已过期，请重新登录");
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("校验 OIDC state 失败（fail-closed）: {}", e.getMessage());
            throw new BizException(503, "登录服务暂不可用，请稍后重试");
        }

        Map<String, String> endpoints = resolveEndpoints();
        JsonNode tokenResponse = exchangeCode(endpoints.get("token_endpoint"), code);
        String accessToken = tokenResponse.path("access_token").asText("");
        if (!StringUtils.hasText(accessToken)) {
            auditOidc(null, "", "FAILURE", "missing_access_token");
            throw new BizException(401, "OIDC 令牌交换失败");
        }
        JsonNode userInfo = fetchUserInfo(endpoints.get("userinfo_endpoint"), accessToken);
        String subject = userInfo.path("sub").asText("");
        String preferredUsername = userInfo.path("preferred_username").asText("");
        String email = userInfo.path("email").asText("");
        String name = userInfo.path("name").asText("");
        String username = preferredUsername;
        if (!StringUtils.hasText(username)) {
            username = email;
        }
        if (!StringUtils.hasText(username)) {
            username = "oidc_" + (subject.length() > 32 ? subject.substring(0, 32) : subject);
        }
        username = username.trim().replaceAll("[^A-Za-z0-9_.@-]", "_");
        if (username.length() > 50) {
            username = username.substring(0, 50);
        }

        User user = userMapper.selectByUsername(username);
        if (user == null && StringUtils.hasText(email)) {
            user = findUserByEmail(email);
        }
        if (user == null) {
            if (!autoProvision) {
                auditOidc(null, username, "FAILURE", "user_not_provisioned");
                throw new BizException(403, "OIDC 账号尚未在 MES 中创建，请联系管理员");
            }
            user = new User();
            user.setUsername(username);
            user.setPassword(passwordEncoder.encode(UUID.randomUUID().toString()));
            user.setRealName(StringUtils.hasText(name) ? name : username);
            user.setEmail(StringUtils.hasText(email) ? email : null);
            user.setStatus(1);
            user.setRole("USER");
            user.setRoleId(userMapper.selectRoleIdByCode("USER"));
            user.setTokenVersion(0);
            user.setDeleted(0);
            userMapper.insert(user);
            log.info("OIDC auto-provisioned user {}", username);
        }
        if (user.getStatus() != null && user.getStatus() != 1) {
            auditOidc(user.getId(), username, "FAILURE", "account_disabled");
            throw new BizException(403, "账号已禁用");
        }

        Map<String, Object> claims = new HashMap<>();
        claims.put("role", user.getRole());
        claims.put("tokenVersion", user.getTokenVersion() == null ? 0 : user.getTokenVersion());
        claims.put("authMethod", "oidc");
        String token = jwtUtils.generateToken(user.getId(), user.getUsername(), claims);
        auditOidc(user.getId(), user.getUsername(), "SUCCESS", "oidc");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("token", token);
        result.put("userId", user.getId());
        result.put("username", user.getUsername());
        result.put("role", user.getRole());
        return result;
    }

    private User findUserByEmail(String email) {
        try {
            return userMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<User>()
                    .eq(User::getEmail, email)
                    .eq(User::getDeleted, 0)
                    .last("LIMIT 1"));
        } catch (Exception e) {
            return null;
        }
    }

    private JsonNode exchangeCode(String tokenEndpoint, String code) {
        if (!StringUtils.hasText(tokenEndpoint)) {
            throw new BizException(500, "OIDC 提供方缺少 token_endpoint");
        }
        StringBuilder form = new StringBuilder();
        form.append("grant_type=authorization_code");
        form.append("&code=").append(enc(code));
        form.append("&redirect_uri=").append(enc(redirectUri));
        form.append("&client_id=").append(enc(clientId));
        if (StringUtils.hasText(clientSecret)) {
            form.append("&client_secret=").append(enc(clientSecret));
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(tokenEndpoint))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form.toString()))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("OIDC token endpoint returned HTTP {}", response.statusCode());
                throw new BizException(401, "OIDC 令牌交换失败");
            }
            return MAPPER.readTree(response.body());
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("OIDC token exchange failed: {}", e.getMessage());
            throw new BizException(502, "OIDC 提供方暂不可用，请稍后重试");
        }
    }

    private JsonNode fetchUserInfo(String endpoint, String accessToken) {
        if (!StringUtils.hasText(endpoint)) {
            throw new BizException(500, "OIDC 提供方缺少 userinfo_endpoint");
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + accessToken)
                .header("Accept", "application/json")
                .GET()
                .build();
        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("OIDC userinfo returned HTTP {}", response.statusCode());
                throw new BizException(401, "OIDC 用户信息获取失败");
            }
            return MAPPER.readTree(response.body());
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            log.error("OIDC userinfo failed: {}", e.getMessage());
            throw new BizException(502, "OIDC 提供方暂不可用，请稍后重试");
        }
    }

    private Map<String, String> resolveEndpoints() {
        Map<String, String> result = new LinkedHashMap<>();
        if (StringUtils.hasText(authorizationEndpoint)) result.put("authorization_endpoint", authorizationEndpoint.trim());
        if (StringUtils.hasText(tokenEndpoint)) result.put("token_endpoint", tokenEndpoint.trim());
        if (StringUtils.hasText(userinfoEndpoint)) result.put("userinfo_endpoint", userinfoEndpoint.trim());
        if (StringUtils.hasText(issuerUri)
                && (!StringUtils.hasText(authorizationEndpoint) || !StringUtils.hasText(tokenEndpoint)
                || !StringUtils.hasText(userinfoEndpoint))) {
            Map<String, String> discovered = discover();
            result.putIfAbsent("authorization_endpoint", discovered.get("authorization_endpoint"));
            result.putIfAbsent("token_endpoint", discovered.get("token_endpoint"));
            result.putIfAbsent("userinfo_endpoint", discovered.get("userinfo_endpoint"));
        }
        return result;
    }

    private Map<String, String> discover() {
        long now = System.currentTimeMillis();
        if (now - discoveryCachedAt < 300_000L && !discoveredEndpoints.isEmpty()) {
            return discoveredEndpoints;
        }
        synchronized (this) {
            if (System.currentTimeMillis() - discoveryCachedAt < 300_000L && !discoveredEndpoints.isEmpty()) {
                return discoveredEndpoints;
            }
            String base = issuerUri.trim();
            if (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            String url = base + "/.well-known/openid-configuration";
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                        .timeout(Duration.ofSeconds(5))
                        .header("Accept", "application/json")
                        .GET().build();
                HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IllegalStateException("HTTP " + response.statusCode());
                }
                JsonNode doc = MAPPER.readTree(response.body());
                Map<String, String> endpoints = new LinkedHashMap<>();
                endpoints.put("authorization_endpoint", doc.path("authorization_endpoint").asText(""));
                endpoints.put("token_endpoint", doc.path("token_endpoint").asText(""));
                endpoints.put("userinfo_endpoint", doc.path("userinfo_endpoint").asText(""));
                discoveredEndpoints = endpoints;
                discoveryCachedAt = System.currentTimeMillis();
                return endpoints;
            } catch (Exception e) {
                log.error("OIDC discovery failed for {}: {}", url, e.getMessage());
                throw new BizException(502, "OIDC 提供方发现文档获取失败");
            }
        }
    }

    private void auditOidc(Long userId, String username, String result, String reason) {
        try {
            auditService.record("auth.login", userId, username, userId == null ? "ANONYMOUS" : "USER",
                    "user", userId == null ? username : String.valueOf(userId), result,
                    Map.of("method", "oidc", "reason", reason), null);
        } catch (Exception ignored) {
            // audit must not break login
        }
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }
}
