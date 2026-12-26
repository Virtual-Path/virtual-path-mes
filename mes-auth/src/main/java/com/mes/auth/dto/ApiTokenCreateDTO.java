package com.mes.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class ApiTokenCreateDTO {

    @NotBlank(message = "令牌名称不能为空")
    @Size(max = 100, message = "令牌名称不能超过100个字符")
    private String name;

    @NotEmpty(message = "权限范围不能为空")
    @Size(max = 50, message = "权限范围最多选择50项")
    private List<String> scopes;

    @Min(value = 1, message = "有效期至少为1天")
    @Max(value = 3650, message = "有效期不能超过3650天")
    @Schema(description = "Token validity in days (default 90)", example = "90")
    private Integer expiresInDays = 90;
}
