package com.mes.dashboard.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.common.service.AuditService;
import com.mes.dashboard.dto.SimCalibrationApplyRequest;
import com.mes.dashboard.dto.SimCalibrationFitRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

@ExtendWith(MockitoExtension.class)
class SimCalibrationServiceTest {

    private static final String SIM_URL = "http://sim.local";
    private static final String SCENARIO_URL = SIM_URL + "/api/v1/scenarios/scn_test";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Mock
    private StationCycleTimeService cycleTimeService;
    @Mock
    private AuditService auditService;

    private MockRestServiceServer simServer;
    private SimCalibrationService service;

    @BeforeEach
    void setUp() {
        RestTemplate restTemplate = new RestTemplate();
        simServer = MockRestServiceServer.bindTo(restTemplate).ignoreExpectOrder(true).build();
        SimScenarioClient simClient = new SimScenarioClient(restTemplate, SIM_URL);
        service = new SimCalibrationService(cycleTimeService, simClient, auditService);
    }

    /* ==================== fixtures ==================== */

    private static String json(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private static List<Object> list(Object... items) {
        return new ArrayList<>(List.of(items));
    }

    private static Map<String, Object> station(String id, String name, Map<String, Object> cycleTime) {
        return map("id", id, "name", name, "modelId", "eq.test@1.0.0",
                "transform", map("pos", list(1000, 0, 2000), "rotY", 0),
                "footprint", map("size", list(1200, 1200)),
                "process", map("cycleTime", cycleTime));
    }

    /** Two-station scenario: st_10 constant 8s, st_20 normal mean 12 stdDev 2 (min 8, max 20). */
    private static Map<String, Object> scenario() {
        Map<String, Object> normal = map("dist", "normal", "mean", 12.0, "stdDev", 2.0, "min", 8.0, "max", 20.0);
        Map<String, Object> constant = map("dist", "constant", "value", 8.0);
        Map<String, Object> line = map("id", "line_1", "name", "检测线 A",
                "stations", list(station("st_10", "上料输送", constant), station("st_20", "视觉检测", normal)));
        Map<String, Object> zone = map("id", "zone_1", "name", "检测车间", "lines", list(line));
        return map("schemaVersion", "1.0", "scenarioId", "scn_test", "name", "检测线 A 方案",
                "units", map("length", "mm", "time", "s", "upAxis", "Y"),
                "zones", list(zone),
                "products", list(map("id", "p_A", "route", list("st_10", "st_20"))),
                "orders", list(),
                "simulation", map("horizon", 28800.0, "seeds", list(1)));
    }

    private static List<Double> normalSamples() {
        List<Double> samples = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            samples.add(10.0);
            samples.add(14.0);
        }
        return samples;
    }

    private static SimCalibrationFitRequest fitRequest(String from, String to, String window) {
        SimCalibrationFitRequest request = new SimCalibrationFitRequest();
        request.setScenarioId("scn_test");
        request.setStationId("st_20");
        request.setFrom(from);
        request.setTo(to);
        request.setWindow(window);
        return request;
    }

    private static SimCalibrationApplyRequest applyRequest(Map<String, Object> distribution) {
        SimCalibrationApplyRequest request = new SimCalibrationApplyRequest();
        request.setScenarioId("scn_test");
        request.setStationId("st_20");
        request.setDistribution(distribution);
        request.setApproved(true);
        return request;
    }

    private static void assertBiz(int code, String messagePart, Runnable action) {
        BizException ex = assertThrows(BizException.class, action::run);
        assertEquals(code, ex.getCode(), "unexpected biz code: " + ex.getMessage());
        if (messagePart != null) {
            assertTrue(ex.getMessage().contains(messagePart),
                    "expected message to contain '" + messagePart + "' but was: " + ex.getMessage());
        }
    }

    /* ==================== fit ==================== */

