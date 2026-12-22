package com.mes.common.security;

import com.mes.common.utils.JwtUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;

/**
 * 基于 Redis 的 Token 黑名单实现（登出 / 改密后立即失效）。
 *
 * <p>此前该实现只存在于 mes-auth 的 {@code AuthService} 里，其它服务的
 * {@link TokenAuthFilter} 通过 {@code ObjectProvider} 取不到实现，导致黑名单检查被静默跳过。
 * 现在下沉到 mes-common，任何组件扫描 {@code com.mes.common} 的服务都会自动装配。</p>
 *
 * <p>存储语义（与历史实现保持一致，便于平滑升级）：</p>
 * <ul>
 *     <li>键：{@code auth:blacklist:<sha256(token)>}（存原始 Token 不可取，见哈希规避明文 Key 泄露）</li>
 *     <li>值：{@code "1"}</li>
 *     <li>TTL：Token 的**剩余有效期**，Token 自然过期后黑名单条目自动回收</li>
 * </ul>
 *
 * <p><b>Redis 不可用时的降级策略</b>：黑名单查询降级为「未拉黑」并打 WARN 日志
 * （登录失败计数等业务逻辑在 Redis 宕机时同样降级，保持一致）；写入失败则不影响登出响应。
 * 降级不会静默发生——每次失败都会记录告警日志。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisTokenBlacklistChecker implements TokenBlacklistChecker {

    /** 黑名单 Key 前缀 */
    public static final String TOKEN_BLACKLIST_KEY = "auth:blacklist:";

    private final StringRedisTemplate redisTemplate;
    private final JwtUtils jwtUtils;

    /** Redis 不可用时是否 fail-closed（默认 true：拒绝请求，避免黑名单失效被绕过） */
    @Value("${mes.security.blacklist.fail-closed:true}")
    private boolean failClosed = true;

    /**
     * 将 Token 加入黑名单，TTL 取 Token 的剩余有效期。
     *
     * @param rawToken 原始 JWT（不带 "Bearer " 前缀）
     * @return 是否成功写入
     */
    public boolean blacklist(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return false;
        }
        long ttlMillis;
        try {
            ttlMillis = jwtUtils.getRemainingMillis(rawToken);
        } catch (Exception e) {
            log.warn("Token 已过期或无效，无需加入黑名单: {}", e.getMessage());
            return false;
        }
        if (ttlMillis <= 0) {
            // 已过期的 Token 本就不会通过签名+过期校验，无需拉黑
            return false;
        }
        // TTL 向上取整到秒，避免 1.5s 剩余被截断为 1s 后出现短暂重新生效窗口
        long ttlSeconds = Math.max(1L, (ttlMillis + 999L) / 1000L);
        Duration ttl = Duration.ofSeconds(ttlSeconds);
        try {
            ValueOperations<String, String> ops = redisTemplate.opsForValue();
            ops.set(TOKEN_BLACKLIST_KEY + sha256(rawToken), "1", ttl);
            log.info("Token 已加入黑名单，剩余有效期 {}ms", ttlMillis);
            return true;
        } catch (Exception e) {
            log.warn("Token 加入黑名单失败（Redis 不可用，降级为不阻断请求）: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Token 是否已被拉黑。
     * Redis 不可用时默认 fail-closed（返回 true 拒绝请求，避免登出黑名单失效），
     * 可通过 {@code mes.security.blacklist.fail-closed=false} 显式降级为放行。
     */
    @Override
    public boolean isTokenBlacklisted(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(TOKEN_BLACKLIST_KEY + sha256(token)));
        } catch (Exception e) {
            if (failClosed) {
                log.error("查询 Token 黑名单失败（Redis 不可用，fail-closed 拒绝请求）: {}", e.getMessage());
                return true;
            }
            log.warn("查询 Token 黑名单失败（Redis 不可用，已显式配置降级放行）: {}", e.getMessage());
            return false;
        }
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