package com.mes.gateway.filter;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link JwtAuthGlobalFilter} 回归测试。
 *
 * <p>覆盖：白名单放行、缺失/伪造/过期 Token 拒绝、黑名单 Token 拒绝、
 * 入站 {@code X-User-*} 头在白名单与已鉴权路径上都被剥离、WebSocket 握手取 Token 规则。</p>
 */
class JwtAuthGlobalFilterTest {

    private static final String SECRET = "GatewayTestJwtSecret-AtLeast-32-Characters!";
    private static final String WHITELIST = "/api/auth/login,/api/auth/register,/actuator/health";
    private static final String WS_PATH = "/api/ws/**";

    private TokenBlacklistChecker blacklistChecker;
    private JwtAuthGlobalFilter filter;
    private SecretKey key;

    @BeforeEach
    void setUp() {
        key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        blacklistChecker = mock(TokenBlacklistChecker.class);
        when(blacklistChecker.isTokenBlacklisted(anyString())).thenReturn(Mono.just(Boolean.FALSE));

        @SuppressWarnings("unchecked")
        ObjectProvider<TokenBlacklistChecker> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(blacklistChecker);

        filter = new JwtAuthGlobalFilter(SECRET, WHITELIST, WS_PATH, provider);
        filter.validateSecret();
    }

    private String token(long expiresAtMillis) {
        Map<String, Object> claims = new HashMap<>();
        claims.put("role", "OPERATOR");
        claims.put("tokenVersion", 0);
        return Jwts.builder()
                .subject("42")
                .claim("username", "alice")
                .claims(claims)
                .issuedAt(new Date(System.currentTimeMillis() - 5_000))
                .expiration(new Date(expiresAtMillis))
                .signWith(key)
                .compact();
    }

    private String tokenWithoutVersion() {
        Map<String, Object> claims = new HashMap<>();
        claims.put("role", "OPERATOR");
        return Jwts.builder()
                .subject("42")
                .claim("username", "alice")
                .claims(claims)
                .issuedAt(new Date(System.currentTimeMillis() - 5_000))
                .expiration(new Date(System.currentTimeMillis() + 3_600_000L))
                .signWith(key)
                .compact();
    }

    private String validToken() {
        return token(System.currentTimeMillis() + 3_600_000L);
    }

    /** 执行过滤器，返回「下游收到的 exchange」 */
    private ServerWebExchange invoke(MockServerHttpRequest.BaseBuilder<?> builder) {
        MockServerWebExchange exchange = MockServerWebExchange.from(builder.build());
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter.filter(exchange, ex -> {
            downstream.set(ex);
            return Mono.empty();
        }).block();
        return downstream.get();
    }

    private String body(MockServerWebExchange exchange) {
        return exchange.getResponse().getBodyAsString().block();
    }

    // ---------- 白名单 ----------

    @Test
    void whitelistedLoginPath_passesWithoutToken() {
        ServerWebExchange downstream =
                invoke(MockServerHttpRequest.post("http://gw/api/auth/login"));
        assertNotNull(downstream, "白名单请求应被转发");
    }

    @Test
    void onlyActuatorHealthIsWhitelisted() {
        assertNotNull(invoke(MockServerHttpRequest.get("http://gw/actuator/health")));
        // /actuator/metrics 不再匿名可达
        MockServerWebExchange metrics =
                MockServerWebExchange.from(MockServerHttpRequest.get("http://gw/actuator/metrics").build());
        filter.filter(metrics, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, metrics.getResponse().getStatusCode());
    }

    // ---------- Token 校验 ----------

    @Test
    void missingToken_isRejected() {
        MockServerWebExchange exchange =
                MockServerWebExchange.from(MockServerHttpRequest.get("http://gw/api/workorder/list").build());
        filter.filter(exchange, ex -> Mono.empty()).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        String body = body(exchange);
        assertNotNull(body);
        assertTrue(body.contains("\"code\":401"), body);
    }

    @Test
    void garbageToken_isRejected() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/workorder/list")
                        .header("Authorization", "Bearer not-a-jwt").build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void expiredToken_isRejected() {
        String expired = token(System.currentTimeMillis() - 60_000);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/workorder/list")
                        .header("Authorization", "Bearer " + expired).build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void legacyTokenWithoutTokenVersion_isRejected() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/workorder/list")
                        .header("Authorization", "Bearer " + tokenWithoutVersion()).build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertTrue(body(exchange).contains("Token版本无效"), body(exchange));
    }

