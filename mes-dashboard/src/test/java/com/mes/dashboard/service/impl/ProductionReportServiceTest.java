package com.mes.dashboard.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.dashboard.dto.OeeDailyAverage;
import com.mes.dashboard.dto.WorkReportStatRow;
import com.mes.dashboard.mapper.DeviceStatusMapper;
import com.mes.dashboard.mapper.OeeDataMapper;
import com.mes.dashboard.mapper.ProductionStatsMapper;
import com.mes.dashboard.mapper.WorkReportStatsMapper;
import com.mes.dashboard.service.TelemetryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductionReportServiceTest {

    @Mock private DeviceStatusMapper deviceStatusMapper;
    @Mock private OeeDataMapper oeeDataMapper;
    @Mock private ProductionStatsMapper productionStatsMapper;
    @Mock private WorkReportStatsMapper workReportStatsMapper;
    @Mock private StringRedisTemplate redisTemplate;
    @Mock private TelemetryService telemetryService;

    private DashboardServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new DashboardServiceImpl(deviceStatusMapper, oeeDataMapper, productionStatsMapper,
                workReportStatsMapper, redisTemplate, telemetryService, new ObjectMapper());
    }

    @Test
    void productionReportAggregatesApprovedWorkReportsAndOeeData() {
        when(workReportStatsMapper.selectApprovedReportStats(any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(List.of(
                        row("2026-04-04", 1L, 2L, "WO-1", "Phone Shell", 100, 98, 2),
                        row("2026-04-05", 1L, 2L, "WO-1", "Phone Shell", 50, 49, 1)
                ));
        when(workReportStatsMapper.selectDailyOeeAverages("2026-04-04", "2026-04-05"))
                .thenReturn(List.of(oee("2026-04-04", 0.9, 0.9), oee("2026-04-05", 0.8, 1.0)));

        Map<String, Object> report = service.getProductionReport("2026-04-04", "2026-04-05", "day");

        assertEquals(150, report.get("totalOutput"));
        assertEquals(147, report.get("totalQualified"));
        assertEquals(3, report.get("totalDefective"));
        assertEquals(98.0, report.get("qualifyRate"));
        assertEquals(2, report.get("totalDays"));
        assertEquals("WORK_REPORT", report.get("dataSource"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) report.get("dailyData");
        assertEquals(2, rows.size());
        assertEquals("2026-04-04", rows.get(0).get("date"));
        assertEquals(100, rows.get(0).get("output"));
        assertEquals(98, rows.get(0).get("qualified"));
        assertEquals(90.0, rows.get(0).get("availability"));
        assertEquals(90.0, rows.get(0).get("performance"));
        assertEquals(98.0, rows.get(0).get("quality"));
        assertEquals(79.38, rows.get(0).get("oee"));
    }

    @Test
    void productionReportSupportsWorkOrderDimensionAndSwapsDates() {
        when(workReportStatsMapper.selectApprovedReportStats(any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(List.of(row("2026-04-04", 1L, 2L, "WO-1", "Phone Shell", 100, 95, 5)));
        when(workReportStatsMapper.selectDailyOeeAverages(anyString(), anyString()))
                .thenReturn(List.of(oee("2026-04-04", 0.9, 0.9)));

        Map<String, Object> report = service.getProductionReport("2026-04-05", "2026-04-04", "workOrder");

        assertEquals("2026-04-04", report.get("startDate"));
        assertEquals("2026-04-05", report.get("endDate"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) report.get("dailyData");
        assertEquals(1, rows.size());
        assertEquals("WO-1", rows.get(0).get("date"));
        assertEquals("WO-1", rows.get(0).get("orderNo"));
        assertEquals("Phone Shell", rows.get(0).get("productName"));
        assertEquals(100, rows.get(0).get("output"));
        assertEquals(95.0, rows.get(0).get("quality"));
    }

    @Test
    void productionReportRejectsInvalidDate() {
        BizException ex = assertThrows(BizException.class,
                () -> service.getProductionReport("2026/04/04", "2026-04-05", "day"));
        assertTrue(ex.getMessage().contains("startDate"));
    }

    private WorkReportStatRow row(String date, Long woId, Long wsId, String orderNo, String product,
                                  long output, long qualified, long defective) {
        WorkReportStatRow row = new WorkReportStatRow();
        row.setStatDate(date);
        row.setWorkOrderId(woId);
        row.setWorkstationId(wsId);
        row.setOrderNo(orderNo);
        row.setProductName(product);
        row.setOutputQuantity(output);
        row.setQualifiedQuantity(qualified);
        row.setDefectiveQuantity(defective);
        return row;
    }

    private OeeDailyAverage oee(String date, double availability, double performance) {
        OeeDailyAverage avg = new OeeDailyAverage();
        avg.setStatDate(date);
        avg.setAvailability(availability);
        avg.setPerformance(performance);
        return avg;
    }
}
