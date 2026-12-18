package com.mes.common.security;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link WebSocketTokenSupport} 单元测试：路径匹配与 Token 提取。
 */
class WebSocketTokenSupportTest {

    private static final String JWT = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln";

    @Test
    void matchesPath_supportsWildcardSuffix() {
        assertTrue(WebSocketTokenSupport.matchesPath("/ws/dashboard", "/ws/**"));
        assertTrue(WebSocketTokenSupport.matchesPath("/api/ws/dashboard", "/api/ws/**"));
        assertFalse(WebSocketTokenSupport.matchesPath("/api/ws/dashboard", "/ws/**"));
        assertFalse(WebSocketTokenSupport.matchesPath("/workorder/list", "/ws/**"));
    }

    @Test
    void matchesPath_exactAndPrefix() {
        assertTrue(WebSocketTokenSupport.matchesPath("/auth/login", "/auth/login"));
        assertTrue(WebSocketTokenSupport.matchesPath("/auth/login/x", "/auth/login"));
        assertFalse(WebSocketTokenSupport.matchesPath("/auth/logout", "/auth/login"));
        // 前缀误匹配必须避免：/auth/loginXxx 不应命中 /auth/login
        assertFalse(WebSocketTokenSupport.matchesPath("/auth/loginXxx", "/auth/login"));
    }

    @Test
    void extractBearer() {
        assertEquals(JWT, WebSocketTokenSupport.extractBearer("Bearer " + JWT));
        assertEquals(JWT, WebSocketTokenSupport.extractBearer("bearer " + JWT));
        assertNull(WebSocketTokenSupport.extractBearer(JWT));
        assertNull(WebSocketTokenSupport.extractBearer("Basic abc"));
        assertNull(WebSocketTokenSupport.extractBearer("Bearer   "));
        assertNull(WebSocketTokenSupport.extractBearer(null));
    }

    @Test
    void extractQueryToken_handlesEncodingAndNoise() {
        assertEquals(JWT, WebSocketTokenSupport.extractQueryToken("token=" + JWT));
        assertEquals(JWT, WebSocketTokenSupport.extractQueryToken("?a=1&token=" + JWT + "&b=2"));
        assertEquals(JWT, WebSocketTokenSupport.extractQueryToken("TOKEN=" + JWT));
        assertNull(WebSocketTokenSupport.extractQueryToken("a=1"));
        assertNull(WebSocketTokenSupport.extractQueryToken(""));
        assertNull(WebSocketTokenSupport.extractQueryToken(null));
    }

    @Test
    void extractSubProtocolToken_supportsBothConventions() {
        assertEquals(JWT, WebSocketTokenSupport.extractSubProtocolToken("bearer, " + JWT));
        assertEquals(JWT, WebSocketTokenSupport.extractSubProtocolToken("bearer." + JWT));
        assertEquals(JWT, WebSocketTokenSupport.extractSubProtocolToken(JWT));
    }

    @Test
    void extractSubProtocolToken_ignoresProtocolNameAlone() {
        assertNull(WebSocketTokenSupport.extractSubProtocolToken("bearer"));
        assertNull(WebSocketTokenSupport.extractSubProtocolToken(""));
        assertNull(WebSocketTokenSupport.extractSubProtocolToken(null));
        assertNull(WebSocketTokenSupport.extractSubProtocolToken("stomp, mqtt"));
    }
}