package com.mes.dashboard.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.common.exception.GlobalExceptionHandler;
import com.mes.dashboard.dto.SimCalibrationApplyRequest;
import com.mes.dashboard.dto.SimCalibrationFitRequest;
import com.mes.dashboard.service.SimCalibrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class SimCalibrationControllerTest {

    @Mock
    private SimCalibrationService calibrationService;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new SimCalibrationController(calibrationService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void fitEndpointPassesRequestAndReturnsSuggestion() throws Exception {
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("count", 40);
        stats.put("mean", 12.0);
        Map<String, Object> suggested = new LinkedHashMap<>();
        suggested.put("dist", "normal");
        suggested.put("mean", 12.0);
        suggested.put("stdDev", 1.5);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("scenarioId", "scn_test");
        response.put("stationId", "st_20");
        response.put("sampleCount", 40);
        response.put("stats", stats);
        response.put("suggestedDistribution", suggested);
        response.put("simAvailable", true);
        when(calibrationService.fit(any(SimCalibrationFitRequest.class))).thenReturn(response);

        String body = objectMapper.writeValueAsString(Map.of(
                "scenarioId", "scn_test",
                "stationId", "st_20",
                "from", "2026-12-01T00:00:00Z",
                "to", "2026-12-02T00:00:00Z",
                "window", "5m"));

        mockMvc.perform(post("/dashboard/sim-calibration/fit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.scenarioId").value("scn_test"))
                .andExpect(jsonPath("$.data.stationId").value("st_20"))
                .andExpect(jsonPath("$.data.sampleCount").value(40))
                .andExpect(jsonPath("$.data.stats.mean").value(12.0))
                .andExpect(jsonPath("$.data.suggestedDistribution.dist").value("normal"))
                .andExpect(jsonPath("$.data.simAvailable").value(true));

        ArgumentCaptor<SimCalibrationFitRequest> captor = ArgumentCaptor.forClass(SimCalibrationFitRequest.class);
        verify(calibrationService).fit(captor.capture());
        assertEquals("scn_test", captor.getValue().getScenarioId());
        assertEquals("st_20", captor.getValue().getStationId());
        assertEquals("2026-12-01T00:00:00Z", captor.getValue().getFrom());
        assertEquals("2026-12-02T00:00:00Z", captor.getValue().getTo());
        assertEquals("5m", captor.getValue().getWindow());
    }

    @Test
    void applyEndpointPassesApprovedDistribution() throws Exception {
        Map<String, Object> distribution = new LinkedHashMap<>();
        distribution.put("dist", "normal");
        distribution.put("mean", 12.3);
        distribution.put("stdDev", 1.5);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("scenarioId", "scn_test");
        response.put("stationId", "st_20");
        response.put("distribution", distribution);
        response.put("approved", true);
        response.put("auditRecorded", true);
        when(calibrationService.apply(any(SimCalibrationApplyRequest.class))).thenReturn(response);

        String body = objectMapper.writeValueAsString(Map.of(
                "scenarioId", "scn_test",
                "stationId", "st_20",
                "distribution", Map.of("dist", "normal", "mean", 12.3, "stdDev", 1.5, "min", 8, "max", 20),
                "approved", true));

        mockMvc.perform(post("/dashboard/sim-calibration/apply")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.approved").value(true))
                .andExpect(jsonPath("$.data.distribution.dist").value("normal"))
                .andExpect(jsonPath("$.data.distribution.mean").value(12.3))
                .andExpect(jsonPath("$.data.auditRecorded").value(true));

        ArgumentCaptor<SimCalibrationApplyRequest> captor = ArgumentCaptor.forClass(SimCalibrationApplyRequest.class);
        verify(calibrationService).apply(captor.capture());
        SimCalibrationApplyRequest request = captor.getValue();
        assertEquals("scn_test", request.getScenarioId());
        assertEquals("st_20", request.getStationId());
        assertEquals(Boolean.TRUE, request.getApproved());
        assertEquals("normal", request.getDistribution().get("dist"));
        assertEquals(12.3, ((Number) request.getDistribution().get("mean")).doubleValue(), 1e-9);
        assertEquals(20, ((Number) request.getDistribution().get("max")).intValue());
    }

    @Test
    void unapprovedApplyReturns400WithMessage() throws Exception {
        when(calibrationService.apply(any(SimCalibrationApplyRequest.class)))
                .thenThrow(new BizException(400, "必须显式审批通过（approved=true）才能回写仿真参数"));

        mockMvc.perform(post("/dashboard/sim-calibration/apply")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\":\"scn_test\",\"stationId\":\"st_20\",\"distribution\":{\"dist\":\"constant\",\"value\":10}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("必须显式审批通过（approved=true）才能回写仿真参数"));
    }

    @Test
    void applyNotFoundReturns404() throws Exception {
        when(calibrationService.apply(any(SimCalibrationApplyRequest.class)))
                .thenThrow(new BizException(404, "仿真方案 scn_missing 中不存在工位: st_9"));

        mockMvc.perform(post("/dashboard/sim-calibration/apply")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\":\"scn_missing\",\"stationId\":\"st_9\",\"distribution\":{\"dist\":\"constant\",\"value\":10},\"approved\":true}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404))
                .andExpect(jsonPath("$.message").value("仿真方案 scn_missing 中不存在工位: st_9"));
    }

    @Test
    void malformedJsonBodyReturns400() throws Exception {
        mockMvc.perform(post("/dashboard/sim-calibration/fit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        when(calibrationService.fit(any(SimCalibrationFitRequest.class)))
                .thenThrow(new BizException(400, "from 时间格式非法（需 ISO-8601）: bad"));
        mockMvc.perform(post("/dashboard/sim-calibration/fit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\":\"scn_test\",\"stationId\":\"st_20\",\"from\":\"bad\",\"to\":\"bad\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value("from 时间格式非法（需 ISO-8601）: bad"));
        verify(calibrationService, never()).apply(any());
    }

    @Test
    void fitServiceFailureIsWrappedByGlobalHandler() throws Exception {
        when(calibrationService.fit(any(SimCalibrationFitRequest.class)))
                .thenThrow(new BizException(502, "仿真服务不可用: connect timed out"));

        mockMvc.perform(post("/dashboard/sim-calibration/fit")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(502))
                .andExpect(jsonPath("$.message").value("仿真服务不可用: connect timed out"));
        assertTrue(true);
    }
}
