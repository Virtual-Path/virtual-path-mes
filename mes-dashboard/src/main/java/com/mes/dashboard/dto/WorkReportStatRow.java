package com.mes.dashboard.dto;

import lombok.Data;

/**
 * 报工统计聚合行（来自已审核通过的报工记录 + 工单）。
 */
@Data
public class WorkReportStatRow {
    private String statDate;
    private Long workOrderId;
    private Long workstationId;
    private String orderNo;
    private String productName;
    private String productModel;
    private Integer reportHour;
    private Long outputQuantity;
    private Long qualifiedQuantity;
    private Long defectiveQuantity;
}
