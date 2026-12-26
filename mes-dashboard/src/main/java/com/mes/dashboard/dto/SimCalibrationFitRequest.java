package com.mes.dashboard.dto;

import lombok.Data;

/**
 * 仿真节拍校准拟合请求（M5）。
 *
 * <p>{@code from}/{@code to} 为 ISO-8601 时间（{@code 2026-12-01T00:00:00Z}、带偏移量的时间或
 * {@code yyyy-MM-dd} 日期，日期按 UTC 处理，{@code to} 日期含当天）。{@code window} 可选，
 * 形如 {@code 60s / 5m / 1h}，表示先按窗口聚合实测节拍均值再拟合。</p>
 */
@Data
public class SimCalibrationFitRequest {

    private String scenarioId;
    private String stationId;
    private String from;
    private String to;
    private String window;
}
