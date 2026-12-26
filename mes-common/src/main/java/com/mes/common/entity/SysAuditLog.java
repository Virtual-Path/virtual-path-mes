package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Append-only structured audit log entry ({@code sys_audit_log}).
 */
@Data
@TableName("sys_audit_log")
public class SysAuditLog {

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long actorUserId;

    private String actorName;

    private String actorType;

    private String action;

    private String resourceType;

    private String resourceId;

    private String result;

    private String correlationId;

    private String ipAddress;

    private String detail;

    private LocalDateTime createTime;
}