    @Test
    @SuppressWarnings("unchecked")
    void fitSuggestsNormalDistributionForLargeSamplesAndComparesWithSim() {
        when(cycleTimeService.isEnabled()).thenReturn(true);
        when(cycleTimeService.queryCycleTimes(eq("st_20"), eq(Instant.parse("2026-12-01T00:00:00Z")),
                eq(Instant.parse("2026-12-02T00:00:00Z")), isNull())).thenReturn(normalSamples());
        simServer.expect(requestTo(SCENARIO_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json(scenario()), MediaType.APPLICATION_JSON));

        Map<String, Object> result = service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", null));

        assertEquals("scn_test", result.get("scenarioId"));
        assertEquals("st_20", result.get("stationId"));
        assertEquals("2026-12-01T00:00:00Z", result.get("from"));
        assertEquals("2026-12-02T00:00:00Z", result.get("to"));
        assertNull(result.get("window"));
        assertEquals(Boolean.TRUE, result.get("influxEnabled"));
        assertEquals(40, result.get("sampleCount"));
        assertEquals(Boolean.TRUE, result.get("simAvailable"));
        assertNull(result.get("simError"));
        assertEquals(Boolean.TRUE, result.get("stationFound"));
        assertEquals("视觉检测", result.get("stationName"));
        assertNull(result.get("note"));
        assertNotNull(result.get("generatedAt"));
        assertNotNull(result.get("measurement"));

        Map<String, Object> stats = (Map<String, Object>) result.get("stats");
        assertEquals(40, stats.get("count"));
        assertEquals(12.0, (Double) stats.get("mean"), 1e-9);
        assertEquals(2.0255, (Double) stats.get("stdDev"), 1e-9);
        assertEquals(10.0, (Double) stats.get("min"), 1e-9);
        assertEquals(14.0, (Double) stats.get("max"), 1e-9);
        assertEquals(12.0, (Double) stats.get("p50"), 1e-9);
        assertEquals(14.0, (Double) stats.get("p95"), 1e-9);

        Map<String, Object> suggested = (Map<String, Object>) result.get("suggestedDistribution");
        assertEquals("normal", suggested.get("dist"));
        assertEquals(12.0, (Double) suggested.get("mean"), 1e-9);
        assertEquals(2.0255, (Double) suggested.get("stdDev"), 1e-9);
        assertEquals(10.0, (Double) suggested.get("min"), 1e-9);
        assertEquals(14.0, (Double) suggested.get("max"), 1e-9);

        Map<String, Object> current = (Map<String, Object>) result.get("currentDistribution");
        assertEquals("normal", current.get("dist"));
        assertEquals(12.0, (Double) current.get("mean"), 1e-9);
        assertEquals(2.0, (Double) current.get("stdDev"), 1e-9);
        assertEquals(12.0, (Double) result.get("currentMean"), 1e-9);
        assertEquals(12.0, (Double) result.get("suggestedMean"), 1e-9);

        Map<String, Object> deviation = (Map<String, Object>) result.get("deviation");
        assertEquals("mean", deviation.get("metric"));
        assertEquals(0.0, (Double) deviation.get("absolute"), 1e-9);
        assertEquals(0.0, (Double) deviation.get("percent"), 1e-9);
        assertEquals(12.0, (Double) deviation.get("current"), 1e-9);
        assertEquals(12.0, (Double) deviation.get("suggested"), 1e-9);
        simServer.verify();
    }

