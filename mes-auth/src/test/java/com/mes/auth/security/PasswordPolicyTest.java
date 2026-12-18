package com.mes.auth.security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link PasswordPolicy} 单元测试：公开注册接口的服务端密码强度底线。
 */
class PasswordPolicyTest {

    private PasswordPolicy policy;

    @BeforeEach
    void setUp() {
        policy = new PasswordPolicy();
    }

    @Test
    void rejectsShortPassword() {
        assertNotNull(policy.violationReason("Ab1!"));
        assertFalse(policy.isStrong("Ab1!"));
    }

    @Test
    void rejectsLowCharacterVariety() {
        // 只有小写 + 数字 = 2 类，不满足默认 3 类要求
        assertNotNull(policy.violationReason("abcdefgh1234"));
    }

    @Test
    void rejectsWhitespaceAndWeakList() {
        assertNotNull(policy.violationReason("Abc def1!"));
        // "password" 在弱密码黑名单中（忽略大小写匹配）
        assertNotNull(policy.violationReason("password"));
        assertNotNull(policy.violationReason("Password"));
        assertNotNull(policy.violationReason("12345678"));
    }

    @Test
    void rejectsEmptyAndOverlong() {
        assertNotNull(policy.violationReason(null));
        assertNotNull(policy.violationReason(""));
        assertNotNull(policy.violationReason("Aa1!".repeat(20)));
    }

    @Test
    void acceptsStrongPasswords() {
        assertTrue(policy.isStrong("Abcdef1!"));
        assertTrue(policy.isStrong("Zx9#secure"));
        assertNull(policy.violationReason("Zx9#secure"));
    }

    @Test
    void validateThrowsWithReadableMessage() {
        IllegalArgumentException ex =
                assertThrows(IllegalArgumentException.class, () -> policy.validate("123456", "password"));
        assertTrue(ex.getMessage().contains("密码"));
    }
}