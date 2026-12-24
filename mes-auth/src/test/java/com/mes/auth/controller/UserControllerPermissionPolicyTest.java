package com.mes.auth.controller;

import com.mes.auth.dto.UserPermissionPolicyDTO;
import com.mes.auth.entity.User;
import com.mes.auth.mapper.UserMapper;
import com.mes.auth.security.PasswordPolicy;
import com.mes.common.entity.Permission;
import com.mes.common.entity.SysUserPermission;
import com.mes.common.mapper.PermissionMapper;
import com.mes.common.mapper.SysUserPermissionMapper;
import com.mes.common.result.Result;
import com.mes.common.security.PermissionService;
import com.mes.common.security.CurrentUser;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserControllerPermissionPolicyTest {

    private UserMapper userMapper;
    private PermissionService permissionService;
    private SysUserPermissionMapper overrideMapper;
    private UserController controller;

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        permissionService = mock(PermissionService.class);
        overrideMapper = mock(SysUserPermissionMapper.class);
        controller = new UserController(userMapper, permissionService, new PasswordPolicy());
        ReflectionTestUtils.setField(controller, "sysUserPermissionMapper", overrideMapper);
        PermissionMapper permissionMapper = mock(PermissionMapper.class);
        Permission p = new Permission();
        p.setPermissionCode("device:view");
        when(permissionMapper.selectList(null)).thenReturn(List.of(p));
        ReflectionTestUtils.setField(controller, "permissionMapper", permissionMapper);
        ReflectionTestUtils.setField(controller, "auditService",
                new AuditService(mock(com.mes.common.mapper.SysAuditLogMapper.class)));
        UserContext.set(new CurrentUser(1L, "admin", "ADMIN"));
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void savePermissionOverrides_replacesRowsAndEvictsCache() {
        User user = new User();
        user.setId(7L);
        when(userMapper.selectById(7L)).thenReturn(user);
        UserPermissionPolicyDTO dto = new UserPermissionPolicyDTO();
        UserPermissionPolicyDTO.OverrideItem allow = new UserPermissionPolicyDTO.OverrideItem();
        allow.setPermissionCode("device:view");
        allow.setEffect("ALLOW");
        dto.setOverrides(List.of(allow));

        Result<Void> result = controller.savePermissionOverrides(7L, dto);

        assertEquals(200, result.getCode());
        verify(overrideMapper).delete(any());
        verify(overrideMapper, times(1)).insert(any(SysUserPermission.class));
        verify(permissionService).evict(7L);
    }

    @Test
    void savePermissionOverrides_rejectsUnknownPermissionCode() {
        User user = new User();
        user.setId(7L);
        when(userMapper.selectById(7L)).thenReturn(user);
        UserPermissionPolicyDTO dto = new UserPermissionPolicyDTO();
        UserPermissionPolicyDTO.OverrideItem deny = new UserPermissionPolicyDTO.OverrideItem();
        deny.setPermissionCode("ghost:perm");
        deny.setEffect("DENY");
        dto.setOverrides(List.of(deny));

        Result<Void> result = controller.savePermissionOverrides(7L, dto);

        assertEquals(400, result.getCode());
    }
}
