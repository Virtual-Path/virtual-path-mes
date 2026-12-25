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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Parameter dispatch batch ({@code dispatch_batch}).
 *
 * <p>Lifecycle: {@code DRAFT -> DRY_RUN -> APPROVED -> DISPATCHING -> COMPLETED | FAILED -> ROLLED_BACK}.
 * Approving straight from {@code DRAFT} is allowed; {@code ROLLED_BACK} is terminal.</p>
 */
@Data
@TableName("dispatch_batch")
public class DispatchBatch {

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String scenarioId;

    /** Scenario v1 document snapshot (JSON text) used to generate commands. */
    @JsonIgnore
    private String scenarioJson;

    private String snapshotId;

    private Integer version;

    private String status;

    private String createdBy;

    private String approvedBy;

    private String note;

    /** Append-only JSON array of transition / audit events. */
    @JsonIgnore
    private String eventsJson;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    /** Commands of this batch, populated on detail queries only. */
    @TableField(exist = false)
    private List<DispatchCommand> commands;

    /** Parsed transition events, populated on detail queries only. */
    @TableField(exist = false)
    private List<Map<String, Object>> events = new ArrayList<>();
}
