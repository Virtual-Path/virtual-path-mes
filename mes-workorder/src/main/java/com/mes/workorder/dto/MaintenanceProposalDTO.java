package com.mes.workorder.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class MaintenanceProposalDTO {

    @NotBlank(message = "设备编码不能为空")
    @Size(max = 64, message = "设备编码长度不能超过64")
    private String deviceCode;

    @Size(max = 128, message = "设备名称长度不能超过128")
    private String deviceName;

    @NotBlank(message = "建议标题不能为空")
    @Size(max = 200, message = "标题长度不能超过200")
    private String title;

    @Size(max = 4000, message = "描述长度不能超过4000")
    private String description;

    @Pattern(regexp = "LOW|MEDIUM|HIGH", message = "严重级别只支持 LOW/MEDIUM/HIGH")
    private String severity = "MEDIUM";

    @Size(max = 500, message = "建议措施长度不能超过500")
    private String suggestedAction;
}
