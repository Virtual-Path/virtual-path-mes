package com.mes.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * 管理员更新用户请求 DTO（用户名不可修改；未传字段保持不变）。
 */
@Data
public class UserUpdateDTO {

    @Size(max = 50, message = "真实姓名长度不能超过50位")
    private String realName;

    @Size(max = 50, message = "昵称长度不能超过50位")
    private String nickname;

    @Size(max = 20, message = "手机号长度不能超过20位")
    @Pattern(regexp = "^$|^[0-9+\\-() ]+$", message = "手机号格式不正确")
    private String phone;

    @Email(message = "邮箱格式不正确")
    @Size(max = 100, message = "邮箱长度不能超过100位")
    private String email;

    @Size(max = 255, message = "头像地址长度不能超过255位")
    private String avatar;

    @Size(max = 50, message = "员工编号长度不能超过50位")
    private String employeeNo;

    @Size(max = 50, message = "部门长度不能超过50位")
    private String department;

    @Size(max = 50, message = "岗位长度不能超过50位")
    private String position;

    private Long managerId;

    private LocalDate hireDate;

    @Min(value = 0, message = "状态只能为0或1")
    @Max(value = 1, message = "状态只能为0或1")
    private Integer status;

    @Pattern(regexp = "^[A-Za-z0-9_:-]{2,50}$", message = "角色编码格式不正确")
    private String role;

    /** 可选：管理员重置密码时填写；未填保持原密码 */
    @Size(max = 128, message = "密码长度不能超过128位")
    private String password;
}
