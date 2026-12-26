package com.mes.dashboard.dto;

import lombok.Data;

import java.util.Map;

/**
 * 仿真节拍校准回写请求（M5）。必须显式 {@code approved=true} 才允许修改仿真方案。
 */
@Data
public class SimCalibrationApplyRequest {

    private String scenarioId;
    private String stationId;
    /** 目标 cycleTime 分布（Scenario v1 distribution 对象）。 */
    private Map<String, Object> distribution;
    /** 审批标记：仅 true 时执行回写。 */
    private Boolean approved;
}
