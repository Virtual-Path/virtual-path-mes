package com.mes.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 管理员分配角色请求 DTO。
 */
@Data
public class AssignRoleDTO {

    @NotBlank(message = "角色不能为空")
    @Pattern(regexp = "^[A-Za-z0-9_:-]{2,50}$", message = "角色编码格式不正确")
    private String role;
}
