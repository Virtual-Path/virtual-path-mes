package com.mes.workorder.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class BatchWorkOrderDTO {

    @NotEmpty(message = "请选择工单")
    @Size(max = 100, message = "单次批量操作最多 100 个工单")
    private List<Long> ids;

    /** ISSUE / START / COMPLETE / CLOSE */
    @NotBlank(message = "批量动作不能为空")
    private String action;
}
