package com.mes.gateway.config;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * 网关限流相关 Bean。
 *
 * <p>README 宣称的「登录限流」此前完全没有实现，这里用 Spring Cloud Gateway 内置的
 * {@code RequestRateLimiter}（token bucket，基于 Redis 共享计数）落地，
 * 不引入任何额外依赖。具体阈值在 {@code application.yml} 中通过
 * {@code RATE_LIMIT_*} 环境变量配置。</p>
 */
@Slf4j
@Configuration
public class RateLimitConfig {

    /** 限流 Key 解析器 Bean 名，application.yml 中以 {@code #{@ipKeyResolver}} 引用 */
    public static final String IP_KEY_RESOLVER_BEAN = "ipKeyResolver";

    /**
     * 按客户端 IP 限流。
     *
     * <p>默认只信任 TCP 对端地址（{@code remoteAddress}）。若网关前置了 Nginx/LB，
     * 需显式把 {@code mes.rate-limit.trust-forwarded-for} 置为 true 才会采信
     * {@code X-Forwarded-For}——默认不采信，避免攻击者伪造该头绕过 IP 限流。</p>
     */
    @Bean(IP_KEY_RESOLVER_BEAN)
    public KeyResolver ipKeyResolver(
            @Value("${mes.rate-limit.trust-forwarded-for:false}") boolean trustForwardedFor) {
        return exchange -> Mono.just(resolveClientIp(exchange.getRequest(), trustForwardedFor));
    }

    /** 解析用于限流的客户端 IP；拿不到时退化为固定串（等价于「同一桶」，偏保守） */
    static String resolveClientIp(ServerHttpRequest request, boolean trustForwardedFor) {
        if (trustForwardedFor) {
            String xff = request.getHeaders().getFirst("X-Forwarded-For");
            if (StringUtils.hasText(xff)) {
                // XFF: client, proxy1, proxy2 ——取第一段
                int comma = xff.indexOf(',');
                String first = (comma > 0 ? xff.substring(0, comma) : xff).trim();
                if (StringUtils.hasText(first)) {
                    return first;
                }
            }
            String realIp = request.getHeaders().getFirst("X-Real-IP");
            if (StringUtils.hasText(realIp)) {
                return realIp.trim();
            }
        }
        InetSocketAddress remote = request.getRemoteAddress();
        if (remote == null || remote.getAddress() == null) {
            log.debug("无法解析客户端地址，限流 Key 使用 unknown");
            return "unknown";
        }
        return remote.getAddress().getHostAddress();
    }
}