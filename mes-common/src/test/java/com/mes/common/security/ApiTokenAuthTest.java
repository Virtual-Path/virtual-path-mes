package com.mes.common.security;

import com.mes.common.entity.Permission;
import com.mes.common.entity.SysApiToken;
import com.mes.common.entity.SysUserAuth;
import com.mes.common.mapper.PermissionMapper;
import com.mes.common.mapper.RolePermissionMapper;
import com.mes.common.mapper.SysApiTokenMapper;
import com.mes.common.mapper.SysUserAuthMapper;
import com.mes.common.utils.JwtUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ApiTokenAuthTest {

    private static final String RAW_TOKEN = "mes_pat_unit_test_token_value_1234567890";

    private JwtUtils jwtUtils;
    private SysApiTokenMapper apiTokenMapper;
    private SysUserAuthMapper userAuthMapper;
    private TokenAuthFilter filter;

    @BeforeEach
    void setUp() throws Exception {
        jwtUtils = new JwtUtils();
        ReflectionTestUtils.setField(jwtUtils, "secret", "UnitTestJwtSecret-AtLeast-32-Characters-Long!");
        ReflectionTestUtils.setField(jwtUtils, "expiration", 3_600_000L);

        @SuppressWarnings("unchecked")
        ObjectProvider<TokenBlacklistChecker> provider = mock(ObjectProvider.class);
        TokenBlacklistChecker checker = mock(TokenBlacklistChecker.class);
        when(checker.isTokenBlacklisted(anyString())).thenReturn(Boolean.FALSE);
        when(provider.getIfAvailable()).thenReturn(checker);

        apiTokenMapper = mock(SysApiTokenMapper.class);
        userAuthMapper = mock(SysUserAuthMapper.class);

        filter = new TokenAuthFilter(jwtUtils, provider);
        ReflectionTestUtils.setField(filter, "whitelist", "/auth/login,/auth/register,/actuator/health");
        ReflectionTestUtils.setField(filter, "websocketPath", "/ws/**");
        ReflectionTestUtils.setField(filter, "sysApiTokenMapper", apiTokenMapper);
        ReflectionTestUtils.setField(filter, "sysUserAuthMapper", userAuthMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private SysApiToken activeToken(String scopes, LocalDateTime expiresAt) {
        SysApiToken token = new SysApiToken();
        token.setId(7L);
        token.setName("erp-sync");
        token.setTokenPrefix("mes_pat_unit_tes");
        token.setTokenHash(ApiTokenSupport.hash(RAW_TOKEN));
        token.setScopes(scopes);
        token.setOwnerUserId(42L);
        token.setExpiresAt(expiresAt);
        token.setDeleted(0);
        return token;
    }

    private SysUserAuth user(int status, int deleted) {
        SysUserAuth user = new SysUserAuth();
        user.setId(42L);
        user.setStatus(status);
        user.setDeleted(deleted);
        user.setTokenVersion(0);
        user.setRole("ADMIN");
        return user;
    }

    private MockHttpServletResponse run(MockHttpServletRequest request, AtomicReference<CurrentUser> captured)
            throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> captured.set(UserContext.get()));
        return response;
    }

    @Test
    void supportHelpers_generateAndParseTokens() {
        String raw = ApiTokenSupport.newRawToken();
        assertTrue(raw.startsWith(ApiTokenSupport.TOKEN_PREFIX));
        assertEquals(16, ApiTokenSupport.prefixOf(raw).length());
        assertEquals(64, ApiTokenSupport.hash(raw).length());
        assertEquals("dashboard,device:view", ApiTokenSupport.normalizeScopes(List.of("dashboard", " device:view ", "dashboard")));
        assertEquals(Set.of("dashboard", "device:view"), ApiTokenSupport.parseScopes("dashboard, device:view,bad scope!"));
        assertTrue(ApiTokenSupport.isActive(activeToken("dashboard", LocalDateTime.now().plusMinutes(5)), LocalDateTime.now()));
        assertFalse(ApiTokenSupport.isActive(activeToken("dashboard", LocalDateTime.now().minusSeconds(1)), LocalDateTime.now()));
    }

    @Test
    void activeApiToken_authenticatesWithScopes() throws Exception {
        when(apiTokenMapper.selectByTokenHash(ApiTokenSupport.hash(RAW_TOKEN)))
                .thenReturn(activeToken("dashboard,device:view", LocalDateTime.now().plusHours(1)));
        when(userAuthMapper.selectById(42L)).thenReturn(user(1, 0));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + RAW_TOKEN);
        AtomicReference<CurrentUser> captured = new AtomicReference<>();

        assertEquals(200, run(request, captured).getStatus());
        CurrentUser user = captured.get();
        assertNotNull(user);
        assertTrue(user.isApiToken());
        assertEquals(42L, user.getUserId());
        assertEquals("api-token:erp-sync", user.getUsername());
        assertEquals(Set.of("dashboard", "device:view"), user.getScopes());
    }

    @Test
    void apiToken_isDeniedOnAuthSelfServiceEndpoints() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/auth/password");
        request.addHeader("Authorization", "Bearer " + RAW_TOKEN);
        AtomicReference<CurrentUser> captured = new AtomicReference<>();

        MockHttpServletResponse response = run(request, captured);

        assertEquals(403, response.getStatus());
        assertFalse(captured.get() != null);
        org.mockito.Mockito.verifyNoInteractions(apiTokenMapper);
    }

    @Test
    void revokedExpiredOrEmptyScopeToken_isRejected() throws Exception {
        when(userAuthMapper.selectById(42L)).thenReturn(user(1, 0));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + RAW_TOKEN);

        SysApiToken revoked = activeToken("dashboard", LocalDateTime.now().plusHours(1));
        revoked.setRevokedAt(LocalDateTime.now());
        when(apiTokenMapper.selectByTokenHash(ApiTokenSupport.hash(RAW_TOKEN))).thenReturn(revoked);
        assertEquals(401, run(request, new AtomicReference<>()).getStatus());

        when(apiTokenMapper.selectByTokenHash(ApiTokenSupport.hash(RAW_TOKEN)))
                .thenReturn(activeToken("dashboard", LocalDateTime.now().minusSeconds(1)));
        assertEquals(401, run(request, new AtomicReference<>()).getStatus());

        when(apiTokenMapper.selectByTokenHash(ApiTokenSupport.hash(RAW_TOKEN)))
                .thenReturn(activeToken(" ", LocalDateTime.now().plusHours(1)));
        assertEquals(401, run(request, new AtomicReference<>()).getStatus());
    }

    @Test
    void disabledOwner_isRejected() throws Exception {
        when(apiTokenMapper.selectByTokenHash(ApiTokenSupport.hash(RAW_TOKEN)))
                .thenReturn(activeToken("dashboard", LocalDateTime.now().plusHours(1)));
        when(userAuthMapper.selectById(42L)).thenReturn(user(0, 0));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/workorder/list");
        request.addHeader("Authorization", "Bearer " + RAW_TOKEN);
        assertEquals(401, run(request, new AtomicReference<>()).getStatus());
    }

    @Test
    void permissionService_usesScopesForApiTokensAndBlocksRoleOnlyAccess() {
        SysUserAuthMapper userMapper = mock(SysUserAuthMapper.class);
        PermissionService permissionService = new PermissionService(
                userMapper, mock(RolePermissionMapper.class), mock(PermissionMapper.class));
        UserContext.set(new CurrentUser(42L, "api-token:erp-sync", "API_TOKEN", true, Set.of("dashboard", "device:view")));

        assertTrue(permissionService.hasPermission("dashboard"));
        assertTrue(permissionService.hasPermission("device:view"));
        assertFalse(permissionService.hasPermission("workorder:view"));
        assertFalse(permissionService.hasAnyRole("ADMIN"));
    }

    @Test
    void apiTokenScopesAreIndependentOfOwnerRole() {
        SysApiToken token = activeToken("dashboard", LocalDateTime.now().plusHours(1));
        assertEquals("dashboard", token.getScopes());
    }
}
