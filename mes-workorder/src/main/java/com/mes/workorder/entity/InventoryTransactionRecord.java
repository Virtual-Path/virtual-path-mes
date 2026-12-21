package com.mes.workorder.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 工单服务侧库存流水映射（对应 inventory_transaction）。
 */
@Data
@TableName("inventory_transaction")
public class InventoryTransactionRecord {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String transactionNo;

    private Long materialId;

    private String transactionType;

    private BigDecimal quantity;

    private BigDecimal balanceAfter;

    private String batchNo;

    private String referenceType;

    private Long referenceId;

    private String remark;

    private Long createBy;

    private LocalDateTime createTime;
}
