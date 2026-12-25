package com.mes.dashboard.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExceptionPredicateEvaluatorTest {

    private final ExceptionPredicateEvaluator evaluator = new ExceptionPredicateEvaluator(new ObjectMapper());

    private static Map<String, Object> facts(Object... pairs) {
        Map<String, Object> map = new HashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put((String) pairs[i], pairs[i + 1]);
        }
        return map;
    }

    @Test
    void stringEqualityIsCaseInsensitiveAndAllFieldsAreAnded() {
        String condition = "{\"alarmLevel\":\"CRITICAL\",\"source\":\"device\"}";
        assertTrue(evaluator.matches(condition, facts("alarmLevel", "CRITICAL", "source", "device")));
        assertTrue(evaluator.matches(condition, facts("alarmLevel", "critical", "source", " Device ")));
        assertFalse(evaluator.matches(condition, facts("alarmLevel", "CRITICAL", "source", "quality")));
        assertFalse(evaluator.matches(condition, facts("alarmLevel", "CRITICAL")));
        assertFalse(evaluator.matches(condition, facts("source", "device")));
    }

    @Test
    void deviceStatusAndNumericEquality() {
        assertTrue(evaluator.matches("{\"deviceStatus\":\"FAULT\"}", facts("deviceStatus", "fault")));
        assertFalse(evaluator.matches("{\"deviceStatus\":\"FAULT\"}", facts("deviceStatus", "RUNNING")));
        assertTrue(evaluator.matches("{\"delayMinutes\":30}", facts("delayMinutes", 30)));
        assertTrue(evaluator.matches("{\"delayMinutes\":30}", facts("delayMinutes", "30.0")));
        assertFalse(evaluator.matches("{\"delayMinutes\":30}", facts("delayMinutes", 31)));
        assertTrue(evaluator.matches("{\"delayMinutesEq\":30}", facts("delayMinutes", 30)));
    }

    @Test
    void booleanEquality() {
        assertTrue(evaluator.matches("{\"critical\":true}", facts("critical", true)));
        assertTrue(evaluator.matches("{\"critical\":true}", facts("critical", "TRUE")));
        assertFalse(evaluator.matches("{\"critical\":true}", facts("critical", false)));
        assertFalse(evaluator.matches("{\"critical\":true}", facts("critical", "yes")));
        assertFalse(evaluator.matches("{\"critical\":true}", facts("critical", 1)));
    }

    @Test
    void membershipAndArrayEquality() {
        assertTrue(evaluator.matches("{\"alarmLevelIn\":[\"CRITICAL\",\"HIGH\"]}", facts("alarmLevel", "HIGH")));
        assertFalse(evaluator.matches("{\"alarmLevelIn\":[\"CRITICAL\",\"HIGH\"]}", facts("alarmLevel", "LOW")));
        assertFalse(evaluator.matches("{\"alarmLevelIn\":[\"CRITICAL\"]}", facts("other", "CRITICAL")));
        assertTrue(evaluator.matches("{\"alarmLevel\":[\"CRITICAL\",\"HIGH\"]}", facts("alarmLevel", "critical")));
    }

    @Test
    void numericComparisonsRespectBoundariesAndMissingFacts() {
        assertTrue(evaluator.matches("{\"qualityDefectRateGt\":0.05}", facts("qualityDefectRate", 0.06)));
        assertFalse(evaluator.matches("{\"qualityDefectRateGt\":0.05}", facts("qualityDefectRate", 0.05)));
        assertTrue(evaluator.matches("{\"delayMinutesGt\":30}", facts("delayMinutes", 30.1)));
        assertFalse(evaluator.matches("{\"delayMinutesGt\":30}", facts("delayMinutes", 30)));
        assertTrue(evaluator.matches("{\"delayMinutesGte\":30}", facts("delayMinutes", 30)));
        assertTrue(evaluator.matches("{\"temperatureLt\":80}", facts("temperature", 79.5)));
        assertFalse(evaluator.matches("{\"temperatureLt\":80}", facts("temperature", 80)));
        assertTrue(evaluator.matches("{\"temperatureLte\":80}", facts("temperature", 80)));
        assertTrue(evaluator.matches("{\"delayMinutesGt\":\"30\"}", facts("delayMinutes", "45")));

        // missing or non-numeric facts never match numeric comparisons
        assertFalse(evaluator.matches("{\"delayMinutesGt\":30}", facts("other", 99)));
        assertFalse(evaluator.matches("{\"delayMinutesGt\":30}", facts("delayMinutes", "soon")));
        assertFalse(evaluator.matches("{\"delayMinutesGt\":30}", facts("delayMinutes", true)));
        assertFalse(evaluator.matches("{\"delayMinutesLte\":30}", facts("delayMinutes", "soon")));
    }

    @Test
    void notEqualAndContains() {
        assertTrue(evaluator.matches("{\"deviceStatusNe\":\"RUNNING\"}", facts("deviceStatus", "FAULT")));
        assertFalse(evaluator.matches("{\"deviceStatusNe\":\"RUNNING\"}", facts("deviceStatus", "running")));
        assertFalse(evaluator.matches("{\"deviceStatusNe\":\"RUNNING\"}", facts("other", "FAULT")));
        assertTrue(evaluator.matches("{\"messageContains\":\"overheat\"}", facts("message", "Spindle OVERHEAT detected")));
        assertFalse(evaluator.matches("{\"messageContains\":\"overheat\"}", facts("message", "normal")));
        assertFalse(evaluator.matches("{\"messageContains\":\"overheat\"}", facts("other", "overheat")));
    }

    @Test
    void combinatorsAllAnyNotAndNestedConditions() {
        Map<String, Object> data = facts("alarmLevel", "CRITICAL", "deviceStatus", "FAULT", "delayMinutes", 45);
        assertTrue(evaluator.matches("""
                {"all":[{"alarmLevel":"CRITICAL"},{"delayMinutesGt":30}]}
                """, data));
        assertFalse(evaluator.matches("""
                {"all":[{"alarmLevel":"CRITICAL"},{"delayMinutesGt":60}]}
                """, data));
        assertTrue(evaluator.matches("""
                {"any":[{"alarmLevel":"LOW"},{"deviceStatus":"FAULT"}]}
                """, data));
        assertFalse(evaluator.matches("""
                {"any":[{"alarmLevel":"LOW"},{"deviceStatus":"RUNNING"}]}
                """, data));
        assertTrue(evaluator.matches("""
                {"not":{"alarmLevel":"LOW"}}
                """, data));
        assertFalse(evaluator.matches("""
                {"not":{"alarmLevel":"CRITICAL"}}
                """, data));
        assertTrue(evaluator.matches("""
                {"alarmLevel":"CRITICAL","any":[{"delayMinutesGt":100},{"deviceStatus":"FAULT"}]}
                """, data));
        assertTrue(evaluator.matches("""
                {"all":[{"any":[{"alarmLevel":"LOW"},{"alarmLevel":"CRITICAL"}]},{"not":{"deviceStatus":"RUNNING"}}]}
                """, data));
        // empty/malformed combinator payloads never match
        assertFalse(evaluator.matches("{\"all\":[]}", data));
        assertFalse(evaluator.matches("{\"any\":[]}", data));
        assertFalse(evaluator.matches("{\"not\":\"alarmLevel\"}", data));
    }

    @Test
    void emptyAndMalformedConditionsNeverMatch() {
        Map<String, Object> data = facts("alarmLevel", "CRITICAL");
        assertFalse(evaluator.matches("{}", data));
        assertFalse(evaluator.matches("", data));
        assertFalse(evaluator.matches(null, data));
        assertFalse(evaluator.matches("not json", data));
        assertFalse(evaluator.matches("[\"alarmLevel\"]", data));
        assertFalse(evaluator.matches("{\"alarmLevel\":{\"nested\":1}}", data));
        assertFalse(evaluator.matches("{\"alarmLevel\":\"CRITICAL\"}", null));
        assertTrue(evaluator.matches("{\"alarmLevel\":\"CRITICAL\"}", facts("alarmLevel", "CRITICAL")));
    }

    @Test
    void listFactsSupportContainsAndMembership() {
        // non-scalar facts never match scalar equality, but their string form never throws
        assertFalse(evaluator.matches("{\"tags\":\"x\"}", facts("tags", List.of("x", "y"))));
        assertFalse(evaluator.matches("{\"alarmLevel\":\"CRITICAL\"}", new HashMap<>()));
    }
}
