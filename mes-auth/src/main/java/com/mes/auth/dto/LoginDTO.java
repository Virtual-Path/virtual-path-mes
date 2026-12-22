package com.mes.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 登录请求DTO
 */
@Data
public class LoginDTO {
    /** 用户名 */
    @NotBlank(message = "用户名不能为空")
    @Size(max = 50, message = "用户名长度不能超过50位")
    private String username;
    /** 密码 */
    @NotBlank(message = "密码不能为空")
    @Size(max = 128, message = "密码长度不能超过128位")
    private String password;
}
