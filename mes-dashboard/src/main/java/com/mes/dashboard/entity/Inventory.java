package com.mes.dashboard.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Current inventory entity mapped to {@code inventory}.
 *
 * <p>The table only has id, material_id, warehouse, batch_no, quantity, locked_quantity,
 * available_quantity (generated stored column), last_transaction_time and update_time.
 * It does not inherit BaseEntity because there is no create_time/deleted column.</p>
 */
@Data
@TableName("inventory")
public class Inventory implements Serializable {

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private Long materialId;

    private String warehouse;

    private String batchNo;

    private BigDecimal quantity;

    private BigDecimal lockedQuantity;

    /**
     * Database generated stored column (quantity - locked_quantity).
     * Read-only: never included in INSERT/UPDATE SQL, but mapped back on SELECT.
     */
    @TableField(value = "available_quantity", insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private BigDecimal availableQuantity;

    private LocalDateTime lastTransactionTime;

    private LocalDateTime updateTime;
}
