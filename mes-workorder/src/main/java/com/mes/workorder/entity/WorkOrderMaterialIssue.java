package com.mes.workorder.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 工单物料领用汇总（对应 wo_material_issue）。
 * 记录每个工单 + 物料的累计领料 / 退料数量，净领料 = issued_quantity - returned_quantity。
 */
@Data
@TableName("wo_material_issue")
public class WorkOrderMaterialIssue {

    @TableId(type = IdType.AUTO)
    private Long id;

    @TableField("work_order_id")
    private Long workOrderId;

    @TableField("material_id")
    private Long materialId;

    @TableField("required_quantity")
    private BigDecimal requiredQuantity;

    @TableField("issued_quantity")
    private BigDecimal issuedQuantity;

    @TableField("returned_quantity")
    private BigDecimal returnedQuantity;

    private String unit;

    @TableField(value = "create_time", fill = FieldFill.INSERT)
    private LocalDateTime createTime;

    @TableField(value = "update_time", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updateTime;
}
