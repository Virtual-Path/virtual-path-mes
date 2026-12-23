package com.mes.common.security;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Collections;
import java.util.Set;

/**
 * 当前登录用户上下文（从 JWT 或 API Token 解析，仅在请求线程内有效）
 */
@Data
@NoArgsConstructor
public class CurrentUser {
    private Long userId;
    private String username;
    private String role;
    /** 是否为限定权限范围的 API Token */
    private boolean apiToken;
    /** API Token 允许的权限码集合；JWT 登录时为空 */
    private Set<String> scopes = Collections.emptySet();

    public CurrentUser(Long userId, String username, String role) {
        this.userId = userId;
        this.username = username;
        this.role = role;
        this.apiToken = false;
        this.scopes = Collections.emptySet();
    }

    public CurrentUser(Long userId, String username, String role, boolean apiToken, Set<String> scopes) {
        this.userId = userId;
        this.username = username;
        this.role = role;
        this.apiToken = apiToken;
        this.scopes = scopes == null ? Collections.emptySet() : scopes;
    }
}
