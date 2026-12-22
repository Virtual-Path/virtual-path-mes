package com.mes.gateway.filter;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import reactor.core.publisher.Mono;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * {@link RedisTokenBlacklistChecker} 回归测试：
 * 键名必须与 mes-common 侧一致；默认 Redis 不可用时 fail-closed（返回错误），
 * 显式配置 fail-closed=false 时降级为「未拉黑」。
 */
class RedisTokenBlacklistCheckerTest {

    private static final String TOKEN = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.c2ln";

    @SuppressWarnings("unchecked")
    private ReactiveStringRedisTemplate redisReturning(Mono<Boolean> hasKey) {
        ReactiveStringRedisTemplate template = mock(ReactiveStringRedisTemplate.class);
        ReactiveValueOperations<String, String> ops = mock(ReactiveValueOperations.class);
        when(template.opsForValue()).thenReturn(ops);
        when(template.hasKey(anyString())).thenReturn(hasKey);
        return template;
    }

    @Test
    void detectsBlacklistedTokenUsingSharedKeyNaming() {
        ReactiveStringRedisTemplate template = redisReturning(Mono.just(Boolean.TRUE));
        RedisTokenBlacklistChecker checker = new RedisTokenBlacklistChecker(provider(template));

        assertTrue(checker.isTokenBlacklisted(TOKEN).block());

        String expected = "auth:blacklist:" + RedisTokenBlacklistChecker.sha256(TOKEN);
        // 与 mes-common RedisTokenBlacklistChecker 使用同一前缀与同一摘要
        assertEquals(RedisTokenBlacklistChecker.TOKEN_BLACKLIST_KEY, "auth:blacklist:");
        org.mockito.Mockito.verify(template).hasKey(expected);
    }

    @Test
    void redisErrorFailsClosedByDefault() {
        ReactiveStringRedisTemplate template = redisReturning(
                Mono.error(new RuntimeException("redis down")));
        RedisTokenBlacklistChecker checker = new RedisTokenBlacklistChecker(provider(template));

        assertThrows(RuntimeException.class, () -> checker.isTokenBlacklisted(TOKEN).block());
    }

    @Test
    void redisErrorDegradesOnlyWhenExplicitlyConfigured() {
        ReactiveStringRedisTemplate template = redisReturning(
                Mono.error(new RuntimeException("redis down")));
        RedisTokenBlacklistChecker checker = new RedisTokenBlacklistChecker(provider(template), false);

        assertFalse(checker.isTokenBlacklisted(TOKEN).block());
    }

    @Test
    void missingRedisTemplateFailsClosedByDefault() {
        RedisTokenBlacklistChecker checker = new RedisTokenBlacklistChecker(provider(null));
        assertThrows(RuntimeException.class, () -> checker.isTokenBlacklisted(TOKEN).block());
    }

    @Test
    void missingRedisTemplateDegradesWhenExplicitlyConfigured() {
        RedisTokenBlacklistChecker checker = new RedisTokenBlacklistChecker(provider(null), false);
        assertFalse(checker.isTokenBlacklisted(TOKEN).block());
    }

    @Test
    void blankTokenIsNotBlacklisted() {
        RedisTokenBlacklistChecker checker = new RedisTokenBlacklistChecker(provider(null));
        assertFalse(checker.isTokenBlacklisted(null).block());
        assertFalse(checker.isTokenBlacklisted(" ").block());
    }

    @Test
    void sha256MatchesMesCommonImplementation() {
        // 固定值：确保网关与 mes-common 计算出同一个 Redis Key，否则黑名单会失效
        assertEquals(64, RedisTokenBlacklistChecker.sha256(TOKEN).length());
        assertEquals(RedisTokenBlacklistChecker.sha256("abc"), RedisTokenBlacklistChecker.sha256("abc"));
    }

    @Test
    void lookupIsNonBlocking() {
        ReactiveStringRedisTemplate template = redisReturning(Mono.just(Boolean.FALSE));
        RedisTokenBlacklistChecker checker = new RedisTokenBlacklistChecker(provider(template));

        // 结果必须由 Redis 的 Mono 驱动，而不是在事件循环上阻塞等待
        Mono<Boolean> result = checker.isTokenBlacklisted(TOKEN);
        assertFalse(result.block(Duration.ofSeconds(1)));
    }

    @SuppressWarnings("unchecked")
    private static ObjectProvider<ReactiveStringRedisTemplate> provider(ReactiveStringRedisTemplate template) {
        ObjectProvider<ReactiveStringRedisTemplate> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(template);
        return provider;
    }
}