    @Test
    void validToken_isForwardedWithIdentityHeaders() {
        ServerWebExchange downstream = invoke(MockServerHttpRequest.get("http://gw/api/workorder/list")
                .header("Authorization", "Bearer " + validToken()));

        assertNotNull(downstream);
        assertEquals("42", downstream.getRequest().getHeaders().getFirst("X-User-Id"));
        assertEquals("alice", downstream.getRequest().getHeaders().getFirst("X-User-Name"));
        assertEquals("OPERATOR", downstream.getRequest().getHeaders().getFirst("X-User-Role"));
    }

    @Test
    void blacklistedToken_isRejected() {
        when(blacklistChecker.isTokenBlacklisted(anyString())).thenReturn(Mono.just(Boolean.TRUE));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/workorder/list")
                        .header("Authorization", "Bearer " + validToken()).build());
        filter.filter(exchange, ex -> Mono.empty()).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        assertTrue(body(exchange).contains("Token已失效"), body(exchange));
    }

    // ---------- 头部伪造 ----------

    @Test
    void inboundIdentityHeadersAreStrippedOnWhitelistedPath() {
        ServerWebExchange downstream = invoke(MockServerHttpRequest.post("http://gw/api/auth/login")
                .header("X-User-Id", "999")
                .header("X-User-Name", "attacker")
                .header("X-User-Role", "ADMIN"));

        assertNotNull(downstream);
        assertNull(downstream.getRequest().getHeaders().getFirst("X-User-Id"),
                "白名单路径也必须剥离客户端伪造的 X-User-Id");
        assertNull(downstream.getRequest().getHeaders().getFirst("X-User-Name"));
        assertNull(downstream.getRequest().getHeaders().getFirst("X-User-Role"));
    }

    @Test
    void inboundIdentityHeadersAreOverwrittenOnAuthenticatedPath() {
        ServerWebExchange downstream = invoke(MockServerHttpRequest.get("http://gw/api/workorder/list")
                .header("Authorization", "Bearer " + validToken())
                .header("X-User-Id", "999")
                .header("X-User-Name", "attacker")
                .header("X-User-Role", "ADMIN"));

        assertNotNull(downstream);
        assertEquals("42", downstream.getRequest().getHeaders().getFirst("X-User-Id"));
        assertEquals("alice", downstream.getRequest().getHeaders().getFirst("X-User-Name"));
        assertEquals("OPERATOR", downstream.getRequest().getHeaders().getFirst("X-User-Role"));
    }

    // ---------- WebSocket ----------

    @Test
    void wsHandshake_acceptsQueryToken() {
        ServerWebExchange downstream =
                invoke(MockServerHttpRequest.get("http://gw/api/ws/dashboard?token=" + validToken()));
        assertNotNull(downstream, "WS 握手应放行并透传身份");
        assertEquals("42", downstream.getRequest().getHeaders().getFirst("X-User-Id"));
    }

    @Test
    void wsHandshake_acceptsSecWebSocketProtocolToken() {
        ServerWebExchange downstream =
                invoke(MockServerHttpRequest.get("http://gw/api/ws/dashboard")
                        .header("Sec-WebSocket-Protocol", "bearer, " + validToken()));
        assertNotNull(downstream);
        assertEquals("42", downstream.getRequest().getHeaders().getFirst("X-User-Id"));
    }

    @Test
    void queryToken_isRejectedOnNonWebSocketPath() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/workorder/list?token=" + validToken()).build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void wsHandshake_withoutToken_isRejected() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/ws/dashboard").build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void wsHandshakeWithBlacklistedToken_isRejected() {
        when(blacklistChecker.isTokenBlacklisted(anyString())).thenReturn(Mono.just(Boolean.TRUE));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/ws/dashboard?token=" + validToken()).build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    // ---------- 构造期校验 ----------

    @Test
    void shortSecret_isRejectedAtStartup() {
        @SuppressWarnings("unchecked")
        ObjectProvider<TokenBlacklistChecker> provider = mock(ObjectProvider.class);
        JwtAuthGlobalFilter weak = new JwtAuthGlobalFilter("short", WHITELIST, WS_PATH, provider);
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, weak::validateSecret);
    }

    @Test
    void missingBlacklistChecker_failsOpenWithWarning() {
        @SuppressWarnings("unchecked")
        ObjectProvider<TokenBlacklistChecker> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        JwtAuthGlobalFilter noChecker = new JwtAuthGlobalFilter(SECRET, WHITELIST, WS_PATH, provider);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/workorder/list")
                        .header("Authorization", "Bearer " + validToken()).build());
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        noChecker.filter(exchange, ex -> {
            downstream.set(ex);
            return Mono.empty();
        }).block();

        assertNotNull(downstream, "未装配黑名单检查实现时应放行并告警，而不是静默失效");
    }
}