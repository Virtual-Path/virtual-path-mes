package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Production line entity mapped to {@code mes_production_line}.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("mes_production_line")
public class ProductionLine extends BaseEntity {
    @JsonProperty("lineCode")
    private String lineCode;

    @JsonProperty("lineName")
    private String lineName;

    /** Status: NORMAL / STOPPED */
    private String status;
}
