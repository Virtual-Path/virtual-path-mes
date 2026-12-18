package com.mes.dashboard.entity;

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
 * 库存交易记录实体（对应 {@code inventory_transaction} 表）。
 *
 * <p><b>为什么不继承 {@code com.mes.common.entity.BaseEntity}：</b>
 * {@code inventory_transaction} 表的列只有
 * {@code id, transaction_no, material_id, transaction_type, quantity, balance_after,
 * batch_no, reference_type, reference_id, remark, create_by, create_time}，
 * <b>没有</b> {@code update_time} 与 {@code deleted}。继承 BaseEntity 会让 MyBatis-Plus
 * 生成引用不存在列的 SQL（MySQL 1054 Unknown column）。</p>
 *
 * <p>同时 {@code create_by} 在 DDL 中是 {@code BIGINT}，此处按 Long 映射，
 * 避免把 "SYSTEM" 之类的字符串写进整型列。</p>
 */
@Data
@TableName("inventory_transaction")
public class InventoryTransaction implements Serializable {

    /** 主键（DDL 为 AUTO_INCREMENT） */
    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    /** 交易编号 */
    private String transactionNo;

    /** 物料ID */
    private Long materialId;

    /** 类型: RECEIVE/ISSUE/TRANSFER/ADJUST/RETURN */
    private String transactionType;

    /** 数量(正:入库,负:出库) */
    private BigDecimal quantity;

    /** 交易后结存 */
    private BigDecimal balanceAfter;

    /** 批次号 */
    private String batchNo;

    /** 关联类型: WORK_ORDER/BOM/QC */
    private String referenceType;

    /** 关联ID */
    private Long referenceId;

    /** 备注 */
    private String remark;

    /** 操作人ID（DDL: BIGINT，可空；系统自动调整为 NULL） */
    private Long createBy;

    /** 交易时间 */
    @TableField(fill = com.baomidou.mybatisplus.annotation.FieldFill.INSERT)
    private LocalDateTime createTime;
}