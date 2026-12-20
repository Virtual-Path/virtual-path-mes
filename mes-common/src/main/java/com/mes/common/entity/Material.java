package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * Material master data mapped to {@code material}.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("material")
public class Material extends BaseEntity {

    private String materialCode;

    private String materialName;

    /** Standard values: RAW / SEMI / FINISHED / SUPPLY */
    private String materialType;

    private String unit;

    private String spec;

    private BigDecimal defaultPrice;

    private BigDecimal minStock;

    private BigDecimal maxStock;

    private String status;

    private String description;

    /** Aggregated current inventory quantity for list display (not a table column). */
    @TableField(exist = false)
    private BigDecimal inventoryQuantity;
}
