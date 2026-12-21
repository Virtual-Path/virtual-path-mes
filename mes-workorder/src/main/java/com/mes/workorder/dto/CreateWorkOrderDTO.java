package com.mes.workorder.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CreateWorkOrderDTO {
    /** 手动指定的工单编号（关闭「工单自动编号」时使用；为空则由服务端自动生成） */
    @Size(max = 50, message = "工单号过长")
    private String orderNo;

    @Size(max = 100, message = "产品名称过长")
    private String productName;

    @Size(max = 100, message = "产品型号过长")
    private String productModel;

    /** 可选：关联产品物料ID；选择后自动关联 BOM 并带入产品名称/型号 */
    private Long productId;

    /** 可选：关联 BOM ID；不传时按产品自动匹配最新 BOM */
    private Long bomId;

    @NotNull(message = "计划数量不能为空")
    @Min(value = 1, message = "计划数量必须大于 0")
    @Max(value = 10000000, message = "计划数量过大")
    private Integer planQuantity;

    private Long workstationId;

    private Long processTemplateId;

    @Pattern(regexp = "^(LOW|MEDIUM|HIGH)$", message = "优先级只能是 LOW/MEDIUM/HIGH")
    private String priority;

    private LocalDateTime plannedStartTime;

    private LocalDateTime plannedEndTime;

    @Size(max = 500, message = "备注过长")
    private String remark;
}
