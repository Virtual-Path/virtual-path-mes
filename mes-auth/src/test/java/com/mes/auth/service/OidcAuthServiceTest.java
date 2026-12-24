package com.mes.auth.service;

import com.mes.auth.mapper.UserMapper;
import com.mes.common.exception.BizException;
import com.mes.common.mapper.SysAuditLogMapper;
import com.mes.common.service.AuditService;
import com.mes.common.utils.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OidcAuthServiceTest {

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private OidcAuthService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        service = new OidcAuthService(redisTemplate, mock(JwtUtils.class), mock(UserMapper.class),
                new AuditService(mock(SysAuditLogMapper.class)));
        ReflectionTestUtils.setField(service, "enabled", true);
        ReflectionTestUtils.setField(service, "providerName", "Test IdP");
        ReflectionTestUtils.setField(service, "clientId", "mes-client");
        ReflectionTestUtils.setField(service, "clientSecret", "secret");
        ReflectionTestUtils.setField(service, "authorizationEndpoint", "https://idp.example.test/authorize");
        ReflectionTestUtils.setField(service, "tokenEndpoint", "https://idp.example.test/token");
        ReflectionTestUtils.setField(service, "userinfoEndpoint", "https://idp.example.test/userinfo");
        ReflectionTestUtils.setField(service, "redirectUri", "https://mes.example.test/api/auth/oidc/callback");
        ReflectionTestUtils.setField(service, "scope", "openid profile email");
    }

    @Test
    void publicConfigEnabledWhenConfigured() {
        Map<String, Object> config = service.publicConfig();
        assertEquals(true, config.get("enabled"));
        assertEquals("Test IdP", config.get("providerName"));
    }

    @Test
    void disabledServiceRejectsAuthorize() {
        ReflectionTestUtils.setField(service, "enabled", false);
        assertFalse(service.isEnabled());
        assertEquals(400, assertThrows(BizException.class, () -> service.buildAuthorizeUrl()).getCode());
    }

    @Test
    void buildAuthorizeUrlStoresStateInRedisWithTtl() {
        String url = service.buildAuthorizeUrl();
        assertTrue(url.startsWith("https://idp.example.test/authorize?"));
        assertTrue(url.contains("response_type=code"));
        assertTrue(url.contains("client_id=mes-client"));
        assertTrue(url.contains("redirect_uri=https%3A%2F%2Fmes.example.test%2Fapi%2Fauth%2Foidc%2Fcallback"));
        assertTrue(url.contains("state="));
        verify(valueOps).set(org.mockito.ArgumentMatchers.startsWith("auth:oidc:state:"), eq("1"), any(Duration.class));
    }

    @Test
    void callbackRejectsInvalidOrExpiredState() {
        when(valueOps.get(anyString())).thenReturn(null);
        BizException ex = assertThrows(BizException.class, () -> service.handleCallback("code", "state-1"));
        assertEquals(400, ex.getCode());
        verify(redisTemplate).delete("auth:oidc:state:state-1");
    }
}
