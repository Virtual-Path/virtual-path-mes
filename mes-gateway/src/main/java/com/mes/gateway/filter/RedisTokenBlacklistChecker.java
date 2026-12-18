package com.mes.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 基于 Redis 的响应式 Token 黑名单实现。
 *
 * <p>键名与 TTL 语义必须与 {@code mes-auth} 侧写入的
 * {@code com.mes.common.security.RedisTokenBlacklistChecker} 保持一致：
 * {@code auth:blacklist:<sha256(token)>}，TTL = Token 剩余有效期。</p>
 *
 * <p><b>Redis 不可用时的行为（显式约定）</b>：降级为「未拉黑」，放行请求并输出 WARN。
 * 与项目内既有降级口径（登录失败计数、黑名单写入）一致，同时通过
 * {@link #WARN_INTERVAL_MILLIS} 节流避免 Redis 宕机时刷屏——降级绝不静默。</p>
 */
@Slf4j
@Component
public class RedisTokenBlacklistChecker implements TokenBlacklistChecker {

    /** 黑名单 Key 前缀，必须与 mes-common 的实现保持一致 */
    public static final String TOKEN_BLACKLIST_KEY = "auth:blacklist:";

    /** 降级告警的最小间隔（毫秒），避免 Redis 故障期间日志刷屏 */
    private static final long WARN_INTERVAL_MILLIS = 10_000L;

    private final ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider;

    private final AtomicLong lastWarnAt = new AtomicLong(0);

    public RedisTokenBlacklistChecker(ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider) {
        this.redisTemplateProvider = redisTemplateProvider;
    }

    @Override
    public Mono<Boolean> isTokenBlacklisted(String token) {
        if (token == null || token.isBlank()) {
            return Mono.just(Boolean.FALSE);
        }
        ReactiveStringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        if (redisTemplate == null) {
            warnThrottled("网关未装配 ReactiveStringRedisTemplate，跳过 Token 黑名单检查");
            return Mono.just(Boolean.FALSE);
        }
        return redisTemplate.hasKey(TOKEN_BLACKLIST_KEY + sha256(token))
                .onErrorResume(e -> {
                    warnThrottled("查询 Token 黑名单失败（Redis 不可用，降级为不阻断请求）: " + e.getMessage());
                    return Mono.just(Boolean.FALSE);
                })
                .defaultIfEmpty(Boolean.FALSE);
    }

    private void warnThrottled(String message) {
        long now = System.currentTimeMillis();
        long last = lastWarnAt.get();
        if (now - last < WARN_INTERVAL_MILLIS || !lastWarnAt.compareAndSet(last, now)) {
            return;
        }
        log.warn(message);
    }

    /** 计算 Redis Key 使用的 SHA-256 十六进制摘要（摘要算法不可用时退化为 hashCode） */
    static String sha256(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (Exception e) {
            return String.valueOf(input.hashCode());
        }
    }
}