    @Test
    @SuppressWarnings("unchecked")
    void fitSuggestsEmpiricalForSmallSamplesAndToleratesSimOutage() {
        when(cycleTimeService.isEnabled()).thenReturn(true);
        when(cycleTimeService.queryCycleTimes(eq("st_20"), eq(Instant.parse("2026-12-01T00:00:00Z")),
                eq(Instant.parse("2026-12-03T00:00:00Z")), eq(Duration.ofMinutes(5))))
                .thenReturn(List.of(9.0, 5.0, 6.0));
        simServer.expect(requestTo(SCENARIO_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        Map<String, Object> result = service.fit(fitRequest("2026-12-01", "2026-12-02", " 5M "));

        assertEquals("2026-12-01T00:00:00Z", result.get("from"));
        assertEquals("2026-12-03T00:00:00Z", result.get("to"), "date-only to includes the whole day");
        assertEquals("5m", result.get("window"));
        assertEquals(3, result.get("sampleCount"));
        assertEquals(Boolean.FALSE, result.get("simAvailable"));
        assertTrue(((String) result.get("simError")).contains("503"));
        assertNull(result.get("currentDistribution"));
        assertNull(result.get("currentMean"));
        assertNull(result.get("deviation"));
        assertEquals(Boolean.FALSE, result.get("stationFound"));
        assertTrue(((String) result.get("note")).contains("window=5m"));

        Map<String, Object> stats = (Map<String, Object>) result.get("stats");
        assertEquals(3, stats.get("count"));
        assertEquals(6.6667, (Double) stats.get("mean"), 1e-9);
        assertEquals(2.0817, (Double) stats.get("stdDev"), 1e-9);
        assertEquals(5.0, (Double) stats.get("min"), 1e-9);
        assertEquals(9.0, (Double) stats.get("max"), 1e-9);
        assertEquals(6.0, (Double) stats.get("p50"), 1e-9);
        assertEquals(8.7, (Double) stats.get("p95"), 1e-9);

        Map<String, Object> suggested = (Map<String, Object>) result.get("suggestedDistribution");
        assertEquals("empirical", suggested.get("dist"));
        assertEquals(List.of(5.0, 6.0, 9.0), suggested.get("samples"));
        simServer.verify();
    }

    @Test
    @SuppressWarnings("unchecked")
    void fitToleratesUnreachableSimService() {
        when(cycleTimeService.isEnabled()).thenReturn(true);
        when(cycleTimeService.queryCycleTimes(anyString(), any(Instant.class), any(Instant.class), isNull()))
                .thenReturn(normalSamples());
        simServer.expect(requestTo(SCENARIO_URL)).andRespond(request -> {
            throw new IOException("connect timed out");
        });

        Map<String, Object> result = service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", null));

        assertEquals(Boolean.FALSE, result.get("simAvailable"));
        assertTrue(((String) result.get("simError")).contains("仿真服务"));
        assertNotNull(result.get("suggestedDistribution"));
        assertNull(result.get("currentDistribution"));
        assertNotNull(result.get("stats"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void fitWithoutInfluxStillReturnsCurrentScenarioComparison() {
        when(cycleTimeService.isEnabled()).thenReturn(false);
        simServer.expect(requestTo(SCENARIO_URL))
                .andRespond(withSuccess(json(scenario()), MediaType.APPLICATION_JSON));

        Map<String, Object> result = service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", null));

        assertEquals(Boolean.FALSE, result.get("influxEnabled"));
        assertEquals(0, result.get("sampleCount"));
        assertNull(result.get("stats"));
        assertNull(result.get("suggestedDistribution"));
        assertTrue(((String) result.get("note")).contains("InfluxDB 未配置"));
        assertEquals(Boolean.TRUE, result.get("simAvailable"));
        assertEquals("normal", ((Map<String, Object>) result.get("currentDistribution")).get("dist"));
        assertEquals(12.0, (Double) result.get("currentMean"), 1e-9);
        assertNull(result.get("deviation"));
        verify(cycleTimeService, never()).queryCycleTimes(anyString(), any(), any(), any());
        simServer.verify();
    }

    @Test
    void fitReportsEmptySamplesAndConstantDistribution() {
        when(cycleTimeService.isEnabled()).thenReturn(true);
        when(cycleTimeService.queryCycleTimes(anyString(), any(), any(), isNull())).thenReturn(List.of());
        simServer.expect(requestTo(SCENARIO_URL)).andRespond(withSuccess(json(scenario()), MediaType.APPLICATION_JSON));

        Map<String, Object> empty = service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", null));
        assertEquals(0, empty.get("sampleCount"));
        assertNull(empty.get("stats"));
        assertNull(empty.get("suggestedDistribution"));
        assertTrue(((String) empty.get("note")).contains("没有实测节拍数据"));
        assertEquals(Boolean.TRUE, empty.get("simAvailable"));
        assertEquals("normal", ((Map<?, ?>) empty.get("currentDistribution")).get("dist"));

        List<Double> constants = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            constants.add(12.5);
        }
        when(cycleTimeService.queryCycleTimes(anyString(), any(), any(), isNull())).thenReturn(constants);
        simServer.reset();
        simServer.expect(requestTo(SCENARIO_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));

        Map<String, Object> result = service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", null));

        @SuppressWarnings("unchecked")
        Map<String, Object> stats = (Map<String, Object>) result.get("stats");
        assertEquals(30, stats.get("count"));
        assertEquals(12.5, (Double) stats.get("mean"), 1e-9);
        assertEquals(0.0, (Double) stats.get("stdDev"), 1e-9);
        @SuppressWarnings("unchecked")
        Map<String, Object> suggested = (Map<String, Object>) result.get("suggestedDistribution");
        assertEquals("constant", suggested.get("dist"));
        assertEquals(12.5, (Double) suggested.get("value"), 1e-9);
        assertEquals(Boolean.FALSE, result.get("simAvailable"));
        assertTrue(((String) result.get("simError")).contains("不存在"));
    }

    @Test
    void fitValidatesInputsBeforeQueryingInfluxOrSim() {
        assertBiz(400, "请求体", () -> service.fit(null));
        assertBiz(400, "scenarioId", () -> {
            SimCalibrationFitRequest r = fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", null);
            r.setScenarioId(" ");
            service.fit(r);
        });
        assertBiz(400, "stationId", () -> {
            SimCalibrationFitRequest r = fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", null);
            r.setStationId("st 20");
            service.fit(r);
        });
        assertBiz(400, "from", () -> service.fit(fitRequest("not-a-date", "2026-12-02T00:00:00Z", null)));
        assertBiz(400, "to", () -> service.fit(fitRequest("2026-12-01T00:00:00Z", null, null)));
        assertBiz(400, "from 必须早于 to", () -> service.fit(fitRequest("2026-12-02T00:00:00Z", "2026-12-01T00:00:00Z", null)));
        assertBiz(400, "from 必须早于 to", () -> service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-01T00:00:00Z", null)));
        assertBiz(400, "window", () -> service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", "5x")));
        assertBiz(400, "window", () -> service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", "0s")));
        assertBiz(400, "window", () -> service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", "8d")));
        assertBiz(400, "window", () -> service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", "200h")));
        verifyNoInteractions(cycleTimeService);
        simServer.verify();
    }

    @Test
    void fitMapsInfluxQueryFailures() {
        when(cycleTimeService.isEnabled()).thenReturn(true);
        when(cycleTimeService.queryCycleTimes(anyString(), any(), any(), isNull()))
                .thenThrow(new IllegalStateException("读取 InfluxDB 实测节拍失败: boom"));
        assertBiz(502, "读取实测节拍数据失败", () -> service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", null)));

        org.mockito.Mockito.doThrow(new IllegalArgumentException("时间范围非法"))
                .when(cycleTimeService).queryCycleTimes(anyString(), any(), any(), isNull());
        assertBiz(400, "时间范围非法", () -> service.fit(fitRequest("2026-12-01T00:00:00Z", "2026-12-02T00:00:00Z", null)));
        simServer.verify();
    }

    @Test
    void parsesInstantsAndWindows() {
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), SimCalibrationService.parseInstant("2026-12-01", "from", false));
        assertEquals(Instant.parse("2026-12-02T00:00:00Z"), SimCalibrationService.parseInstant("2026-12-01", "to", true));
        assertEquals(Instant.parse("2026-12-01T00:00:00Z"), SimCalibrationService.parseInstant("2026-12-01T08:00:00+08:00", "from", false));
        assertEquals(Instant.parse("2026-12-01T08:00:00Z"), SimCalibrationService.parseInstant("2026-12-01T16:00:00+08:00", "from", false));
        assertEquals(Instant.parse("2026-12-01T08:30:00Z"), SimCalibrationService.parseInstant("2026-12-01T08:30:00", "from", false));
        assertEquals(Instant.ofEpochMilli(1_765_000_000_000L), SimCalibrationService.parseInstant("1765000000000", "from", false));
        assertBiz(400, "时间格式非法", () -> SimCalibrationService.parseInstant("01/12/2026", "from", false));

        assertNull(SimCalibrationService.parseWindow(" "));
        assertEquals(Duration.ofSeconds(60), SimCalibrationService.parseWindow("60s"));
        assertEquals(Duration.ofSeconds(90), SimCalibrationService.parseWindow("90S"));
        assertEquals(Duration.ofMinutes(5), SimCalibrationService.parseWindow("5m"));
        assertEquals(Duration.ofHours(1), SimCalibrationService.parseWindow("1h"));
        assertEquals(Duration.ofMillis(500), SimCalibrationService.parseWindow("500ms"));
        assertEquals("1m", SimCalibrationService.formatWindow(Duration.ofSeconds(60)));
        assertEquals("90s", SimCalibrationService.formatWindow(Duration.ofSeconds(90)));
        assertEquals("5m", SimCalibrationService.formatWindow(Duration.ofMinutes(5)));
        assertEquals("2h", SimCalibrationService.formatWindow(Duration.ofHours(2)));
        assertEquals("500ms", SimCalibrationService.formatWindow(Duration.ofMillis(500)));
        assertEquals(2.5, SimCalibrationService.percentile(List.of(1.0, 2.0, 3.0, 4.0), 50), 1e-9);
        assertEquals(7.0, SimCalibrationService.percentile(List.of(7.0), 95), 1e-9);
    }

    /* ==================== apply ==================== */

    @Test
    void applyRejectsUnapprovedOrInvalidRequestsWithoutTouchingSim() {
        Map<String, Object> valid = map("dist", "normal", "mean", 12.3, "stdDev", 1.5, "min", 8.0, "max", 20.0);

        SimCalibrationApplyRequest nullApproved = applyRequest(valid);
        nullApproved.setApproved(null);
        assertBiz(400, "approved=true", () -> service.apply(nullApproved));

        SimCalibrationApplyRequest falseApproved = applyRequest(valid);
        falseApproved.setApproved(false);
        assertBiz(400, "approved=true", () -> service.apply(falseApproved));

        assertBiz(400, "请求体", () -> service.apply(null));

        SimCalibrationApplyRequest missingStation = applyRequest(valid);
        missingStation.setStationId(" ");
        assertBiz(400, "stationId", () -> service.apply(missingStation));

        assertBiz(400, "分布参数不合法", () -> service.apply(applyRequest(map("dist", "normal", "mean", 12.0, "stdDev", 0))));
        assertBiz(400, "分布参数不合法", () -> service.apply(applyRequest(map("dist", "normal", "mean", -1.0, "stdDev", 1.0))));
        assertBiz(400, "分布参数不合法", () -> service.apply(applyRequest(map("dist", "normal", "mean", 12.0, "stdDev", 1.0, "bogus", 1))));
        assertBiz(400, "分布参数不合法", () -> service.apply(applyRequest(map("dist", "uniform", "min", 5.0, "max", 1.0))));
        assertBiz(400, "分布参数不合法", () -> service.apply(applyRequest(map("dist", "triangular", "min", 1.0, "mode", 5.0, "max", 3.0))));
        assertBiz(400, "分布参数不合法", () -> service.apply(applyRequest(map("dist", "empirical", "samples", List.of()))));
        assertBiz(400, "分布参数不合法", () -> service.apply(applyRequest(map("dist", "empirical", "samples", List.of(-1.0)))));
        assertBiz(400, "分布参数不合法", () -> service.apply(applyRequest(map("dist", "exponential", "mean", 0))));
        assertBiz(400, "分布参数不合法", () -> service.apply(applyRequest(map("dist", "weird", "value", 1))));

        verifyNoInteractions(cycleTimeService);
        verifyNoInteractions(auditService);
        simServer.verify();
    }

    @Test
    @SuppressWarnings("unchecked")
    void applyReplacesStationCycleTimePutsScenarioAndRecordsAudit() {
        Map<String, Object> distribution = map("dist", "normal", "mean", 12.3, "stdDev", 1.5, "min", 8.0, "max", 20.0);
        simServer.expect(requestTo(SCENARIO_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json(scenario()), MediaType.APPLICATION_JSON));
        simServer.expect(requestTo(SCENARIO_URL))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[1].process.cycleTime.dist").value("normal"))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[1].process.cycleTime.mean").value(12.3))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[1].process.cycleTime.stdDev").value(1.5))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[1].process.cycleTime.min").value(8.0))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[1].process.cycleTime.max").value(20.0))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[0].process.cycleTime.value").value(8.0))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[0].process.cycleTime.dist").value("constant"))
                .andExpect(jsonPath("$.name").value("检测线 A 方案"))
                .andRespond(withSuccess("{\"code\":200,\"message\":\"ok\"}", MediaType.APPLICATION_JSON));

        Map<String, Object> result = service.apply(applyRequest(distribution));

        simServer.verify();
        assertEquals("scn_test", result.get("scenarioId"));
        assertEquals("st_20", result.get("stationId"));
        assertEquals("视觉检测", result.get("stationName"));
        assertEquals(Boolean.TRUE, result.get("approved"));
        assertEquals(Boolean.TRUE, result.get("auditRecorded"));
        assertEquals(SimCalibrationService.AUDIT_ACTION, result.get("auditAction"));
        assertNotNull(result.get("appliedAt"));

        Map<String, Object> previous = (Map<String, Object>) result.get("previousDistribution");
        assertEquals("normal", previous.get("dist"));
        assertEquals(12.0, (Double) previous.get("mean"), 1e-9);
        Map<String, Object> applied = (Map<String, Object>) result.get("distribution");
        assertEquals("normal", applied.get("dist"));
        assertEquals(12.3, (Double) applied.get("mean"), 1e-9);
        assertEquals(1.5, (Double) applied.get("stdDev"), 1e-9);
        assertEquals(8.0, (Double) applied.get("min"), 1e-9);
        assertEquals(20.0, (Double) applied.get("max"), 1e-9);

        Map<String, Object> summary = (Map<String, Object>) result.get("scenario");
        assertEquals("scn_test", summary.get("scenarioId"));
        assertEquals("检测线 A 方案", summary.get("name"));
        assertEquals("1.0", summary.get("schemaVersion"));
        assertEquals(2, summary.get("stationCount"));
        assertEquals(1, summary.get("lineCount"));
        assertEquals(1, summary.get("productCount"));
        assertEquals(0, summary.get("orderCount"));

        ArgumentCaptor<Map<String, Object>> detailCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq("sim.calibration.apply"), eq("sim_scenario"), eq("scn_test"),
                eq("SUCCESS"), detailCaptor.capture());
        Map<String, Object> detail = detailCaptor.getValue();
        assertEquals("st_20", detail.get("stationId"));
        assertEquals(Boolean.TRUE, detail.get("approved"));
        assertEquals(12.3, (Double) ((Map<String, Object>) detail.get("distribution")).get("mean"), 1e-9);
        assertEquals(12.0, (Double) ((Map<String, Object>) detail.get("previousDistribution")).get("mean"), 1e-9);
    }

    @Test
    @SuppressWarnings("unchecked")
    void applyReturnsUpdatedScenarioSummaryFromPutResponse() {
        Map<String, Object> distribution = map("dist", "constant", "value", 11.0);
        Map<String, Object> echoed = scenario();
        echoed.put("name", "检测线 A 方案（校准后）");
        simServer.expect(requestTo(SCENARIO_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json(scenario()), MediaType.APPLICATION_JSON));
        simServer.expect(requestTo(SCENARIO_URL))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[1].process.cycleTime.dist").value("constant"))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[1].process.cycleTime.value").value(11.0))
                .andExpect(jsonPath("$.zones[0].lines[0].stations[1].process.cycleTime.mean").doesNotExist())
                .andRespond(withSuccess(json(echoed), MediaType.APPLICATION_JSON));

