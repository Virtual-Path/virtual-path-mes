package com.mes.auth.service;

import com.mes.auth.dto.LoginDTO;
import com.mes.auth.dto.RegisterDTO;
import com.mes.auth.dto.UpdatePasswordDTO;
import com.mes.auth.entity.User;
import com.mes.auth.mapper.UserMapper;
import com.mes.auth.security.PasswordPolicy;
import com.mes.common.exception.BizException;
import com.mes.common.security.RedisTokenBlacklistChecker;
import com.mes.common.utils.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link AuthService} 安全回归测试：
 * 用户名枚举防护、黑名单下沉到公共组件、注册口令策略与重复用户名的等价响应。
 */
class AuthServiceSecurityTest {

    private UserMapper userMapper;
    private JwtUtils jwtUtils;
    private StringRedisTemplate redisTemplate;
    private RedisTokenBlacklistChecker blacklist;
    private AuthService authService;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @BeforeEach
    void setUp() {
        userMapper = mock(UserMapper.class);
        jwtUtils = mock(JwtUtils.class);
        redisTemplate = mock(StringRedisTemplate.class);
        blacklist = mock(RedisTokenBlacklistChecker.class);
        @SuppressWarnings("unchecked")
        ValueOperations<String, String> valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);
        when(redisTemplate.opsForValue().get(anyString())).thenReturn(null);

        authService = new AuthService(userMapper, jwtUtils, redisTemplate, blacklist, new PasswordPolicy());
    }

    private User user(String username, String rawPassword) {
        User u = new User();
        u.setId(7L);
        u.setUsername(username);
        u.setPassword(encoder.encode(rawPassword));
        u.setRole("USER");
        return u;
    }

    private LoginDTO login(String username, String password) {
        LoginDTO dto = new LoginDTO();
        dto.setUsername(username);
        dto.setPassword(password);
        return dto;
    }

    // ---------- 用户名枚举 ----------

    @Test
    void unknownUserAndWrongPassword_returnIdenticalCodeAndMessage() {
        when(userMapper.selectByUsername("ghost")).thenReturn(null);
        when(userMapper.selectByUsername("alice")).thenReturn(user("alice", "Str0ngPass!"));

        BizException missing = assertThrows(BizException.class,
                () -> authService.login(login("ghost", "whatever")));
        BizException wrongPassword = assertThrows(BizException.class,
                () -> authService.login(login("alice", "Wr0ngPass!")));

        assertEquals(missing.getCode(), wrongPassword.getCode(),
                "错误码必须一致，否则可用来枚举用户名");
        assertEquals(missing.getMessage(), wrongPassword.getMessage(),
                "错误文案必须一致，否则可用来枚举用户名");
        assertNotEquals(5001, missing.getCode(), "不得返回 USER_NOT_FOUND(5001)");
        assertEquals(5002, missing.getCode());
    }

    // ---------- 黑名单下沉 ----------

    @Test
    void logoutDelegatesToSharedRedisBlacklistChecker() {
        authService.logout("Bearer abc.def.ghi");

        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(blacklist).blacklist(token.capture());
        assertEquals("abc.def.ghi", token.getValue(), "Bearer 前缀必须被剥离");
    }

    // ---------- 注册 ----------

    @Test
    void registerRejectsWeakPassword() {
        RegisterDTO dto = registerDto("bob", "123456");
        BizException ex = assertThrows(BizException.class, () -> authService.register(dto));
        assertEquals(400, ex.getCode());
        // 即使用户名已存在，弱密码也必须先被拒绝（避免用密码强度探测用户名是否存在）
        verify(userMapper, never()).selectByUsername(anyString());
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    void registerDoesNotLeakExistingUsername() {
        when(userMapper.selectByUsername("admin")).thenReturn(user("admin", "Str0ngPass!"));
        RegisterDTO dto = registerDto("admin", "Str0ngPass!");

        boolean created = authService.register(dto);

        assertFalse(created, "用户名重复时应返回 false 而不是抛错");
        verify(userMapper, never()).insert(any(User.class));
    }

    @Test
    void registerStoresBcryptHashNotPlaintext() {
        when(userMapper.selectByUsername("carol")).thenReturn(null);
        RegisterDTO dto = registerDto("carol", "Str0ngPass!");

        assertTrue(authService.register(dto));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(captor.capture());
        User saved = captor.getValue();
        assertNotEquals("Str0ngPass!", saved.getPassword());
        assertTrue(saved.getPassword().startsWith("$2"));
        assertEquals("USER", saved.getRole());
    }

    @Test
    void loginIncludesTokenVersionClaim() {
        User u = user("alice", "Str0ngPass!");
        u.setStatus(1);
        u.setTokenVersion(3);
        when(userMapper.selectByUsername("alice")).thenReturn(u);
        when(jwtUtils.generateToken(any(), anyString(), any())).thenReturn("jwt-token");

        authService.login(login("alice", "Str0ngPass!"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> claimsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(jwtUtils).generateToken(eq(7L), eq("alice"), claimsCaptor.capture());
        assertEquals(3, claimsCaptor.getValue().get("tokenVersion"));
        assertEquals("USER", claimsCaptor.getValue().get("role"));
    }

    @Test
    void changePasswordIncrementsTokenVersionAndRevokesAllTokens() {
        User u = user("alice", "OldPass1!");
        u.setStatus(1);
        u.setTokenVersion(2);
        when(jwtUtils.getUserId("old.token")).thenReturn(7L);
        when(userMapper.selectById(7L)).thenReturn(u);

        UpdatePasswordDTO dto = new UpdatePasswordDTO();
        dto.setOldPassword("OldPass1!");
        dto.setNewPassword("NewPass1!");
        dto.setConfirmPassword("NewPass1!");

        authService.changePassword("old.token", dto);

        assertEquals(3, u.getTokenVersion(), "改密后必须递增 token_version 使全部旧 Token 失效");
        assertTrue(encoder.matches("NewPass1!", u.getPassword()));
        verify(userMapper).updateById(u);
        verify(blacklist).blacklist("old.token");
    }

    private RegisterDTO registerDto(String username, String password) {
        RegisterDTO dto = new RegisterDTO();
        dto.setUsername(username);
        dto.setPassword(password);
        dto.setRealName("测试");
        return dto;
    }
}