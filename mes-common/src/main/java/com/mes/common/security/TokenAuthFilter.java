package com.mes.common.security;

import com.mes.common.entity.SysApiToken;
import com.mes.common.entity.SysUserAuth;
import com.mes.common.mapper.SysApiTokenMapper;
import com.mes.common.mapper.SysUserAuthMapper;
import com.mes.common.result.Result;
import com.mes.common.utils.JwtUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * 全局 Token 认证过滤器（各服务组件扫描 com.mes.common 后自动生效）。
 * - 白名单（登录/注册）与 CORS 预检直接放行；
 * - 其余请求必须携带有效 Bearer Token，否则返回 401；
 * - 解析成功后写入 {@link UserContext}（请求线程内），业务层可取当前用户。
 *
 * <p><b>WebSocket 握手</b>：浏览器无法设置 {@code Authorization} 头，因此
 * <b>仅在</b> {@link #websocketPath} 命中的路径上，额外接受 {@code Sec-WebSocket-Protocol} 头
 * 或 {@code ?token=} 查询参数携带的 JWT；其余路径一律只看 Authorization 头，
 * 避免 Token 通过访问日志 / Referer 泄露。WebSocket 路径<em>不</em>加入白名单，
 * 而是在过滤器内完成完整校验（签名、有效期、黑名单）。</p>
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class TokenAuthFilter extends OncePerRequestFilter {

    /** 未授权时的业务错误码，与 {@code ErrorCode.UNAUTHORIZED} 对齐 */
    private static final int CODE_UNAUTHORIZED = 401;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final JwtUtils jwtUtils;
    private final ObjectProvider<TokenBlacklistChecker> blacklistCheckerProvider;

    /** 可选：用于校验账号是否被禁用/删除（单元测试直接 new 时可为 null，不启用该检查） */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SysUserAuthMapper sysUserAuthMapper;

    /** 可选：用于校验 API Token（单元测试直接 new 时可为 null，不启用该路径） */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private SysApiTokenMapper sysApiTokenMapper;

    /** 可选：审计日志写入（单元测试直接 new 时为 null） */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mes.common.service.AuditService auditService;

    @Value("${mes.security.whitelist:/auth/login,/auth/register,/auth/oidc/**,/actuator/health,/actuator/prometheus}")
    private String whitelist;

    /** WebSocket 握手路径模式；仅该路径允许从子协议头 / 查询参数读取 Token */
    @Value("${mes.security.websocket-path:/ws/**}")
    private String websocketPath;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        try {
            if (isWhitelisted(uri) || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
                chain.doFilter(request, response);
                return;
            }

            String token = resolveToken(request, uri);
            if (token == null) {
                reject(response, "未登录或Token缺失");
                return;
            }

            if (ApiTokenSupport.isApiToken(token)) {
                authenticateApiToken(token, response, chain, request);
                return;
            }

            Claims claims;
            try {
                claims = jwtUtils.parseToken(token);
            } catch (JwtException | IllegalArgumentException e) {
                reject(response, "登录已过期，请重新登录");
                return;
            }

            TokenBlacklistChecker checker = blacklistCheckerProvider.getIfAvailable();
            if (checker != null && checker.isTokenBlacklisted(token)) {
                reject(response, "Token已失效，请重新登录");
                return;
            }

            Long userId;
            try {
                userId = Long.parseLong(claims.getSubject());
            } catch (NumberFormatException e) {
                reject(response, "Token无效");
                return;
            }

            // Token 版本实时校验：改密/重置密码/角色或状态变更后旧 Token 立即失效
            Object tokenVersionClaim = claims.get("tokenVersion");
            if (!(tokenVersionClaim instanceof Number)) {
                reject(response, "Token版本无效，请重新登录");
                return;
            }
            int tokenVersion = ((Number) tokenVersionClaim).intValue();

            // 账号状态实时校验：禁用/删除账号的旧 Token 立即失效（而非等 24h 过期）
            if (sysUserAuthMapper != null) {
                SysUserAuth dbUser = sysUserAuthMapper.selectById(userId);
                if (dbUser == null
                        || (dbUser.getStatus() != null && dbUser.getStatus() != 1)
                        || (dbUser.getDeleted() != null && dbUser.getDeleted() != 0)) {
                    reject(response, "账号已禁用或不存在，请重新登录");
                    return;
                }
                int dbVersion = dbUser.getTokenVersion() == null ? 0 : dbUser.getTokenVersion();
                if (dbVersion != tokenVersion) {
                    reject(response, "登录状态已失效，请重新登录");
                    return;
                }
            }

            CurrentUser user = new CurrentUser(
                    userId,
                    claims.get("username", String.class),
                    claims.get("role", String.class));
            UserContext.set(user);

            chain.doFilter(request, response);
        } finally {
            UserContext.clear();
        }
    }

    /**
     * 校验限定权限范围的 API Token（格式 {@code mes_pat_...}），成功后写入带 scopes 的 {@link CurrentUser}。
     */
    private void authenticateApiToken(String token, HttpServletResponse response, FilterChain chain,
                                      HttpServletRequest request) throws IOException, ServletException {
        if (isAuthPath(request.getRequestURI())) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, 403, "API Token 不可访问登录 / 账号自助接口");
            return;
        }
        if (sysApiTokenMapper == null) {
            reject(response, "API Token 校验未配置");
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        SysApiToken apiToken = sysApiTokenMapper.selectByTokenHash(ApiTokenSupport.hash(token));
        if (apiToken == null || !ApiTokenSupport.isActive(apiToken, now)) {
            reject(response, "API Token 无效或已过期");
            return;
        }
        if (sysUserAuthMapper != null) {
            SysUserAuth owner = sysUserAuthMapper.selectById(apiToken.getOwnerUserId());
            if (owner == null
                    || (owner.getStatus() != null && owner.getStatus() != 1)
                    || (owner.getDeleted() != null && owner.getDeleted() != 0)) {
                reject(response, "API Token 所属账号已禁用或不存在");
                return;
            }
        }
        Set<String> scopes = ApiTokenSupport.parseScopes(apiToken.getScopes());
        if (scopes.isEmpty()) {
            reject(response, "API Token 未配置权限范围");
            return;
        }
        if (apiToken.getLastUsedAt() == null || apiToken.getLastUsedAt().isBefore(now.minusMinutes(1))) {
            try {
                sysApiTokenMapper.updateLastUsedAt(apiToken.getId(), now);
            } catch (Exception e) {
                log.debug("更新 API Token 最近使用时间失败: {}", e.getMessage());
            }
        }
        CurrentUser user = new CurrentUser(
                apiToken.getOwnerUserId(),
                "api-token:" + apiToken.getName(),
                "API_TOKEN",
                true,
                scopes);
        UserContext.set(user);
        if (auditService != null) {
            auditService.record("api_token.use", "api_token", String.valueOf(apiToken.getId()), "SUCCESS",
                    java.util.Map.of(
                            "method", request.getMethod(),
                            "path", request.getRequestURI(),
                            "prefix", apiToken.getTokenPrefix() == null ? "" : apiToken.getTokenPrefix(),
                            "ownerUserId", String.valueOf(apiToken.getOwnerUserId())));
        } else {
            AuditLog.event("api_token.use", "api_token:" + apiToken.getId(),
                    request.getMethod() + " " + request.getRequestURI(), "SUCCESS",
                    "ownerUserId=" + apiToken.getOwnerUserId() + " prefix=" + apiToken.getTokenPrefix());
        }
        chain.doFilter(request, response);
    }

    /**
     * 解析请求携带的 Token。
     * 普通路径只认 {@code Authorization: Bearer xxx}；
     * WebSocket 路径额外接受 {@code Sec-WebSocket-Protocol} 头与 {@code ?token=} 查询参数。
     */
    private String resolveToken(HttpServletRequest request, String uri) {
        String token = WebSocketTokenSupport.extractBearer(request.getHeader("Authorization"));
        if (token != null) {
            return token;
        }
        if (!WebSocketTokenSupport.matchesPath(uri, websocketPath)) {
            return null;
        }
        token = WebSocketTokenSupport.extractSubProtocolToken(
                request.getHeader(WebSocketTokenSupport.SEC_WEBSOCKET_PROTOCOL));
        if (token != null) {
            return token;
        }
        return WebSocketTokenSupport.extractQueryToken(request.getQueryString());
    }

    private boolean isWhitelisted(String uri) {
        if (whitelist == null || whitelist.isBlank()) {
            return false;
        }
        List<String> paths = Arrays.asList(whitelist.split(","));
        return paths.stream().anyMatch(p -> WebSocketTokenSupport.matchesPath(uri, p));
    }

    private boolean isAuthPath(String uri) {
        if (uri == null) {
            return false;
        }
        String normalized = uri.startsWith("/api/") ? uri.substring(4) : uri;
        return normalized.equals("/auth") || normalized.startsWith("/auth/");
    }

    private void reject(HttpServletResponse response, String message) throws IOException {
        reject(response, HttpServletResponse.SC_UNAUTHORIZED, CODE_UNAUTHORIZED, message);
    }

    private void reject(HttpServletResponse response, int status, int code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        String body;
        try {
            body = OBJECT_MAPPER.writeValueAsString(Result.fail(code, message));
        } catch (Exception e) {
            log.warn("序列化 {} 响应失败，回退到内置报文: {}", status, e.getMessage());
            body = "{\"code\":" + code + ",\"message\":\"" + message
                    + "\",\"data\":null,\"timestamp\":" + System.currentTimeMillis() + "}";
        }
        response.getWriter().write(body);
    }
}