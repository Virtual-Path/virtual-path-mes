package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Workstation entity mapped to {@code mes_workstation}.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mes_workstation")
public class Workstation extends BaseEntity {
    @JsonProperty("workstationCode")
    private String workstationCode;

    @JsonProperty("workstationName")
    private String workstationName;

    @JsonProperty("productionLineId")
    private Long productionLineId;

    /** Status: IDLE / RUNNING / STOPPED */
    private String status;

    /** Hourly capacity (pieces). */
    private Integer capacityPerHour;

    /** Whether bottleneck device: 1 yes, 0 no. */
    @TableField("is_bottleneck")
    private Integer isBottleneck;
}
