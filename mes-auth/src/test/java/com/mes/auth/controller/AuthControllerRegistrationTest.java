package com.mes.auth.controller;

import com.mes.auth.dto.RegisterDTO;
import com.mes.auth.service.AuthService;
import com.mes.common.exception.BizException;
import com.mes.common.security.PermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * 公开注册默认关闭的回归测试。
 */
class AuthControllerRegistrationTest {

    private AuthService authService;
    private AuthController controller;

    @BeforeEach
    void setUp() {
        authService = mock(AuthService.class);
        controller = new AuthController(authService, mock(PermissionService.class));
    }

    private RegisterDTO dto() {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername("newuser");
        dto.setPassword("Str0ngPass!");
        dto.setRealName("New User");
        return dto;
    }

    @Test
    void registerIsDisabledByDefault() {
        BizException ex = assertThrows(BizException.class, () -> controller.register(dto()));
        assertEquals(403, ex.getCode());
        verify(authService, never()).register(any());
    }

    @Test
    void registerWorksOnlyWhenExplicitlyEnabled() {
        ReflectionTestUtils.setField(controller, "registrationEnabled", true);
        assertEquals(200, controller.register(dto()).getCode());
        verify(authService).register(any());
    }
}