        Map<String, Object> result = service.apply(applyRequest(distribution));

        Map<String, Object> summary = (Map<String, Object>) result.get("scenario");
        assertEquals("检测线 A 方案（校准后）", summary.get("name"));
        assertEquals("constant", ((Map<String, Object>) result.get("distribution")).get("dist"));
        assertNull(((Map<String, Object>) result.get("previousDistribution")).get("value"));
        simServer.verify();
    }

    @Test
    void applyAuditFailureDoesNotFailTheRequest() {
        Map<String, Object> distribution = map("dist", "constant", "value", 11.0);
        simServer.expect(requestTo(SCENARIO_URL)).andRespond(withSuccess(json(scenario()), MediaType.APPLICATION_JSON));
        simServer.expect(requestTo(SCENARIO_URL)).andExpect(method(HttpMethod.PUT))
                .andRespond(withSuccess("{\"code\":200}", MediaType.APPLICATION_JSON));
        doThrow(new RuntimeException("audit db down")).when(auditService)
                .record(anyString(), anyString(), anyString(), anyString(), any(Map.class));

        Map<String, Object> result = service.apply(applyRequest(distribution));

        assertEquals(Boolean.FALSE, result.get("auditRecorded"));
        assertEquals(Boolean.TRUE, result.get("approved"));
        simServer.verify();
    }

    @Test
    void applyMapsSimNotFoundForScenario() {
        simServer.expect(requestTo(SCENARIO_URL)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertBiz(404, "仿真方案不存在", () -> service.apply(applyRequest(map("dist", "constant", "value", 11.0))));
        verifyNoInteractions(auditService);
        simServer.verify();
    }

    @Test
    void applyMapsSimOutageDuringGet() {
        simServer.expect(requestTo(SCENARIO_URL)).andRespond(withStatus(HttpStatus.BAD_GATEWAY));
        assertBiz(502, "502", () -> service.apply(applyRequest(map("dist", "constant", "value", 11.0))));
        verifyNoInteractions(auditService);
        simServer.verify();
    }

    @Test
    void applyRejectsUnknownStationWithoutPutOrAudit() {
        simServer.expect(requestTo(SCENARIO_URL)).andRespond(withSuccess(json(scenario()), MediaType.APPLICATION_JSON));
        SimCalibrationApplyRequest request = applyRequest(map("dist", "constant", "value", 11.0));
        request.setStationId("st_missing");

        assertBiz(404, "不存在工位", () -> service.apply(request));

        verifyNoInteractions(auditService);
        simServer.verify();
    }

    @Test
    void applyMapsSimRejectionOnPut() {
        simServer.expect(requestTo(SCENARIO_URL)).andRespond(withSuccess(json(scenario()), MediaType.APPLICATION_JSON));
        simServer.expect(requestTo(SCENARIO_URL)).andExpect(method(HttpMethod.PUT))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY));

        assertBiz(502, "422", () -> service.apply(applyRequest(map("dist", "constant", "value", 11.0))));

        verifyNoInteractions(auditService);
        simServer.verify();
    }

    @Test
    void applyAcceptsEverySupportedDistributionTypeAtItsBounds() {
        Map<String, Object> scenarioDoc = scenario();
        simServer.expect(org.springframework.test.web.client.ExpectedCount.manyTimes(), requestTo(SCENARIO_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(json(scenarioDoc), MediaType.APPLICATION_JSON));
        simServer.expect(org.springframework.test.web.client.ExpectedCount.manyTimes(), requestTo(SCENARIO_URL))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withSuccess("{\"code\":200}", MediaType.APPLICATION_JSON));

        List<Map<String, Object>> distributions = List.of(
                map("dist", "constant", "value", 0.0),
                map("dist", "uniform", "min", 1.0, "max", 2.0),
                map("dist", "triangular", "min", 1.0, "mode", 1.5, "max", 2.0),
                map("dist", "normal", "mean", 5.0, "stdDev", 0.5, "min", 1.0, "max", 9.0),
                map("dist", "lognormal", "mu", 1.0, "sigma", 0.25),
                map("dist", "exponential", "mean", 4.0),
                map("dist", "empirical", "samples", List.of(1.0, 2.0, 3.0)));

        for (Map<String, Object> distribution : distributions) {
            Map<String, Object> result = service.apply(applyRequest(distribution));
            assertEquals(distribution.get("dist"), ((Map<?, ?>) result.get("distribution")).get("dist"));
        }
        simServer.verify();
    }
}
