package com.mes.common.security;

import com.mes.common.entity.SysUserAuth;
import com.mes.common.mapper.SysUserAuthMapper;
import com.mes.common.utils.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link TokenAuthFilter} 回归测试。
 *
 * <p>重点：{@code ?token=} 与 {@code Sec-WebSocket-Protocol} <b>只能</b>在 WebSocket 路径上生效，
 * 普通接口仍只认 {@code Authorization} 头（否则 Token 会经由访问日志 / Referer 泄露）。</p>
 */
class TokenAuthFilterTest {

    private static final String SECRET = "UnitTestJwtSecret-AtLeast-32-Characters-Long!";
    private static final String WHITELIST = "/auth/login,/auth/register,/actuator/health";
    private static final String WS_PATH = "/ws/**";

    private JwtUtils jwtUtils;
    private TokenBlacklistChecker blacklistChecker;
    private TokenAuthFilter filter;

    @BeforeEach
    void setUp() throws Exception {
        jwtUtils = new JwtUtils();
        setField(jwtUtils, "secret", SECRET);
        setField(jwtUtils, "expiration", 3_600_000L);

        blacklistChecker = mock(TokenBlacklistChecker.class);
        when(blacklistChecker.isTokenBlacklisted(anyString())).thenReturn(Boolean.FALSE);

        @SuppressWarnings("unchecked")
        ObjectProvider<TokenBlacklistChecker> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(blacklistChecker);

        filter = new TokenAuthFilter(jwtUtils, provider);
        ReflectionTestUtils.setField(filter, "whitelist", WHITELIST);
        ReflectionTestUtils.setField(filter, "websocketPath", WS_PATH);
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field f = JwtUtils.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private String validToken() throws Exception {
        Map<String, Object> claims = new HashMap<>();
        claims.put("role", "OPERATOR");
        claims.put("tokenVersion", 0);
        return jwtUtils.generateToken(42L, "alice", claims);
    }

    private MockHttpServletResponse run(MockHttpServletRequest request) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return response;
    }

    // ---------- 白名单 ----------

    @Test
    void whitelistPath_passesWithoutToken() throws Exception {
        MockHttpServletResponse response = run(new MockHttpServletRequest("POST", "/auth/login"));
        assertEquals(200, response.getStatus());
    }

    @Test
    void actuatorOnlyHealthIsWhitelisted() throws Exception {
        assertEquals(200, run(new MockHttpServletRequest("GET", "/actuator/health")).getStatus());
        // metrics / info 不再匿名可达
        assertEquals(401, run(new MockHttpServletRequest("GET", "/actuator/metrics")).getStatus());
        assertEquals(401, run(new MockHttpServletRequest("GET", "/actuator/info")).getStatus());
    }

    // ---------- Bearer ----------

