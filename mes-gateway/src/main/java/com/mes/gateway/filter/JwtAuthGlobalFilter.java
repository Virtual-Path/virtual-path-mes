package com.mes.gateway.filter;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * 网关全局 JWT 鉴权过滤器。
 * - 白名单（登录/注册/CORS 预检/健康检查）直接放行；
 * - 其余请求必须携带有效 Bearer Token，且未被拉黑，否则返回 401；
 * - 校验通过后向后端透传 X-User-Id / X-User-Name / X-User-Role 请求头；
 * - 入站的同名请求头<b>一律先剥离</b>，避免客户端伪造身份（白名单路径同样剥离）。
 *
 * <p><b>WebSocket 握手</b>：浏览器无法设置 {@code Authorization} 头，因此仅在
 * {@link #websocketPath} 命中的路径上额外接受 {@code Sec-WebSocket-Protocol} 头或
 * {@code ?token=} 查询参数；普通路径一律只看 Authorization 头。WS 路径不进白名单，
 * 而是在此完成签名 + 有效期 + 黑名单的完整校验。</p>
 */
@Slf4j
@Component
public class JwtAuthGlobalFilter implements GlobalFilter, Ordered {

    /** 未授权时的业务错误码，与 mes-common Result 约定一致 */
    private static final int CODE_UNAUTHORIZED = 401;

    /** 网关向下游透传的用户身份头 */
    static final String HDR_USER_ID = "X-User-Id";
    static final String HDR_USER_NAME = "X-User-Name";
    static final String HDR_USER_ROLE = "X-User-Role";

    /** HS256 要求密钥至少 32 字节 */
    private static final int MIN_SECRET_BYTES = 32;
    /** 启动校验用的字符长度下限 */
    private static final int MIN_SECRET_LENGTH = 32;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final String secret;
    private final String whitelist;
    private final String websocketPath;
    private final TokenBlacklistChecker blacklistChecker;
    private ApiTokenAuthenticator apiTokenAuthenticator;
    private final SecretKey secretKey;

    @Autowired
    public JwtAuthGlobalFilter(@Value("${jwt.secret:}") String secret,
                               @Value("${mes.security.whitelist:/api/auth/login,/api/auth/register,/api/auth/oidc/**,/actuator/health,/actuator/prometheus,/api/ai/api/v1/health}") String whitelist,
                               @Value("${mes.security.websocket-path:/api/ws/**}") String websocketPath,
                               ObjectProvider<TokenBlacklistChecker> blacklistCheckerProvider,
                               ObjectProvider<ApiTokenAuthenticator> apiTokenAuthenticatorProvider) {
        this(secret, whitelist, websocketPath, blacklistCheckerProvider);
        this.apiTokenAuthenticator = apiTokenAuthenticatorProvider == null
                ? null : apiTokenAuthenticatorProvider.getIfAvailable();
    }

    /** Compatibility constructor for tests / manual wiring without API token authentication. */
    public JwtAuthGlobalFilter(String secret,
                               String whitelist,
                               String websocketPath,
                               ObjectProvider<TokenBlacklistChecker> blacklistCheckerProvider) {
        this.secret = secret;
        this.whitelist = whitelist;
        this.websocketPath = websocketPath;
        this.blacklistChecker = blacklistCheckerProvider.getIfAvailable();
        this.apiTokenAuthenticator = null;
        byte[] keyBytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        // 密钥非法时不在构造期抛 WeakKeyException，由 validateSecret() 给出更明确的启动报错
        this.secretKey = keyBytes.length < MIN_SECRET_BYTES ? null : Keys.hmacShaKeyFor(keyBytes);
    }

    /** Constructor with explicit API token authenticator (used by tests). */
    public JwtAuthGlobalFilter(String secret,
                               String whitelist,
                               String websocketPath,
                               ObjectProvider<TokenBlacklistChecker> blacklistCheckerProvider,
                               ApiTokenAuthenticator apiTokenAuthenticator) {
        this(secret, whitelist, websocketPath, blacklistCheckerProvider);
        this.apiTokenAuthenticator = apiTokenAuthenticator;
    }

    @PostConstruct
    public void validateSecret() {
        if (secret == null || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalStateException(
                    "网关 JWT 签名密钥未配置或过短: 请设置环境变量 JWT_SECRET（长度 >= 32），禁止使用默认值启动");
        }
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();

        // 无论是否鉴权，先无条件剥离客户端伪造的身份头
        ServerHttpRequest sanitized = request.mutate()
                .headers(headers -> {
                    headers.remove(HDR_USER_ID);
                    headers.remove(HDR_USER_NAME);
                    headers.remove(HDR_USER_ROLE);
                })
                .build();
        ServerWebExchange sanitizedExchange = sanitized == request
                ? exchange
                : exchange.mutate().request(sanitized).build();

        if ("OPTIONS".equalsIgnoreCase(request.getMethod().name()) || isWhitelisted(path)) {
            return chain.filter(sanitizedExchange);
        }

        String token = resolveToken(request, path);
        if (token == null) {
            return reject(sanitizedExchange, "未登录或Token缺失");
        }

        if (RedisApiTokenAuthenticator.isApiToken(token)) {
            if (isAuthPath(path)) {
                return rejectWithStatus(sanitizedExchange, HttpStatus.FORBIDDEN, 403,
                        "API Token 不可访问登录 / 账号自助接口");
            }
            return authenticateApiToken(sanitizedExchange, token, chain);
        }

        Claims claims;
        if (secretKey == null) {
            // 密钥非法时网关不应继续鉴权（正常情况下 @PostConstruct 已阻止启动）
            log.error("JWT 签名密钥不可用，拒绝处理请求: {}", path);
            return reject(sanitizedExchange, "鉴权服务异常，请稍后重试");
        }
        try {
            claims = Jwts.parser().verifyWith(secretKey).build().parseSignedClaims(token).getPayload();
        } catch (JwtException | IllegalArgumentException e) {
            return reject(sanitizedExchange, "登录已过期，请重新登录");
        }

        // 要求 Token 携带版本声明（旧版本 Token 一律拒绝，需重新登录）
        if (!(claims.get("tokenVersion") instanceof Number)) {
            return reject(sanitizedExchange, "Token版本无效，请重新登录");
        }

        TokenBlacklistChecker checker = blacklistChecker;
        if (checker == null) {
            log.warn("网关未装配 TokenBlacklistChecker 实现，本次请求跳过 Token 黑名单检查");
            return forward(sanitizedExchange, claims, chain);
        }

        return checker.isTokenBlacklisted(token)
                .flatMap(blacklisted -> {
                    if (Boolean.TRUE.equals(blacklisted)) {
                        return reject(sanitizedExchange, "Token已失效，请重新登录");
                    }
                    return forward(sanitizedExchange, claims, chain);
                })
                .onErrorResume(e -> {
                    // checker 自身已做降级；此处兜底，保证鉴权链路不会因异常而放行脏请求
                    log.error("Token 黑名单检查异常，按拒绝处理", e);
                    return reject(sanitizedExchange, "鉴权服务异常，请稍后重试");
                });
    }

    private Mono<Void> authenticateApiToken(ServerWebExchange exchange, String token, GatewayFilterChain chain) {
        if (apiTokenAuthenticator == null) {
            log.error("API Token 鉴权组件未装配，拒绝请求");
            return reject(exchange, "API Token 鉴权未配置");
        }
        return apiTokenAuthenticator.authenticate(token)
                .flatMap(principal -> forwardApiToken(exchange, principal, chain))
                .switchIfEmpty(Mono.defer(() -> reject(exchange, "API Token 无效或已过期")))
                .onErrorResume(e -> {
                    log.error("API Token 校验异常，按拒绝处理", e);
                    return reject(exchange, "鉴权服务异常，请稍后重试");
                });
    }

    private Mono<Void> forwardApiToken(ServerWebExchange exchange,
                                       ApiTokenAuthenticator.ApiTokenPrincipal principal,
                                       GatewayFilterChain chain) {
        ServerHttpRequest mutated = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(HDR_USER_ID);
                    headers.remove(HDR_USER_NAME);
                    headers.remove(HDR_USER_ROLE);
                    headers.set(HDR_USER_ID, principal.ownerUserId() == null ? "" : principal.ownerUserId());
                    headers.set(HDR_USER_NAME, "api-token:" + (principal.name() == null ? "" : principal.name()));
                    headers.set(HDR_USER_ROLE, "API_TOKEN");
                })
                .build();
        return chain.filter(exchange.mutate().request(mutated).build());
    }

    private Mono<Void> forward(ServerWebExchange exchange, Claims claims, GatewayFilterChain chain) {
        String userId = claims.getSubject();
        String username = claims.get("username", String.class);
        String role = claims.get("role", String.class);

        ServerHttpRequest mutated = exchange.getRequest().mutate()
                .headers(headers -> {
                    // 再次确保干净（forward 可能在被篡改的 exchange 上被调用）
                    headers.remove(HDR_USER_ID);
                    headers.remove(HDR_USER_NAME);
                    headers.remove(HDR_USER_ROLE);
                    headers.set(HDR_USER_ID, userId == null ? "" : userId);
                    if (username != null) {
                        headers.set(HDR_USER_NAME, username);
                    }
                    if (role != null) {
                        headers.set(HDR_USER_ROLE, role);
                    }
                })
                .build();
        return chain.filter(exchange.mutate().request(mutated).build());
    }

    /**
     * 解析请求携带的 Token：普通路径只认 {@code Authorization}；
     * WebSocket 路径额外接受 {@code Sec-WebSocket-Protocol} 头与 {@code ?token=} 查询参数。
     */
    String resolveToken(ServerHttpRequest request, String path) {
        String token = WebSocketTokenSupport.extractBearer(request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
        if (token != null) {
            return token;
        }
        if (!WebSocketTokenSupport.matchesPath(path, websocketPath)) {
            return null;
        }
        token = WebSocketTokenSupport.extractSubProtocolToken(
                request.getHeaders().getFirst(WebSocketTokenSupport.SEC_WEBSOCKET_PROTOCOL));
        if (token != null) {
            return token;
        }
        return WebSocketTokenSupport.extractQueryToken(request.getURI().getRawQuery());
    }

    private boolean isWhitelisted(String path) {
        if (!StringUtils.hasText(whitelist)) {
            return false;
        }
        for (String p : whitelist.split(",")) {
            if (WebSocketTokenSupport.matchesPath(path, p)) {
                return true;
            }
        }
        return false;
    }

    private boolean isAuthPath(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.startsWith("/api/") ? path.substring(4) : path;
        return normalized.equals("/auth") || normalized.startsWith("/auth/");
    }

    private Mono<Void> reject(ServerWebExchange exchange, String message) {
        return rejectWithStatus(exchange, HttpStatus.UNAUTHORIZED, CODE_UNAUTHORIZED, message);
    }

    private Mono<Void> rejectWithStatus(ServerWebExchange exchange, HttpStatus status, int code, String message) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> body = new HashMap<>();
        body.put("code", code);
        body.put("message", message);
        body.put("data", null);
        body.put("timestamp", System.currentTimeMillis());
        String json;
        try {
            json = OBJECT_MAPPER.writeValueAsString(body);
        } catch (Exception e) {
            log.warn("序列化 {} 响应失败，回退到内置报文: {}", status.value(), e.getMessage());
            json = "{\"code\":" + code + ",\"message\":\"" + message
                    + "\",\"data\":null,\"timestamp\":" + System.currentTimeMillis() + "}";
        }
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        return exchange.getResponse().writeWith(Mono.just(exchange.getResponse()
                .bufferFactory().wrap(bytes)));
    }

    @Override
    public int getOrder() {
        return -100;
    }
}