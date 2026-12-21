package com.mes.dashboard.dto;

import lombok.Data;

/**
 * 每日 OEE 数据平均值（来自 dash_oee_data）。
 */
@Data
public class OeeDailyAverage {
    private String statDate;
    private Double availability;
    private Double performance;
}