    @Test
    void validBearerToken_authenticates() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + validToken());

        assertEquals(200, run(request).getStatus());
    }

    @Test
    void missingOrMalformedToken_isRejected() throws Exception {
        assertEquals(401, run(new MockHttpServletRequest("GET", "/workorder/list")).getStatus());

        MockHttpServletRequest noScheme = new MockHttpServletRequest("GET", "/workorder/list");
        noScheme.addHeader("Authorization", validToken());
        assertEquals(401, run(noScheme).getStatus());
    }

    @Test
    void blacklistedToken_isRejected() throws Exception {
        when(blacklistChecker.isTokenBlacklisted(anyString())).thenReturn(Boolean.TRUE);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + validToken());

        assertEquals(401, run(request).getStatus());
    }

    @Test
    void unauthorizedBodyUsesResultEnvelope() throws Exception {
        MockHttpServletResponse response = run(new MockHttpServletRequest("GET", "/workorder/list"));
        String body = response.getContentAsString();
        assertNotNull(body);
        assertEquals(true, body.contains("\"code\":401"), body);
        assertEquals(true, body.contains("\"data\":null"), body);
    }

    // ---------- WebSocket：?token= 仅在 WS 路径生效 ----------

    /**
     * 真实 Servlet 容器中 {@code getRequestURI()} 不含 query，query 需单独读取，
     * 这里按同样语义构造请求。
     */
    private MockHttpServletRequest wsRequestWithQuery(String query) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ws/dashboard");
        request.setQueryString(query);
        return request;
    }

    @Test
    void wsPath_acceptsQueryToken() throws Exception {
        assertEquals(200, run(wsRequestWithQuery("token=" + validToken())).getStatus());
        // URL 编码后的 Token 也要能解析
        String encoded = java.net.URLEncoder.encode(validToken(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(200, run(wsRequestWithQuery("token=" + encoded)).getStatus());
    }

    @Test
    void wsPath_acceptsSecWebSocketProtocolToken() throws Exception {
        MockHttpServletRequest commaForm =
                new MockHttpServletRequest("GET", "/ws/dashboard");
        commaForm.addHeader(WebSocketTokenSupport.SEC_WEBSOCKET_PROTOCOL, "bearer, " + validToken());
        assertEquals(200, run(commaForm).getStatus());

        MockHttpServletRequest dotForm =
                new MockHttpServletRequest("GET", "/ws/dashboard");
        dotForm.addHeader(WebSocketTokenSupport.SEC_WEBSOCKET_PROTOCOL, "bearer." + validToken());
        assertEquals(200, run(dotForm).getStatus());
    }

    @Test
    void queryTokenIsRejectedOnNonWebSocketPath() throws Exception {
        // 关键回归点：普通接口不得因为 URL 里带了 ?token= 就放行
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.setQueryString("token=" + validToken());

        assertEquals(401, run(request).getStatus());
    }

    @Test
    void subProtocolTokenIsRejectedOnNonWebSocketPath() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader(WebSocketTokenSupport.SEC_WEBSOCKET_PROTOCOL, "bearer, " + validToken());

        assertEquals(401, run(request).getStatus());
    }

    @Test
    void wsPathWithoutToken_isRejected() throws Exception {
        assertEquals(401, run(new MockHttpServletRequest("GET", "/ws/dashboard")).getStatus());
    }

    @Test
    void wsPathWithGarbageToken_isRejected() throws Exception {
        assertEquals(401, run(wsRequestWithQuery("token=not-a-jwt")).getStatus());
    }

    @Test
    void wsPathWithExpiredToken_isRejected() throws Exception {
        JwtUtils expiring = new JwtUtils();
        setField(expiring, "secret", SECRET);
        setField(expiring, "expiration", -60_000L);
        String expired = expiring.generateToken(1L, "alice", null);

        assertEquals(401, run(wsRequestWithQuery("token=" + expired)).getStatus());
    }

    @Test
    void wsPathWithBlacklistedToken_isRejected() throws Exception {
        when(blacklistChecker.isTokenBlacklisted(anyString())).thenReturn(Boolean.TRUE);
        assertEquals(401, run(wsRequestWithQuery("token=" + validToken())).getStatus());
    }

    @Test
    void userContextIsClearedAfterRequest() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + validToken());
        run(request);
        assertNull(UserContext.get());
    }

    // ---------- Token 版本 / 账号状态实时校验 ----------

    private SysUserAuth dbUser(int status, int tokenVersion) {
        SysUserAuth user = new SysUserAuth();
        user.setId(42L);
        user.setStatus(status);
        user.setDeleted(0);
        user.setTokenVersion(tokenVersion);
        return user;
    }

    @Test
    void missingTokenVersionClaim_isRejected() throws Exception {
        Map<String, Object> claims = new HashMap<>();
        claims.put("role", "OPERATOR");
        String legacy = jwtUtils.generateToken(42L, "alice", claims);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + legacy);

        assertEquals(401, run(request).getStatus());
    }

    @Test
    void mismatchedTokenVersion_isRejected() throws Exception {
        SysUserAuthMapper mapper = mock(SysUserAuthMapper.class);
        when(mapper.selectById(42L)).thenReturn(dbUser(1, 2));
        ReflectionTestUtils.setField(filter, "sysUserAuthMapper", mapper);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + validToken());

        assertEquals(401, run(request).getStatus());
    }

    @Test
    void disabledUserWithValidToken_isRejected() throws Exception {
        SysUserAuthMapper mapper = mock(SysUserAuthMapper.class);
        when(mapper.selectById(42L)).thenReturn(dbUser(0, 0));
        ReflectionTestUtils.setField(filter, "sysUserAuthMapper", mapper);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + validToken());

        assertEquals(401, run(request).getStatus());
    }

    @Test
    void matchingTokenVersionAndActiveUser_isAccepted() throws Exception {
        SysUserAuthMapper mapper = mock(SysUserAuthMapper.class);
        when(mapper.selectById(42L)).thenReturn(dbUser(1, 0));
        ReflectionTestUtils.setField(filter, "sysUserAuthMapper", mapper);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + validToken());

        assertEquals(200, run(request).getStatus());
    }
}