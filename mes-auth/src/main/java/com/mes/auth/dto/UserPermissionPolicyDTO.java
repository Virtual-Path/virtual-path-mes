package com.mes.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class UserPermissionPolicyDTO {

    @Size(max = 200, message = "单次最多配置 200 条权限覆盖")
    private List<OverrideItem> overrides;

    @Data
    public static class OverrideItem {
        @NotBlank(message = "权限码不能为空")
        @Size(max = 100, message = "权限码长度不能超过100")
        private String permissionCode;

        @NotBlank(message = "策略不能为空")
        @Pattern(regexp = "ALLOW|DENY", message = "策略只支持 ALLOW 或 DENY")
        private String effect;

        @Size(max = 255, message = "备注长度不能超过255")
        private String remark;
    }
}
