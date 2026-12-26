package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Per-user permission override ({@code sys_user_permission}) layered on role permissions.
 */
@Data
@TableName("sys_user_permission")
public class SysUserPermission {

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long userId;

    private String permissionCode;

    /** ALLOW or DENY */
    private String effect;

    private String remark;

    @JsonSerialize(using = ToStringSerializer.class)
    private Long createBy;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
