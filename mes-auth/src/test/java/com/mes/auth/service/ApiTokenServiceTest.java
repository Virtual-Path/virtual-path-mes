package com.mes.auth.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.auth.dto.ApiTokenCreateDTO;
import com.mes.auth.dto.ApiTokenVO;
import com.mes.auth.entity.User;
import com.mes.auth.mapper.UserMapper;
import com.mes.common.entity.Permission;
import com.mes.common.entity.SysApiToken;
import com.mes.common.exception.BizException;
import com.mes.common.mapper.PermissionMapper;
import com.mes.common.mapper.SysApiTokenMapper;
import com.mes.common.security.ApiTokenSupport;
import com.mes.common.security.CurrentUser;
import com.mes.common.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ApiTokenServiceTest {

    private SysApiTokenMapper tokenMapper;
    private PermissionMapper permissionMapper;
    private UserMapper userMapper;
    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOperations;
    private ApiTokenService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        tokenMapper = mock(SysApiTokenMapper.class);
        permissionMapper = mock(PermissionMapper.class);
        userMapper = mock(UserMapper.class);
        redisTemplate = mock(StringRedisTemplate.class);
        valueOperations = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        service = new ApiTokenService(tokenMapper, permissionMapper, userMapper, redisTemplate, new ObjectMapper());
        UserContext.set(new CurrentUser(1L, "admin", "ADMIN"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    private Permission permission(String code) {
        Permission permission = new Permission();
        permission.setPermissionCode(code);
        permission.setStatus(1);
        permission.setDeleted(0);
        return permission;
    }

    @Test
    void create_generatesHashedTokenWithValidatedScopes() {
        when(permissionMapper.selectList(any())).thenReturn(List.of(permission("dashboard"), permission("device:view")));
        when(tokenMapper.insert(any(SysApiToken.class))).thenAnswer(invocation -> {
            SysApiToken token = invocation.getArgument(0);
            token.setId(10L);
            return 1;
        });

        ApiTokenCreateDTO dto = new ApiTokenCreateDTO();
        dto.setName(" ERP Sync ");
        dto.setScopes(List.of("device:view", "dashboard", "device:view"));
        dto.setExpiresInDays(30);

        ApiTokenVO created = service.create(dto);

        assertNotNull(created.getToken());
        assertTrue(created.getToken().startsWith("mes_pat_"));
        assertEquals(16, created.getTokenPrefix().length());
        assertEquals(List.of("dashboard", "device:view"), created.getScopes());
        assertEquals("1", String.valueOf(created.getOwnerUserId()));
        assertTrue(created.isActive());

        ArgumentCaptor<SysApiToken> captor = ArgumentCaptor.forClass(SysApiToken.class);
        verify(tokenMapper).insert(captor.capture());
        SysApiToken saved = captor.getValue();
        assertEquals("ERP Sync", saved.getName());
        assertEquals(ApiTokenSupport.hash(created.getToken()), saved.getTokenHash());
        assertEquals("dashboard,device:view", saved.getScopes());
        assertTrue(saved.getExpiresAt().isAfter(LocalDateTime.now().plusDays(29)));

        verify(valueOperations).set(
                eq("auth:api-token:" + saved.getTokenHash()),
                anyString(),
                any(Duration.class));
    }

    @Test
    void create_rejectsUnknownScope() {
        when(permissionMapper.selectList(any())).thenReturn(List.of(permission("dashboard")));
        ApiTokenCreateDTO dto = new ApiTokenCreateDTO();
        dto.setName("ERP Sync");
        dto.setScopes(List.of("dashboard", "ghost:scope"));

        BizException ex = assertThrows(BizException.class, () -> service.create(dto));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("ghost:scope"));
    }

    @Test
    void revoke_setsRevokedAtAndDeletesCache() {
        SysApiToken token = new SysApiToken();
        token.setId(10L);
        token.setName("ERP Sync");
        token.setTokenHash("hash");
        token.setDeleted(0);
        when(tokenMapper.selectById(10L)).thenReturn(token);

        service.revoke(10L);

        assertNotNull(token.getRevokedAt());
        verify(tokenMapper).updateById(token);
        verify(redisTemplate).delete("auth:api-token:hash");
    }

    @Test
    void list_returnsMetadataWithoutPlaintextToken() {
        SysApiToken token = new SysApiToken();
        token.setId(10L);
        token.setName("ERP Sync");
        token.setTokenPrefix("mes_pat_abcdefgh");
        token.setTokenHash("hash");
        token.setScopes("dashboard,device:view");
        token.setOwnerUserId(1L);
        token.setExpiresAt(LocalDateTime.now().plusDays(1));
        token.setDeleted(0);
        when(tokenMapper.selectList(any())).thenReturn(List.of(token));
        User owner = new User();
        owner.setId(1L);
        owner.setUsername("admin");
        when(userMapper.selectBatchIds(any())).thenReturn(List.of(owner));

        List<ApiTokenVO> tokens = service.list();

        assertEquals(1, tokens.size());
        assertEquals("admin", tokens.get(0).getOwnerUsername());
        assertEquals(null, tokens.get(0).getToken());
        assertTrue(tokens.get(0).isActive());
    }
}
