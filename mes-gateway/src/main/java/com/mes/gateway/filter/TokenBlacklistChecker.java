package com.mes.gateway.filter;

import reactor.core.publisher.Mono;

/**
 * 网关侧的 Token 黑名单检查（响应式版本）。
 *
 * <p>网关是 WebFlux 应用，必须以 {@link Mono} 形式异步查询 Redis，
 * 绝不能在 Netty 事件循环线程上阻塞调用 {@code StringRedisTemplate}。</p>
 *
 * <p>实现类由 {@code com.mes.gateway} 组件扫描装配；未装配时过滤器会跳过黑名单检查
 * （并记录一次告警），不会静默失效。</p>
 */
public interface TokenBlacklistChecker {

    /**
     * 查询 Token 是否已被拉黑。
     *
     * @param token 原始 JWT（不带 "Bearer " 前缀）
     * @return 是否已拉黑；Redis 不可用时降级返回 {@code false}
     */
    Mono<Boolean> isTokenBlacklisted(String token);
}