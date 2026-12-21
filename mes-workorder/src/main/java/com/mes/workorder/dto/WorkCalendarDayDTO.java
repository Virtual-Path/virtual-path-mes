package com.mes.workorder.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDate;

/**
 * 排产工作日历维护请求。
 */
@Data
public class WorkCalendarDayDTO {

    @NotNull(message = "日期不能为空")
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate workDate;

    /** 是否工作日: 1是 0否 */
    private Integer isWorkday;

    @Size(max = 200, message = "备注长度不能超过200个字符")
    private String remark;
}
