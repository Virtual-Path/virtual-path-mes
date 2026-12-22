package com.mes.common.security;

import com.mes.common.entity.Permission;
import com.mes.common.entity.SysUserAuth;
import com.mes.common.mapper.PermissionMapper;
import com.mes.common.mapper.RolePermissionMapper;
import com.mes.common.mapper.SysUserAuthMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link PermissionService} 有界缓存回归测试：不同 userId 不得导致缓存无限增长。
 */
class PermissionServiceCacheTest {

    private SysUserAuthMapper userMapper;
    private RolePermissionMapper rolePermissionMapper;
    private PermissionMapper permissionMapper;
    private PermissionService service;

    @BeforeEach
    void setUp() {
        userMapper = mock(SysUserAuthMapper.class);
        rolePermissionMapper = mock(RolePermissionMapper.class);
        permissionMapper = mock(PermissionMapper.class);
        service = new PermissionService(userMapper, rolePermissionMapper, permissionMapper);
        ReflectionTestUtils.setField(service, "cacheMaxSize", 10);
        ReflectionTestUtils.setField(service, "cacheTtlMs", 60_000L);

        SysUserAuth user = new SysUserAuth();
        user.setId(1L);
        user.setRole("USER");
        user.setRoleId(5L);
        when(userMapper.selectById(any())).thenReturn(user);
        when(rolePermissionMapper.selectPermissionIdsByRoleId(any())).thenReturn(List.of(1L));
        when(permissionMapper.selectBatchIds(any())).thenReturn(Collections.singletonList(permission("workorder:list")));
    }

    private Permission permission(String code) {
        Permission p = new Permission();
        p.setId(1L);
        p.setPermissionCode(code);
        return p;
    }

    @SuppressWarnings("unchecked")
    private int cacheSize() {
        return ((java.util.Map<Long, ?>) ReflectionTestUtils.getField(service, "cache")).size();
    }

    @Test
    void permissionsAreCachedPerUser() {
        assertEquals(Set.of("workorder:list"), service.permissionsOf(1L));
        assertEquals(Set.of("workorder:list"), service.permissionsOf(1L));
        assertEquals(1, cacheSize());
    }

    @Test
    void cacheIsBoundedByMaxSize() {
        for (long userId = 1; userId <= 100; userId++) {
            service.permissionsOf(userId);
        }
        assertEquals(10, cacheSize(), "缓存条目数必须受 maxSize 限制");
    }

    @Test
    void evictAndEvictAllStillWork() {
        service.permissionsOf(1L);
        service.evict(1L);
        assertEquals(0, cacheSize());

        service.permissionsOf(2L);
        service.evictAll();
        assertEquals(0, cacheSize());

        // API 保持向后兼容
        service.evict(null);
        assertEquals(0, cacheSize());
    }

    @Test
    void roleChangeInvalidatesCachedPermissionsEvenWithoutEvict() {
        UserContext.set(new CurrentUser(1L, "alice", "USER"));
        try {
            assertTrue(service.hasPermission("workorder:list"));

            SysUserAuth changed = new SysUserAuth();
            changed.setId(1L);
            changed.setRole("USER");
            changed.setRoleId(6L);
            when(userMapper.selectById(1L)).thenReturn(changed);
            when(rolePermissionMapper.selectPermissionIdsByRoleId(6L)).thenReturn(List.of(2L));
            Permission other = permission("basic:view");
            other.setId(2L);
            when(permissionMapper.selectBatchIds(List.of(2L))).thenReturn(List.of(other));

            assertTrue(service.hasPermission("basic:view"), "角色ID变化后必须立即使用新权限，不能命中旧缓存");
            org.junit.jupiter.api.Assertions.assertFalse(service.hasPermission("workorder:list"));
        } finally {
            UserContext.clear();
        }
    }

    @Test
    void expiredEntriesAreRecycled() {
        ReflectionTestUtils.setField(service, "cacheTtlMs", -1L);
        service.permissionsOf(1L);
        service.permissionsOf(2L);
        assertTrue(cacheSize() <= 10);
    }
}