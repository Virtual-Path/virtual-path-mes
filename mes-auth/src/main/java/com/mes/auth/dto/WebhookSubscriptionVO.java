package com.mes.auth.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;

@Data
public class WebhookSubscriptionVO {

    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String name;

    private String url;

    private List<String> eventTypes;

    private boolean active;

    private String description;

    private boolean secretConfigured;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long createBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    /** Plaintext signing secret; returned only once on create / secret rotation. */
    private String secret;
}
