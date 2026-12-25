package com.mes.dashboard.dispatch;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DispatchScenarioCommandGeneratorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final DispatchScenarioCommandGenerator generator = new DispatchScenarioCommandGenerator();

    private static Map<String, Object> json(String raw) {
        try {
            return MAPPER.readValue(raw, new TypeReference<>() {
            });
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static Map<String, Object> dist(String raw) {
        return json(raw);
    }

    private static final String DEMO_SCENARIO = """
            {
              "schemaVersion": "1.0",
              "scenarioId": "line-mes-01",
              "name": "Demo line",
              "zones": [
                {
                  "id": "zone_1",
                  "lines": [
                    {
                      "id": "line_1",
                      "stations": [
                        {
                          "id": "st_10",
                          "process": {
                            "cycleTime": {"dist": "constant", "value": 5},
                            "setup": 420.7,
                            "scrapRate": 0.01
                          }
                        },
                        {
                          "id": "st_20",
                          "tags": ["device:PLC-01", "other"],
                          "process": {
                            "cycleTime": {"dist": "triangular", "min": 55, "mode": 65, "max": 80},
                            "scrapRate": 0.0155
                          }
                        }
                      ]
                    }
                  ]
                }
              ],
              "products": [
                {"id": "p_SHAFT", "route": ["st_10", "st_20"]},
                {"id": "p_FLANGE", "route": ["st_10"]}
              ],
              "orders": [
                {"id": "wo_201", "productId": "p_SHAFT", "qty": 150},
                {"id": "wo_202", "productId": "p_FLANGE", "qty": 100},
                {"id": "wo_203", "productId": "p_SHAFT", "qty": 50}
              ]
            }
            """;

    @Test
    void meanCycleTimeSupportsEveryDistributionType() {
        assertEquals(5.0, generator.meanCycleTime(dist("{\"dist\":\"constant\",\"value\":5}"), "st"), 1e-9);
        assertEquals(15.0, generator.meanCycleTime(dist("{\"dist\":\"uniform\",\"min\":10,\"max\":20}"), "st"), 1e-9);
        assertEquals(200.0 / 3.0, generator.meanCycleTime(dist("{\"dist\":\"triangular\",\"min\":55,\"mode\":65,\"max\":80}"), "st"), 1e-9);
        assertEquals(25.0, generator.meanCycleTime(dist("{\"dist\":\"normal\",\"mean\":25,\"stdDev\":3}"), "st"), 1e-9);
        assertEquals(Math.exp(4.1 + 0.15 * 0.15 / 2.0),
                generator.meanCycleTime(dist("{\"dist\":\"lognormal\",\"mu\":4.1,\"sigma\":0.15}"), "st"), 1e-9);
        assertEquals(12.0, generator.meanCycleTime(dist("{\"dist\":\"exponential\",\"mean\":12}"), "st"), 1e-9);
        assertEquals(20.0, generator.meanCycleTime(dist("{\"dist\":\"empirical\",\"samples\":[10,20,30]}"), "st"), 1e-9);
    }

    @Test
    void rejectsUnsupportedOrMissingDistribution() {
        BizException unsupported = assertThrows(BizException.class,
                () -> generator.meanCycleTime(dist("{\"dist\":\"weibull\",\"lambda\":1}"), "st_10"));
        assertEquals(400, unsupported.getCode());
        assertTrue(unsupported.getMessage().contains("weibull"));

        BizException missing = assertThrows(BizException.class, () -> generator.meanCycleTime(null, "st_10"));
        assertEquals(400, missing.getCode());

        BizException missingParam = assertThrows(BizException.class,
                () -> generator.meanCycleTime(dist("{\"dist\":\"uniform\",\"min\":1}"), "st_10"));
        assertTrue(missingParam.getMessage().contains("max"));
    }

    @Test
    void generatesDocumentedPerStationRegisterBlockAndResolvesDevices() {
        List<DispatchCommandPlan> plans = generator.generate(json(DEMO_SCENARIO), "ignored-default");

        assertEquals(8, plans.size());
        // Station 0 (st_10): device falls back to scenarioId "line-mes-01".
        assertPlan(plans.get(0), "line-mes-01", "holding:40001", "50", "cycleTimeMeanSec", "st_10"); // floor(5*10)
        assertPlan(plans.get(1), "line-mes-01", "holding:40002", "420", "setupSec", "st_10");
        assertPlan(plans.get(2), "line-mes-01", "holding:40003", "100", "scrapRateBp", "st_10");
        assertPlan(plans.get(3), "line-mes-01", "holding:40011", "300", "orderQty", "st_10"); // 150 + 100 + 50
        // Station 1 (st_20): device overridden by tag, mean = (55+65+80)/3 = 66.666 -> floor(666.66) = 666.
        assertPlan(plans.get(4), "PLC-01", "holding:40021", "666", "cycleTimeMeanSec", "st_20");
        assertPlan(plans.get(5), "PLC-01", "holding:40022", "0", "setupSec", "st_20");
        assertPlan(plans.get(6), "PLC-01", "holding:40023", "155", "scrapRateBp", "st_20"); // round(0.0155*10000)
        assertPlan(plans.get(7), "PLC-01", "holding:40031", "200", "orderQty", "st_20"); // 150 + 50
        assertTrue(plans.stream().allMatch(plan -> "UInt16".equals(plan.dataType())));
    }

    @Test
    void lognormalAndOverflowValuesAreFlooredAndClamped() {
        Map<String, Object> scenario = json("""
                {
                  "scenarioId": "s1",
                  "metadata": {"deviceId": "meta-dev"},
                  "zones": [{"id": "z", "lines": [{"id": "l", "stations": [
                    {"id": "st_1", "process": {"cycleTime": {"dist": "lognormal", "mu": 4.1, "sigma": 0.15}, "setup": 99999, "scrapRate": 3}}
                  ]}]}],
                  "products": [{"id": "p", "route": ["st_1"]}],
                  "orders": [{"id": "o", "productId": "p", "qty": 70000}]
                }
                """);
        List<DispatchCommandPlan> plans = generator.generate(scenario, "fallback");
        assertEquals("meta-dev", plans.get(0).deviceId());
        assertEquals(String.valueOf((long) Math.floor(Math.exp(4.1 + 0.15 * 0.15 / 2.0) * 10)), plans.get(0).valueText());
        assertEquals("65535", plans.get(1).valueText()); // setup clamped
        assertEquals("10000", plans.get(2).valueText()); // scrap rate clamped to 100%
        assertEquals("65535", plans.get(3).valueText()); // qty clamped
    }

    @Test
    void usesExplicitDefaultDeviceWhenScenarioHasNoIdOrMetadata() {
        Map<String, Object> scenario = json("""
                {
                  "zones": [{"id": "z", "lines": [{"id": "l", "stations": [
                    {"id": "st_1", "process": {"cycleTime": {"dist": "constant", "value": 1}}}
                  ]}]}]
                }
                """);
        List<DispatchCommandPlan> plans = generator.generate(scenario, "custom-device");
        assertEquals("custom-device", plans.get(0).deviceId());
        assertEquals("10", plans.get(0).valueText());
        assertEquals("0", plans.get(3).valueText()); // no orders -> orderQty 0
    }

    @Test
    void rejectsScenariosWithoutStations() {
        BizException noZones = assertThrows(BizException.class,
                () -> generator.generate(json("{\"scenarioId\":\"x\"}"), "x"));
        assertEquals(400, noZones.getCode());

        BizException noStations = assertThrows(BizException.class,
                () -> generator.generate(json("{\"zones\":[{\"id\":\"z\",\"lines\":[{\"id\":\"l\",\"stations\":[]}]}]}"), "x"));
        assertEquals(400, noStations.getCode());
        assertTrue(noStations.getMessage().contains("no stations"));

        BizException missingCycle = assertThrows(BizException.class, () -> generator.generate(json("""
                {"zones":[{"id":"z","lines":[{"id":"l","stations":[{"id":"st_1","process":{}}]}]}]}
                """), "x"));
        assertTrue(missingCycle.getMessage().contains("st_1"));
    }

    @Test
    void defaultRollbackValueIsZero() {
        assertEquals("0", DispatchScenarioCommandGenerator.defaultValueFor("UInt16"));
        assertEquals("0", DispatchScenarioCommandGenerator.defaultValueFor("Float32"));
        assertEquals("0", DispatchScenarioCommandGenerator.defaultValueFor(null));
    }

    private static void assertPlan(DispatchCommandPlan plan, String deviceId, String address, String value,
                                   String parameter, String stationId) {
        assertEquals(deviceId, plan.deviceId(), "deviceId for " + address);
        assertEquals(address, plan.address());
        assertEquals(value, plan.valueText(), "value for " + address);
        assertEquals(parameter, plan.parameter(), "parameter for " + address);
        assertEquals(stationId, plan.stationId());
    }
}
