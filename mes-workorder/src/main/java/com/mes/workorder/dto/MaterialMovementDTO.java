package com.mes.workorder.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 工单领料 / 退料请求。
 */
@Data
public class MaterialMovementDTO {

    @NotNull(message = "物料ID不能为空")
    private Long materialId;

    @NotNull(message = "数量不能为空")
    @DecimalMin(value = "0.0001", message = "数量必须大于0")
    private BigDecimal quantity;

    /** 可选：指定从某条库存记录出库 / 退回该库存记录；不传则按可用库存自动分配或退回默认库存 */
    private Long inventoryId;

    @Size(max = 50, message = "仓库名称长度不能超过50个字符")
    private String warehouse;

    @Size(max = 100, message = "批次号长度不能超过100个字符")
    private String batchNo;

    @Size(max = 500, message = "备注长度不能超过500个字符")
    private String remark;
}
