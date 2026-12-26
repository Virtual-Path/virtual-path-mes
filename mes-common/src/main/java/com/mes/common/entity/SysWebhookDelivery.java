package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Webhook delivery attempt / history row ({@code sys_webhook_delivery}).
 */
@Data
@TableName("sys_webhook_delivery")
public class SysWebhookDelivery {

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long subscriptionId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long outboxEventId;

    private String eventId;

    private String eventType;

    private String url;

    private String requestBody;

    private String status;

    private Integer attempt;

    private Integer maxAttempts;

    private Integer httpStatus;

    private String errorMessage;

    private LocalDateTime nextRetryAt;

    private LocalDateTime lastAttemptAt;

    private LocalDateTime deliveredAt;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
