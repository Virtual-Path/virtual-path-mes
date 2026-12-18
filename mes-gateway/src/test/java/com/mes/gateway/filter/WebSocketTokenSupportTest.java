package com.mes.gateway.filter;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 网关侧 {@link WebSocketTokenSupport} 单元测试。
 */
class WebSocketTokenSupportTest {

    private static final String JWT = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln";

    @Test
    void matchesPath_supportsWildcardSuffix() {
        assertTrue(WebSocketTokenSupport.matchesPath("/api/ws/dashboard", "/api/ws/**"));
        assertFalse(WebSocketTokenSupport.matchesPath("/api/ws/dashboard", "/ws/**"));
        assertFalse(WebSocketTokenSupport.matchesPath("/api/workorder/list", "/api/ws/**"));
    }

    @Test
    void extractBearer() {
        assertEquals(JWT, WebSocketTokenSupport.extractBearer("Bearer " + JWT));
        assertNull(WebSocketTokenSupport.extractBearer(JWT));
        assertNull(WebSocketTokenSupport.extractBearer(null));
    }

    @Test
    void extractQueryToken() {
        assertEquals(JWT, WebSocketTokenSupport.extractQueryToken("token=" + JWT));
        assertEquals(JWT, WebSocketTokenSupport.extractQueryToken("?x=1&token=" + JWT));
        assertNull(WebSocketTokenSupport.extractQueryToken("x=1"));
        assertNull(WebSocketTokenSupport.extractQueryToken(null));
    }

    @Test
    void extractSubProtocolToken() {
        assertEquals(JWT, WebSocketTokenSupport.extractSubProtocolToken("bearer, " + JWT));
        assertEquals(JWT, WebSocketTokenSupport.extractSubProtocolToken("bearer." + JWT));
        assertNull(WebSocketTokenSupport.extractSubProtocolToken("bearer"));
        assertNull(WebSocketTokenSupport.extractSubProtocolToken(null));
    }
}