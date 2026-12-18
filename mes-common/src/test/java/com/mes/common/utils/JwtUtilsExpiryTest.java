package com.mes.common.utils;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link JwtUtils#isTokenExpired(String)} 回归测试：
 * 无效 / 被篡改 / 跨密钥 / 空值的 Token 都必须返回 true，而<b>不是</b>抛异常。
 */
class JwtUtilsExpiryTest {

    private static final String SECRET = "UnitTestJwtSecret-AtLeast-32-Characters-Long!";
    private static final String OTHER_SECRET = "AnotherUnitTestSecret-AtLeast-32-Characters!";

    private JwtUtils jwtUtils;

    @BeforeEach
    void setUp() throws Exception {
        jwtUtils = new JwtUtils();
        setField(jwtUtils, "secret", SECRET);
        setField(jwtUtils, "expiration", 3_600_000L);
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field f = JwtUtils.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private String tokenWithExpiry(String secret, long expiresAtMillis) {
        return Jwts.builder()
                .subject("1")
                .claim("username", "alice")
                .claims(new HashMap<String, Object>())
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(expiresAtMillis))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    @Test
    void validTokenIsNotExpired() {
        Map<String, Object> claims = new HashMap<>();
        claims.put("role", "USER");
        assertFalse(jwtUtils.isTokenExpired(jwtUtils.generateToken(1L, "alice", claims)));
    }

    @Test
    void expiredTokenReturnsTrue() {
        String expired = tokenWithExpiry(SECRET, System.currentTimeMillis() - 60_000);
        assertTrue(jwtUtils.isTokenExpired(expired));
    }

    @Test
    void invalidOrForeignTokenReturnsTrueInsteadOfThrowing() {
        assertTrue(jwtUtils.isTokenExpired(null));
        assertTrue(jwtUtils.isTokenExpired(""));
        assertTrue(jwtUtils.isTokenExpired("   "));
        assertTrue(jwtUtils.isTokenExpired("not-a-jwt"));
        // 其它密钥签发的 Token：验签失败 -> 视为已过期，不抛异常
        assertTrue(jwtUtils.isTokenExpired(tokenWithExpiry(OTHER_SECRET, System.currentTimeMillis() + 60_000)));
    }

    @Test
    void tamperedTokenReturnsTrue() {
        String token = tokenWithExpiry(SECRET, System.currentTimeMillis() + 60_000);
        String tampered = token.substring(0, token.length() - 4) + "AAAA";
        assertTrue(jwtUtils.isTokenExpired(tampered));
    }
}