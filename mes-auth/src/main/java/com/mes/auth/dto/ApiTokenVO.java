package com.mes.auth.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class ApiTokenVO {

    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String name;

    private String tokenPrefix;

    private List<String> scopes;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long ownerUserId;

    private String ownerUsername;

    private LocalDateTime expiresAt;

    private LocalDateTime revokedAt;

    private LocalDateTime lastUsedAt;

    private LocalDateTime createTime;

    private boolean active;

    private boolean expired;

    private boolean revoked;

    /** Raw plaintext token; populated only in the create response */
    private String token;
}
