package com.mes.workorder.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 工单服务侧库存记录映射（对应 inventory）。
 * 表没有 create_time/deleted 等列，单独建模，避免 BaseEntity 字段造成 SQL 列不存在。
 */
@Data
@TableName("inventory")
public class InventoryRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long materialId;

    private String warehouse;

    private String batchNo;

    private BigDecimal quantity;

    private BigDecimal lockedQuantity;

    /** 数据库生成列 quantity - locked_quantity，只读 */
    @TableField(value = "available_quantity", insertStrategy = FieldStrategy.NEVER, updateStrategy = FieldStrategy.NEVER)
    private BigDecimal availableQuantity;

    private LocalDateTime lastTransactionTime;

    private LocalDateTime updateTime;
}
