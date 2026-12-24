package com.mes.workorder.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.mes.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * Predictive maintenance proposal with approval workflow ({@code ai_maintenance_proposal}).
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_maintenance_proposal")
public class MaintenanceProposal extends BaseEntity {

    private String deviceCode;
    private String deviceName;
    private String title;
    private String description;
    private String severity;
    private String suggestedAction;
    private String status;
    @JsonSerialize(using = ToStringSerializer.class)
    private Long workOrderId;
    @JsonSerialize(using = ToStringSerializer.class)
    private Long createBy;
    @JsonSerialize(using = ToStringSerializer.class)
    private Long decidedBy;
    private LocalDateTime decidedAt;
    private String decisionRemark;
}
