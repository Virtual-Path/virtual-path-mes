package com.mes.dashboard.controller;

import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.dashboard.dto.SimCalibrationApplyRequest;
import com.mes.dashboard.dto.SimCalibrationFitRequest;
import com.mes.dashboard.service.SimCalibrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * M5: simulation ↔ real-time data bidirectional sync (cycle-time calibration).
 *
 * <p>Gateway path: {@code /api/dashboard/sim-calibration}. {@code /fit} is read-only
 * (planning:view); {@code /apply} writes the approved distribution back to the sim scenario
 * (planning:edit) and records an audit line.</p>
 */
@Slf4j
@Tag(name = "仿真节拍校准", description = "InfluxDB 实测节拍 → 分布拟合 → 审批后回写仿真方案 cycleTime")
@RestController
@RequestMapping("/dashboard/sim-calibration")
@RequiredArgsConstructor
@RequirePermission("planning:view")
public class SimCalibrationController {

    private final SimCalibrationService calibrationService;

    @Operation(summary = "拟合实测节拍并给出建议分布（与当前方案对比）")
    @PostMapping("/fit")
    public Result<Map<String, Object>> fit(@RequestBody SimCalibrationFitRequest request) {
        return Result.ok(calibrationService.fit(request));
    }

    @Operation(summary = "应用校准：审批通过后回写仿真方案工位 cycleTime")
    @PostMapping("/apply")
    @RequirePermission("planning:edit")
    public Result<Map<String, Object>> apply(@RequestBody SimCalibrationApplyRequest request) {
        return Result.ok(calibrationService.apply(request));
    }
}
