package com.mes.auth.controller;

import com.mes.auth.dto.AssignRoleDTO;
import com.mes.auth.dto.UserCreateDTO;
import com.mes.auth.dto.UserUpdateDTO;
import com.mes.auth.entity.User;
import com.mes.auth.mapper.UserMapper;
import com.mes.auth.security.PasswordPolicy;
import com.mes.common.result.Result;
import com.mes.common.security.CurrentUser;
import com.mes.common.security.PermissionService;
import com.mes.common.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 管理员用户管理安全回归测试：密码策略、角色校验、Token 吊销。
 */
class UserControllerSecurityTest {

    private UserMapper userMapper;
    private PermissionService permissionService;
    private UserController controller;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        permissionService = mock(PermissionService.class);
        controller = new UserController(userMapper, permissionService, new PasswordPolicy());
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void createRejectsWeakPassword() {
        when(userMapper.selectByUsername("bob")).thenReturn(null);
        UserCreateDTO dto = new UserCreateDTO();
        dto.setUsername("bob");
        dto.setPassword("123456");

        Result<Void> result = controller.create(dto);

        assertEquals(400, result.getCode());
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    void createRejectsUnknownRole() {
        when(userMapper.selectByUsername("bob")).thenReturn(null);
        when(userMapper.selectRoleIdByCode("GHOST")).thenReturn(null);
        UserCreateDTO dto = new UserCreateDTO();
        dto.setUsername("bob");
        dto.setPassword("Str0ngPass!");
        dto.setRole("GHOST");

        Result<Void> result = controller.create(dto);

        assertEquals(400, result.getCode());
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    void createHashesPasswordAndSetsRoleId() {
        when(userMapper.selectByUsername("bob")).thenReturn(null);
        when(userMapper.selectRoleIdByCode("MANAGER")).thenReturn(2L);
        UserCreateDTO dto = new UserCreateDTO();
        dto.setUsername("bob");
        dto.setPassword("Str0ngPass!");
        dto.setRole("MANAGER");

        Result<Void> result = controller.create(dto);

        assertEquals(200, result.getCode());
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User saved = captor.getValue();
        assertNotEquals("Str0ngPass!", saved.getPassword());
        assertTrue(encoder.matches("Str0ngPass!", saved.getPassword()));
        assertEquals(2L, saved.getRoleId());
        assertEquals("MANAGER", saved.getRole());
        assertEquals(0, saved.getTokenVersion());
        assertEquals(1, saved.getStatus());
    }

    @Test
    void updatePasswordValidatesPolicyAndRevokesTokens() {
        User existing = existingUser();
        when(userMapper.selectById(7L)).thenReturn(existing);

        UserUpdateDTO weak = new UserUpdateDTO();
        weak.setPassword("123456");
        assertEquals(400, controller.update(7L, weak).getCode());
        assertEquals(0, existing.getTokenVersion());
        verify(userMapper, never()).updateById(any(User.class));

        UserUpdateDTO strong = new UserUpdateDTO();
        strong.setPassword("NewStr0ngPass!");
        assertEquals(200, controller.update(7L, strong).getCode());
        assertEquals(1, existing.getTokenVersion());
        assertTrue(encoder.matches("NewStr0ngPass!", existing.getPassword()));
        verify(userMapper).updateById(existing);
        verify(permissionService).evict(7L);
    }

    @Test
    void updateRoleOrDisableRevokesTokens() {
        User existing = existingUser();
        when(userMapper.selectById(7L)).thenReturn(existing);
        when(userMapper.selectRoleIdByCode("MANAGER")).thenReturn(2L);

        UserUpdateDTO disable = new UserUpdateDTO();
        disable.setStatus(0);
        assertEquals(200, controller.update(7L, disable).getCode());
        assertEquals(1, existing.getTokenVersion());
        assertEquals(0, existing.getStatus());

        UserUpdateDTO role = new UserUpdateDTO();
        role.setRole("MANAGER");
        assertEquals(200, controller.update(7L, role).getCode());
        assertEquals(2, existing.getTokenVersion());
        assertEquals(2L, existing.getRoleId());
    }

    @Test
    void assignRoleValidatesRoleAndRevokesTokens() {
        User existing = existingUser();
        when(userMapper.selectById(7L)).thenReturn(existing);
        when(userMapper.selectRoleIdByCode("GHOST")).thenReturn(null);

        AssignRoleDTO ghost = new AssignRoleDTO();
        ghost.setRole("GHOST");
        assertEquals(400, controller.assignRole(7L, ghost).getCode());
        assertEquals(0, existing.getTokenVersion());

        when(userMapper.selectRoleIdByCode("QC")).thenReturn(4L);
        AssignRoleDTO qc = new AssignRoleDTO();
        qc.setRole("QC");
        assertEquals(200, controller.assignRole(7L, qc).getCode());
        assertEquals("QC", existing.getRole());
        assertEquals(4L, existing.getRoleId());
        assertEquals(1, existing.getTokenVersion());
        verify(permissionService).evict(7L);
    }

    @Test
    void deleteRejectsCurrentAccount() {
        UserContext.set(new CurrentUser(1L, "admin", "ADMIN"));
        assertEquals(400, controller.delete(1L).getCode());
        verify(userMapper, never()).deleteById(1L);
    }

    private User existingUser() {
        User u = new User();
        u.setId(7L);
        u.setUsername("alice");
        u.setPassword(encoder.encode("OldStr0ngPass!"));
        u.setRole("USER");
        u.setRoleId(3L);
        u.setStatus(1);
        u.setTokenVersion(0);
        return u;
    }
}
