package com.mes.dashboard.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * Exception grading case ({@code exception_case}).
 *
 * <p>Status lifecycle: {@code OPEN -> AUTO_RESOLVED | DEGRADED | ESCALATED | RESOLVED};
 * {@code ESCALATED -> RESOLVED}; {@code DEGRADED -> RESOLVED}.</p>
 */
@Data
@TableName("exception_case")
public class ExceptionCase {

    public static final String STATUS_OPEN = "OPEN";
    public static final String STATUS_AUTO_RESOLVED = "AUTO_RESOLVED";
    public static final String STATUS_DEGRADED = "DEGRADED";
    public static final String STATUS_ESCALATED = "ESCALATED";
    public static final String STATUS_RESOLVED = "RESOLVED";

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String sourceType;

    private String sourceId;

    private String deviceId;

    private String title;

    private String detail;

    /** Facts snapshot (JSON object text). */
    @JsonIgnore
    private String factsJson;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long ruleId;

    private String level;

    private String action;

    private String status;

    private String aiSuggestion;

    private String handledBy;

    private LocalDateTime handledAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    /** Parsed facts, populated on read for client convenience. */
    @TableField(exist = false)
    private Map<String, Object> facts;

    /**
     * Linked maintenance proposal id (transient): populated on evaluate when the matched rule's
     * {@code createMaintenanceProposal} action created or reused an open proposal.
     */
    @TableField(exist = false)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long maintenanceProposalId;
}
