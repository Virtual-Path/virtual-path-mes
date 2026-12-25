package com.mes.dashboard.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Exception grading rule ({@code exception_rule}).
 *
 * <p>Higher {@code priority} value wins; ties are broken by lower id. {@code level} is one of
 * {@code AUTO_RESOLVE | DEGRADE | MANUAL}.</p>
 */
@Data
@TableName("exception_rule")
public class ExceptionRule {

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String name;

    private Integer priority;

    /** 1 = enabled, 0 = disabled. */
    private Integer enabled;

    /** Predicate DSL condition (JSON object text). */
    private String conditionJson;

    private String level;

    /** Action flags JSON text, e.g. {"notify":true,"markDegraded":true,"createMaintenanceProposal":false}. */
    private String actionConfig;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
