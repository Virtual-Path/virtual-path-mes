package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Inventory entity (kept for compatibility; mes-dashboard uses its own Inventory entity).
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("inventory")
public class Inventory extends BaseEntity {

    private Long materialId;

    private String warehouse;

    private String batchNo;

    private BigDecimal quantity;

    private BigDecimal lockedQuantity;

    @TableField(value = "available_quantity", insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private BigDecimal availableQuantity;

    private LocalDateTime lastTransactionTime;
}
