package com.mes.workorder.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalTime;

/**
 * 班次维护请求。
 */
@Data
public class ShiftDTO {

    @NotBlank(message = "班次编码不能为空")
    @Size(max = 20, message = "班次编码长度不能超过20个字符")
    @Pattern(regexp = "^[A-Za-z0-9_-]+$", message = "班次编码仅允许字母、数字、下划线与连字符")
    private String shiftCode;

    @NotBlank(message = "班次名称不能为空")
    @Size(max = 50, message = "班次名称长度不能超过50个字符")
    private String shiftName;

    @NotNull(message = "开始时间不能为空")
    @JsonFormat(pattern = "HH:mm:ss")
    private LocalTime startTime;

    @NotNull(message = "结束时间不能为空")
    @JsonFormat(pattern = "HH:mm:ss")
    private LocalTime endTime;

    /** 是否排产可用: 1是 0否 */
    private Integer isWork;
}
