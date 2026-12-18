package com.mes.auth.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 服务端密码强度策略。
 *
 * <p>注册接口是公开的（白名单内），此前仅靠 DTO 上的 {@code @NotBlank}，
 * 任何非空字符串都能注册成账号。这里补上服务端强校验：</p>
 * <ul>
 *     <li>最小长度（默认 8 位，上限 32 位）；</li>
 *     <li>必须包含「大写字母 / 小写字母 / 数字 / 特殊字符」四类中的至少 N 类（默认 3 类）；</li>
 *     <li>禁止空白字符与常见弱口令（123456、password 等）。</li>
 * </ul>
 *
 * <p>阈值可通过 {@code mes.security.password.*} 配置，前端校验只能提升体验，<b>不能</b>替代这里的校验。</p>
 */
@Slf4j
@Component
public class PasswordPolicy {

    /** 兜底默认值（配置缺失时使用） */
    public static final int DEFAULT_MIN_LENGTH = 8;
    public static final int DEFAULT_MAX_LENGTH = 32;
    public static final int DEFAULT_MIN_CHAR_CLASSES = 3;

    private static final String SPECIAL_CHARS = "!@#$%^&*()-_=+[]{};:'\",.<>/?\\|`~";

    /** 常见的极弱口令（忽略大小写） */
    private static final java.util.Set<String> WEAK_PASSWORDS = java.util.Set.of(
            "123456", "123456789", "password", "passwd", "admin", "admin123",
            "root", "qwerty", "111111", "abc123", "letmein", "welcome", "mes", "mes123");

    @Value("${mes.security.password.min-length:8}")
    private int minLength = DEFAULT_MIN_LENGTH;

    @Value("${mes.security.password.max-length:32}")
    private int maxLength = DEFAULT_MAX_LENGTH;

    @Value("${mes.security.password.min-char-classes:3}")
    private int minCharClasses = DEFAULT_MIN_CHAR_CLASSES;

    /**
     * 校验密码强度，不通过时抛出带明确原因的异常。
     *
     * @param password 待校验密码
     * @param field    出错时提示的字段名（password / newPassword）
     */
    public void validate(String password, String field) {
        String reason = violationReason(password);
        if (reason != null) {
            log.warn("密码强度校验失败（字段 {}）: {}", field, reason);
            throw new IllegalArgumentException(reason);
        }
    }

    /**
     * 校验密码强度。
     *
     * @param password 待校验密码
     */
    public void validate(String password) {
        validate(password, "password");
    }

    /**
     * 返回违规原因；通过校验返回 null（便于单元测试与前端规则复用）。
     */
    public String violationReason(String password) {
        if (password == null || password.isEmpty()) {
            return "密码不能为空";
        }
        int effectiveMin = minLength > 0 ? minLength : DEFAULT_MIN_LENGTH;
        int effectiveMax = maxLength > 0 ? maxLength : DEFAULT_MAX_LENGTH;
        if (password.length() < effectiveMin) {
            return "密码长度不能少于 " + effectiveMin + " 位";
        }
        if (password.length() > effectiveMax) {
            return "密码长度不能超过 " + effectiveMax + " 位";
        }
        if (password.chars().anyMatch(Character::isWhitespace)) {
            return "密码不能包含空格或空白字符";
        }
        if (WEAK_PASSWORDS.contains(password.toLowerCase())) {
            return "密码过于简单，请使用更复杂的密码";
        }
        int classes = 0;
        if (password.chars().anyMatch(Character::isLowerCase)) {
            classes++;
        }
        if (password.chars().anyMatch(Character::isUpperCase)) {
            classes++;
        }
        if (password.chars().anyMatch(Character::isDigit)) {
            classes++;
        }
        if (password.chars().anyMatch(c -> SPECIAL_CHARS.indexOf(c) >= 0)) {
            classes++;
        }
        int required = minCharClasses > 0 ? minCharClasses : DEFAULT_MIN_CHAR_CLASSES;
        if (classes < required) {
            return "密码必须包含大写字母、小写字母、数字、特殊字符中的至少 " + required + " 类";
        }
        return null;
    }

    /** 是否满足强度要求 */
    public boolean isStrong(String password) {
        return violationReason(password) == null;
    }
}