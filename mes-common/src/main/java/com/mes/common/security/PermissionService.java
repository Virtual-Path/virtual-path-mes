package com.mes.common.security;

import com.mes.common.entity.Permission;
import com.mes.common.entity.SysUserAuth;
import com.mes.common.mapper.PermissionMapper;
import com.mes.common.mapper.RolePermissionMapper;
import com.mes.common.mapper.SysUserAuthMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * 权限码查询：按 sys_user.role_id → sys_role_permission → sys_permission 解析当前用户权限码，
 * 带本地缓存（默认 5 分钟 TTL + 1000 条上限）。ADMIN 角色视为拥有全部权限。
 *
 * <p>缓存是<b>有界</b>的：写入前会先清理过期条目，若仍超过上限则按插入顺序淘汰最旧的条目。
 * 这样每个不同的 userId 都不会导致缓存无限增长。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PermissionService {

    /** 权限缓存默认有效期（毫秒） */
    public static final long DEFAULT_CACHE_TTL_MS = 5 * 60 * 1000L;

    /** 权限缓存默认最大条目数 */
    public static final int DEFAULT_CACHE_MAX_SIZE = 1000;

    /** 缓存有效期（毫秒），可通过 mes.security.permission-cache.ttl-ms 配置 */
    @Value("${mes.security.permission-cache.ttl-ms:300000}")
    private long cacheTtlMs = DEFAULT_CACHE_TTL_MS;

    /** 缓存最大条目数，可通过 mes.security.permission-cache.max-size 配置 */
    @Value("${mes.security.permission-cache.max-size:1000}")
    private int cacheMaxSize = DEFAULT_CACHE_MAX_SIZE;

    private final SysUserAuthMapper sysUserAuthMapper;
    private final RolePermissionMapper rolePermissionMapper;
    private final PermissionMapper permissionMapper;

    private final Map<Long, CacheEntry> cache = new ConcurrentHashMap<>();

    /** 单调递增序号，用于在超出上限时按写入顺序淘汰最旧条目 */
    private final AtomicLong SEQ = new AtomicLong();

    /**
     * 获取用户拥有的权限码集合（未登录返回空集）
     */
    public Set<String> permissionsOf(Long userId) {
        if (userId == null) {
            return Collections.emptySet();
        }
        CacheEntry entry = cache.get(userId);
        long now = System.currentTimeMillis();
        if (entry != null && entry.expireAt > now) {
            return entry.codes;
        }
        Set<String> codes = loadFromDb(userId);
        putBounded(userId, new CacheEntry(codes, now + ttlMs(), SEQ.incrementAndGet()));
        return codes;
    }

    /**
     * 当前登录用户是否拥有指定权限码；ADMIN 默认放行
     */
    public boolean hasPermission(String permissionCode) {
        CurrentUser user = UserContext.get();
        if (user == null) {
            return false;
        }
        // 以数据库当前角色为准，避免被降级的 ADMIN 继续凭旧 JWT 的 role claim 拥有全部权限
        if ("ADMIN".equalsIgnoreCase(currentRole(user))) {
            return true;
        }
        return permissionsOf(user.getUserId()).contains(permissionCode);
    }

    /**
     * 当前登录用户是否属于指定角色之一（同样优先读取数据库当前角色）
     */
    public boolean hasAnyRole(String... roles) {
        CurrentUser user = UserContext.get();
        if (user == null) {
            return false;
        }
        String role = currentRole(user);
        for (String r : roles) {
            if (r != null && r.equalsIgnoreCase(role)) {
                return true;
            }
        }
        return false;
    }

    private String currentRole(CurrentUser user) {
        try {
            SysUserAuth dbUser = sysUserAuthMapper.selectById(user.getUserId());
            if (dbUser != null && dbUser.getRole() != null) {
                return dbUser.getRole();
            }
        } catch (Exception e) {
            log.warn("查询用户[{}]当前角色失败，回退 JWT 角色: {}", user.getUserId(), e.getMessage());
        }
        return user.getRole();
    }

    /**
     * 清理指定用户的权限缓存（角色/权限变更后调用）
     */
    public void evict(Long userId) {
        if (userId != null) {
            cache.remove(userId);
        }
    }

    /**
     * 清理全部权限缓存（角色权限批量分配/权限码增删后调用）
     */
    public void evictAll() {
        cache.clear();
    }

    private Set<String> loadFromDb(Long userId) {
        try {
            SysUserAuth user = sysUserAuthMapper.selectById(userId);
            if (user == null) {
                return Collections.emptySet();
            }
            if ("ADMIN".equalsIgnoreCase(user.getRole())) {
                return permissionMapper.selectList(null).stream()
                        .map(Permission::getPermissionCode)
                        .filter(c -> c != null && !c.isBlank())
                        .collect(Collectors.toSet());
            }
            if (user.getRoleId() == null) {
                return Collections.emptySet();
            }
            List<Long> permissionIds = rolePermissionMapper.selectPermissionIdsByRoleId(user.getRoleId());
            if (permissionIds == null || permissionIds.isEmpty()) {
                return Collections.emptySet();
            }
            List<Permission> permissions = permissionMapper.selectBatchIds(permissionIds);
            if (permissions == null) {
                return Collections.emptySet();
            }
            return permissions.stream()
                    .map(Permission::getPermissionCode)
                    .filter(c -> c != null && !c.isBlank())
                    .collect(Collectors.toSet());
        } catch (Exception e) {
            log.warn("查询用户[{}]权限失败: {}", userId, e.getMessage());
            return Collections.emptySet();
        }
    }

    private record CacheEntry(Set<String> codes, long expireAt, long seq) {
    }

    private long ttlMs() {
        return cacheTtlMs > 0 ? cacheTtlMs : DEFAULT_CACHE_TTL_MS;
    }

    private int maxSize() {
        return cacheMaxSize > 0 ? cacheMaxSize : DEFAULT_CACHE_MAX_SIZE;
    }

    /**
     * 有界写入：先清理过期条目，仍超限时按「最早写入」顺序淘汰，保证缓存不会无限增长。
     */
    private void putBounded(Long userId, CacheEntry entry) {
        int max = maxSize();
        if (cache.size() >= max) {
            long now = System.currentTimeMillis();
            // 1) 优先清理已过期条目
            cache.entrySet().removeIf(e -> e.getValue().expireAt <= now);
            // 2) 仍超限则按 CacheEntry 的写入序号（创建顺序）淘汰最旧的若干条
            while (cache.size() >= max) {
                Long oldestKey = null;
                long oldestSeq = Long.MAX_VALUE;
                for (Map.Entry<Long, CacheEntry> e : cache.entrySet()) {
                    if (e.getValue().seq < oldestSeq) {
                        oldestSeq = e.getValue().seq;
                        oldestKey = e.getKey();
                    }
                }
                if (oldestKey == null || cache.remove(oldestKey) == null) {
                    break;
                }
            }
            log.debug("权限缓存达到上限 {}，已淘汰部分条目", max);
        }
        cache.put(userId, entry);
    }
}