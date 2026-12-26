package com.mes.dashboard.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Predictive maintenance proposal ({@code ai_maintenance_proposal}).
 *
 * <p>Owned by mes-workorder for CRUD/approval; mes-dashboard inserts {@code PENDING} rows from the
 * exception grading {@code createMaintenanceProposal} action (source {@code exception}) through this
 * table-mapped entity so the existing approval workflow can pick them up.</p>
 */
@Data
@TableName("ai_maintenance_proposal")
public class MaintenanceProposal {

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String deviceCode;

    private String deviceName;

    private String title;

    private String description;

    /** {@code LOW / MEDIUM / HIGH}. */
    private String severity;

    private String suggestedAction;

    /** {@code PENDING / APPROVED / REJECTED}. */
    private String status;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long workOrderId;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long createBy;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long decidedBy;

    private LocalDateTime decidedAt;

    private String decisionRemark;

    private Integer deleted;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
