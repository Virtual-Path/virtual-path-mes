package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * Scoped API token for external integrations / service accounts.
 * Only the SHA-256 hash of the raw token is persisted.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_api_token")
public class SysApiToken extends BaseEntity {

    /** Display name */
    private String name;

    /** Short prefix shown in admin UI (for identification only) */
    private String tokenPrefix;

    /** SHA-256 hex digest of the raw token */
    @JsonIgnore
    private String tokenHash;

    /** Comma-separated permission codes granted to this token */
    private String scopes;

    /** Owner / creator user id */
    private Long ownerUserId;

    /** Expiration time */
    private LocalDateTime expiresAt;

    /** Revocation time; null means not revoked */
    private LocalDateTime revokedAt;

    /** Last usage time */
    private LocalDateTime lastUsedAt;
}
