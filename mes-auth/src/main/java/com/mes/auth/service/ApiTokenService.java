package com.mes.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.auth.dto.ApiTokenCreateDTO;
import com.mes.auth.dto.ApiTokenVO;
import com.mes.auth.entity.User;
import com.mes.auth.mapper.UserMapper;
import com.mes.common.entity.Permission;
import com.mes.common.entity.SysApiToken;
import com.mes.common.exception.BizException;
import com.mes.common.exception.ErrorCode;
import com.mes.common.mapper.PermissionMapper;
import com.mes.common.mapper.SysApiTokenMapper;
import com.mes.common.security.ApiTokenSupport;
import com.mes.common.security.AuditLog;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Scoped API token lifecycle service.
 *
 * <p>Plaintext tokens are returned once on creation; only SHA-256 hashes are persisted.
 * Active token metadata is cached in Redis under {@code auth:api-token:<hash>} for the
 * reactive gateway, while Java services always validate the database row.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ApiTokenService {

    private static final int DEFAULT_EXPIRES_DAYS = 90;
    private static final int MAX_EXPIRES_DAYS = 3650;
    private static final int MAX_SCOPES = 50;

    private final SysApiTokenMapper apiTokenMapper;
    private final PermissionMapper permissionMapper;
    private final UserMapper userMapper;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private AuditService auditService;

    @Transactional
    public ApiTokenVO create(ApiTokenCreateDTO dto) {
        if (dto == null) {
            throw new BizException(400, "令牌信息不能为空");
        }
        String name = normalizeName(dto.getName());
        List<String> scopes = normalizeAndValidateScopes(dto.getScopes());
        int expiresInDays = dto.getExpiresInDays() == null ? DEFAULT_EXPIRES_DAYS : dto.getExpiresInDays();
        if (expiresInDays < 1 || expiresInDays > MAX_EXPIRES_DAYS) {
            throw new BizException(400, "有效期必须在 1 到 " + MAX_EXPIRES_DAYS + " 天之间");
        }
        Long ownerUserId = UserContext.getUserId();
        if (ownerUserId == null) {
            throw new BizException(ErrorCode.UNAUTHORIZED);
        }

        String rawToken = ApiTokenSupport.newRawToken();
        String tokenHash = ApiTokenSupport.hash(rawToken);
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = now.plusDays(expiresInDays);

        SysApiToken token = new SysApiToken();
        token.setName(name);
        token.setTokenPrefix(ApiTokenSupport.prefixOf(rawToken));
        token.setTokenHash(tokenHash);
        token.setScopes(String.join(",", scopes));
        token.setOwnerUserId(ownerUserId);
        token.setExpiresAt(expiresAt);
        token.setDeleted(0);
        apiTokenMapper.insert(token);

        cacheToken(token, now);
        ApiTokenVO vo = toVO(token, Map.of());
        vo.setToken(rawToken);
        log.info("管理员 {} 创建 API Token {} (prefix={}, scopes={}, expiresAt={})",
                ownerUserId, name, token.getTokenPrefix(), vo.getScopes(), expiresAt);
        recordAudit("api_token.create", "api_token:" + token.getId(), "SUCCESS",
                "name=" + name + " prefix=" + token.getTokenPrefix() + " scopes=" + vo.getScopes()
                        + " expiresAt=" + expiresAt);
        return vo;
    }

    public List<ApiTokenVO> list() {
        List<SysApiToken> tokens = apiTokenMapper.selectList(
                new LambdaQueryWrapper<SysApiToken>()
                        .eq(SysApiToken::getDeleted, 0)
                        .orderByDesc(SysApiToken::getCreateTime));
        Map<Long, String> usernames = loadOwnerUsernames(tokens);
        return tokens.stream()
                .map(token -> toVO(token, usernames))
                .toList();
    }

    @Transactional
    public void revoke(Long id) {
        if (id == null) {
            throw new BizException(400, "令牌 ID 不能为空");
        }
        SysApiToken token = apiTokenMapper.selectById(id);
        if (token == null || (token.getDeleted() != null && token.getDeleted() != 0)) {
            throw new BizException(404, "API Token 不存在");
        }
        if (token.getRevokedAt() != null) {
            return;
        }
        token.setRevokedAt(LocalDateTime.now());
        apiTokenMapper.updateById(token);
        try {
            redisTemplate.delete(ApiTokenSupport.cacheKey(token.getTokenHash()));
        } catch (Exception e) {
            log.warn("API Token 已吊销，但清理 Redis 缓存失败（网关缓存将在 TTL 后失效）: {}", e.getMessage());
        }
        log.info("管理员 {} 吊销 API Token {} (id={}, prefix={})",
                UserContext.getUserId(), token.getName(), token.getId(), token.getTokenPrefix());
        recordAudit("api_token.revoke", "api_token:" + token.getId(), "SUCCESS",
                "name=" + token.getName() + " prefix=" + token.getTokenPrefix());
    }

    private void recordAudit(String action, String target, String result, String details) {
        if (auditService != null) {
            auditService.record(action, "api_token", target.replace("api_token:", ""), result,
                    Map.of("summary", details));
        } else {
            AuditLog.event(action, "user:" + UserContext.getUserId(), target, result, "summary=" + details);
        }
    }

    /**
     * Warm Redis cache on startup so gateway validation survives a Redis flush/restart.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void warmCacheOnStartup() {
        try {
            LocalDateTime now = LocalDateTime.now();
            List<SysApiToken> activeTokens = apiTokenMapper.selectList(
                    new LambdaQueryWrapper<SysApiToken>()
                            .eq(SysApiToken::getDeleted, 0)
                            .isNull(SysApiToken::getRevokedAt)
                            .gt(SysApiToken::getExpiresAt, now));
            int warmed = 0;
            for (SysApiToken token : activeTokens) {
                if (cacheToken(token, now)) {
                    warmed++;
                }
            }
            if (warmed > 0) {
                log.info("Warmed {} active API token cache entries", warmed);
            }
        } catch (Exception e) {
            log.warn("Warming API token cache failed: {}", e.getMessage());
        }
    }

    private boolean cacheToken(SysApiToken token, LocalDateTime now) {
        if (token == null || token.getExpiresAt() == null) {
            return false;
        }
        long ttlSeconds = Duration.between(now, token.getExpiresAt()).getSeconds();
        if (ttlSeconds <= 0) {
            return false;
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("id", token.getId());
            payload.put("name", token.getName());
            payload.put("tokenPrefix", token.getTokenPrefix());
            payload.put("scopes", new ArrayList<>(ApiTokenSupport.parseScopes(token.getScopes())));
            payload.put("ownerUserId", token.getOwnerUserId());
            payload.put("expiresAt", token.getExpiresAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
            redisTemplate.opsForValue().set(
                    ApiTokenSupport.cacheKey(token.getTokenHash()),
                    objectMapper.writeValueAsString(payload),
                    Duration.ofSeconds(ttlSeconds));
            return true;
        } catch (Exception e) {
            log.warn("缓存 API Token {} 失败: {}", token.getName(), e.getMessage());
            return false;
        }
    }

    private String normalizeName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty()) {
            throw new BizException(400, "令牌名称不能为空");
        }
        if (name.length() > 100) {
            throw new BizException(400, "令牌名称不能超过100个字符");
        }
        return name;
    }

    private List<String> normalizeAndValidateScopes(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new BizException(400, "权限范围不能为空");
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String scope : requested) {
            if (scope == null || scope.isBlank()) {
                continue;
            }
            String trimmed = scope.trim();
            if (!ApiTokenSupport.isValidScope(trimmed)) {
                throw new BizException(400, "权限范围包含非法编码: " + scope);
            }
            unique.add(trimmed);
        }
        if (unique.isEmpty()) {
            throw new BizException(400, "权限范围不能为空");
        }
        if (unique.size() > MAX_SCOPES) {
            throw new BizException(400, "权限范围最多选择 " + MAX_SCOPES + " 项");
        }
        List<String> scopes = new ArrayList<>(unique);
        scopes.sort(Comparator.naturalOrder());

        List<Permission> permissions = permissionMapper.selectList(
                new LambdaQueryWrapper<Permission>()
                        .in(Permission::getPermissionCode, scopes)
                        .eq(Permission::getStatus, 1)
                        .eq(Permission::getDeleted, 0));
        Set<String> validCodes = permissions == null ? Set.of() : permissions.stream()
                .map(Permission::getPermissionCode)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        List<String> invalid = scopes.stream().filter(code -> !validCodes.contains(code)).toList();
        if (!invalid.isEmpty()) {
            throw new BizException(400, "权限范围不存在或已停用: " + String.join(", ", invalid));
        }
        return scopes;
    }

    private Map<Long, String> loadOwnerUsernames(List<SysApiToken> tokens) {
        Set<Long> ownerIds = tokens.stream()
                .map(SysApiToken::getOwnerUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (ownerIds.isEmpty()) {
            return Map.of();
        }
        try {
            List<User> users = userMapper.selectBatchIds(ownerIds);
            if (users == null) {
                return Map.of();
            }
            return users.stream()
                    .filter(user -> user.getId() != null && user.getUsername() != null)
                    .collect(Collectors.toMap(User::getId, User::getUsername, (a, b) -> a));
        } catch (Exception e) {
            log.warn("加载 API Token 创建人用户名失败: {}", e.getMessage());
            return Map.of();
        }
    }

    private ApiTokenVO toVO(SysApiToken token, Map<Long, String> usernames) {
        LocalDateTime now = LocalDateTime.now();
        ApiTokenVO vo = new ApiTokenVO();
        vo.setId(token.getId());
        vo.setName(token.getName());
        vo.setTokenPrefix(token.getTokenPrefix());
        vo.setScopes(new ArrayList<>(ApiTokenSupport.parseScopes(token.getScopes())));
        vo.setOwnerUserId(token.getOwnerUserId());
        vo.setOwnerUsername(token.getOwnerUserId() == null ? null : usernames.get(token.getOwnerUserId()));
        vo.setExpiresAt(token.getExpiresAt());
        vo.setRevokedAt(token.getRevokedAt());
        vo.setLastUsedAt(token.getLastUsedAt());
        vo.setCreateTime(token.getCreateTime());
        vo.setRevoked(token.getRevokedAt() != null);
        vo.setExpired(token.getExpiresAt() != null && !token.getExpiresAt().isAfter(now));
        vo.setActive(ApiTokenSupport.isActive(token, now));
        return vo;
    }
}
