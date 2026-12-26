package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Transactional outbox event ({@code sys_outbox_event}).
 */
@Data
@TableName("sys_outbox_event")
public class SysOutboxEvent {

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String eventId;

    private String eventType;

    private String aggregateType;

    private String aggregateId;

    private String correlationId;

    private String envelope;

    private String status;

    private Integer retryCount;

    private LocalDateTime nextRetryAt;

    private LocalDateTime publishedAt;

    private String lastError;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
