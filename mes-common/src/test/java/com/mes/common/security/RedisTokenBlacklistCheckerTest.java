package com.mes.common.security;

import com.mes.common.utils.JwtUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.lang.reflect.Field;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link RedisTokenBlacklistChecker} 回归测试。
 *
 * <p>覆盖：黑名单写入后能被检出、键名与 TTL 语义（TTL = Token 剩余有效期）、
 * Redis 不可用时降级放行且不抛异常。</p>
 */
class RedisTokenBlacklistCheckerTest {

    private static final String SECRET = "UnitTestJwtSecret-AtLeast-32-Characters-Long!";

    private StringRedisTemplate redisTemplate;
    private ValueOperations<String, String> valueOps;
    private JwtUtils jwtUtils;
    private RedisTokenBlacklistChecker checker;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() throws Exception {
        redisTemplate = mock(StringRedisTemplate.class);
        valueOps = mock(ValueOperations.class);
        when(redisTemplate.opsForValue()).thenReturn(valueOps);

        jwtUtils = new JwtUtils();
        setField(jwtUtils, "secret", SECRET);
        setField(jwtUtils, "expiration", 3_600_000L);

        checker = new RedisTokenBlacklistChecker(redisTemplate, jwtUtils);
    }

    private void setField(Object target, String name, Object value) throws Exception {
        Field f = JwtUtils.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(target, value);
    }

    private String newToken(Long ttlMillis) throws Exception {
        JwtUtils shortLived = new JwtUtils();
        setField(shortLived, "secret", SECRET);
        setField(shortLived, "expiration", ttlMillis);
        Map<String, Object> claims = new HashMap<>();
        claims.put("role", "USER");
        return shortLived.generateToken(7L, "tester", claims);
    }

    @Test
    void blacklist_writesSha256KeyWithRemainingLifetimeAsTtl() throws Exception {
        String token = newToken(120_000L); // 剩余约 120s

        assertTrue(checker.blacklist(token));

        long remaining = jwtUtils.getRemainingMillis(token);
        long expectedTtlSeconds = Math.max(1, (remaining + 999) / 1000);
        String expectedKey = RedisTokenBlacklistChecker.TOKEN_BLACKLIST_KEY + RedisTokenBlacklistChecker.sha256(token);
        verify(valueOps).set(eq(expectedKey), eq("1"), eq(Duration.ofSeconds(expectedTtlSeconds)));
        // 键名必须是前缀 + 摘要，绝不能出现明文 Token
        assertTrue(expectedKey.startsWith("auth:blacklist:"));
        assertFalse(expectedKey.contains(token));
    }

    @Test
    void blacklist_skipsTokensWithoutRemainingLifetime() {
        assertFalse(checker.blacklist(null));
        assertFalse(checker.blacklist("  "));
    }

    @Test
    void isTokenBlacklisted_detectsBlacklistedToken() throws Exception {
        String token = newToken(60_000L);
        String key = RedisTokenBlacklistChecker.TOKEN_BLACKLIST_KEY + RedisTokenBlacklistChecker.sha256(token);
        when(redisTemplate.hasKey(key)).thenReturn(Boolean.TRUE);

        assertTrue(checker.isTokenBlacklisted(token));

        checker.blacklist(token);
        verify(redisTemplate).hasKey(key);
    }

    @Test
    void isTokenBlacklisted_falseForUnknownToken() throws Exception {
        when(redisTemplate.hasKey(anyString())).thenReturn(Boolean.FALSE);
        assertFalse(checker.isTokenBlacklisted(newToken(60_000L)));
        assertFalse(checker.isTokenBlacklisted(null));
    }

    @Test
    void redisDown_failsClosedByDefault() throws Exception {
        String token = newToken(60_000L);
        when(redisTemplate.hasKey(anyString()))
                .thenThrow(new RedisConnectionFailureException("redis down"));
        // 默认 fail-closed：Redis 不可用时拒绝（返回 true），避免登出黑名单被绕过
        assertTrue(checker.isTokenBlacklisted(token));

        when(redisTemplate.opsForValue()).thenThrow(new RedisConnectionFailureException("redis down"));
        assertFalse(checker.blacklist(token));
    }

    @Test
    void redisDown_degradesOnlyWhenExplicitlyConfigured() throws Exception {
        org.springframework.test.util.ReflectionTestUtils.setField(checker, "failClosed", false);
        String token = newToken(60_000L);
        when(redisTemplate.hasKey(anyString()))
                .thenThrow(new RedisConnectionFailureException("redis down"));
        assertFalse(checker.isTokenBlacklisted(token));
    }

    @Test
    void sha256_isStableAndHexEncoded() {
        String a = RedisTokenBlacklistChecker.sha256("abc");
        assertEquals(a, RedisTokenBlacklistChecker.sha256("abc"));
        assertEquals(64, a.length());
        assertFalse(a.equals(RedisTokenBlacklistChecker.sha256("abd")));
    }

    @Test
    void checkerIsUsableThroughTheTokenBlacklistCheckerInterface() {
        // 关键回归点：实现必须挂在 TokenBlacklistChecker 接口上，
        // 否则各服务的 TokenAuthFilter 通过 ObjectProvider 取不到实现，黑名单检查会被静默跳过。
        TokenBlacklistChecker viaInterface = checker;
        when(redisTemplate.hasKey(anyString())).thenReturn(Boolean.TRUE);
        assertTrue(viaInterface.isTokenBlacklisted("some.token.value"));
    }
}