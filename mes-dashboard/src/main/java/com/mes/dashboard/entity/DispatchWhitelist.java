package com.mes.dashboard.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * Writable point whitelist entry ({@code dispatch_whitelist}).
 *
 * <p>{@code addressPattern} is either an exact address ({@code holding:40001}) or a
 * trailing-wildcard prefix ({@code holding:400*}, {@code holding:*}). {@code dataType}
 * {@code *} (or blank) matches any data type.</p>
 */
@Data
@TableName("dispatch_whitelist")
public class DispatchWhitelist {

    @TableId(type = IdType.AUTO)
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    private String deviceId;

    private String addressPattern;

    private String dataType;

    /** 1 = enabled, 0 = disabled. */
    private Integer enabled;

    private String remark;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
