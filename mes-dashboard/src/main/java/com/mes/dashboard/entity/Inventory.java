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
 * 当前库存实体（对应 {@code inventory} 表）。
 *
 * <p><b>为什么不继承 {@code com.mes.common.entity.BaseEntity}：</b>
 * {@code inventory} 表（见 {@code sql/init.sql} 与 {@code sql/V6__bom_inventory.sql}）的列只有
 * {@code id, material_id, warehouse, batch_no, quantity, locked_quantity,
 * available_quantity, last_transaction_time, update_time}，
 * 既没有 {@code create_time} 也没有 {@code deleted}（项目中也从无 {@code ALTER TABLE inventory}）。
 * BaseEntity 会额外贡献 {@code create_time / deleted} 两个字段，MyBatis-Plus 据此拼出的 SQL
 * 会引用不存在的列，导致所有库存接口报 MySQL 1054 Unknown column。</p>
 *
 * <p>该实体文件为 {@code mes-common} 中 {@code Inventory} 的模块内替代实现，
 * 只在 {@code mes-dashboard} 内使用（Mapper / Service / Controller 均已指向本类）。</p>
 */
@Data
@TableName("inventory")
public class Inventory implements Serializable {

    /** 主键（DDL 为 AUTO_INCREMENT，与 BaseEntity 的雪花 ID 策略不同，故独立声明） */
    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    /** 物料ID */
    private Long materialId;

    /** 仓库 */
    private String warehouse;

    /** 批次号 */
    private String batchNo;

    /** 当前数量 */
    private BigDecimal quantity;

    /** 锁定数量 */
    private BigDecimal lockedQuantity;

    /** 数据库 GENERATED 列 (quantity - locked_quantity)，不可写入 */
    @TableField(exist = false)
    private BigDecimal availableQuantity;

    /** 最后一次库存交易时间 */
    private LocalDateTime lastTransactionTime;

    /** 更新时间（DDL: DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP） */
    private LocalDateTime updateTime;
}