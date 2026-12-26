package com.mes.dashboard.service;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TwinPointMappingEngineTest {

    private final TwinPointMappingEngine engine = new TwinPointMappingEngine();

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    private double num(Object raw, String type, Map<String, Object> mapping) {
        Object value = engine.mapValue(raw, type, mapping);
        assertInstanceOf(Number.class, value);
        return ((Number) value).doubleValue();
    }

    /* ==================== number: scale / offset / clamp ==================== */

    @Test
    void appliesScaleThenOffset() {
        // 100 * 0.1 + (-5) = 5.0
        assertEquals(5.0, num(100, "number", map("scale", 0.1, "offset", -5)), 1e-9);
        assertEquals(100.0, num(100, null, null), 1e-9, "no mapping keeps the raw numeric value");
        assertEquals(10.0, num(10, "number", Map.of()), 1e-9);
    }

    @Test
    void acceptsNumericStringsAndNumericMappingFields() {
        // "12.5" * "2" + "1" = 26.0
        assertEquals(26.0, num("12.5", "number", map("scale", "2", "offset", "1")), 1e-9);
    }

    @Test
    void clampsResultIntoMinMaxRange() {
        // 150 * 0.1 = 15 -> clamped to 10
        assertEquals(10.0, num(150, "number", map("scale", 0.1, "max", 10)), 1e-9);
        // -100 -> clamped to 0
        assertEquals(0.0, num(-100, "number", map("min", 0)), 1e-9);
        // within range untouched
        assertEquals(7.5, num(75, "number", map("scale", 0.1, "min", 0, "max", 10)), 1e-9);
        // enum translation happens before numeric transform: 2 -> 10, *2 + 1 = 21 -> max 20
        assertEquals(20.0, num(2, "number", map("enumMap", Map.of("2", 10), "scale", 2, "offset", 1, "max", 20)), 1e-9);
    }

    /* ==================== enum ==================== */

    @Test
    void translatesEnumKeysWithNumericAndStringRawValues() {
        Map<String, Object> mapping = map("enumMap", map("0", "IDLE", "1", "RUNNING", "2", "ALARM"));
        assertEquals("RUNNING", engine.mapValue(1, "enum", mapping));
        assertEquals("RUNNING", engine.mapValue("1", "enum", mapping));
        assertEquals("RUNNING", engine.mapValue(1.0, "enum", mapping), "integral doubles use the integer key");
        assertEquals("IDLE", engine.mapValue(" 0 ", "enum", mapping));
        assertEquals("ALARM", engine.mapValue("2", "enum", mapping));
    }

    @Test
    void usesEnumDefaultWhenKeyIsMissingAndFailsOtherwise() {
        Map<String, Object> mapping = map("enumMap", map("1", "RUNNING"), "enumDefault", "UNKNOWN");
        assertEquals("UNKNOWN", engine.mapValue(9, "enum", mapping));
        assertEquals("UNKNOWN", engine.mapValue("foo", "enum", mapping));

        Map<String, Object> strict = map("enumMap", map("1", "RUNNING"));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> engine.mapValue(2, "enum", strict));
        assertTrue(ex.getMessage().contains("枚举映射未命中"));
        assertTrue(ex.getMessage().contains("2"));
    }

    @Test
    void enumMapCanMapToNonStringScalars() {
        Map<String, Object> mapping = map("enumMap", map("1", true, "0", false));
        assertEquals(true, engine.mapValue(1, "boolean", mapping));
        assertEquals(false, engine.mapValue("0", "boolean", mapping));
    }

    /* ==================== bitIndex ==================== */

    @Test
    void extractsSingleBitsFromIntegerRawValues() {
        // 10 = 0b1010
        assertEquals(1.0, num(10, "number", map("bitIndex", 1)), 1e-9);
        assertEquals(0.0, num(10, "number", map("bitIndex", 0)), 1e-9);
        assertEquals(1.0, num(10, "number", map("bitIndex", 3)), 1e-9);
        assertEquals(1.0, num("10", "number", map("bitIndex", 1)), 1e-9);
        // bit extraction feeds scale/offset: bit1=1 -> 1*100 + 5 = 105
        assertEquals(105.0, num(10, "number", map("bitIndex", 1, "scale", 100, "offset", 5)), 1e-9);
        // bit index from a string field
        assertEquals(1.0, num(4, "number", map("bitIndex", "2")), 1e-9);
    }

    @Test
    void extractsBitsAsBooleans() {
        assertEquals(true, engine.mapValue(0b100, "boolean", map("bitIndex", 2)));
        assertEquals(false, engine.mapValue(0b100, "boolean", map("bitIndex", 1)));
        assertEquals(true, engine.mapValue("7", "boolean", map("bitIndex", 0)));
    }

    @Test
    void bitIndexRejectsNonIntegralRawValues() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> engine.mapValue(10.5, "number", map("bitIndex", 1)));
        assertTrue(ex.getMessage().contains("整数"));
        assertThrows(IllegalArgumentException.class, () -> engine.mapValue("abc", "number", map("bitIndex", 1)));
    }

    /* ==================== type coercion ==================== */

    @Test
    void coercesBooleansFromNumbersStringsAndCustomValues() {
        assertEquals(true, engine.mapValue(1, "boolean", null));
        assertEquals(false, engine.mapValue(0, "boolean", null));
        assertEquals(true, engine.mapValue("true", "boolean", null));
        assertEquals(true, engine.mapValue("ON", "boolean", null));
        assertEquals(false, engine.mapValue("off", "boolean", null));
        assertEquals(true, engine.mapValue(5, "boolean", map("trueValue", 5, "falseValue", 6)));
        assertEquals(false, engine.mapValue("6", "boolean", map("trueValue", 5, "falseValue", 6)));
        assertEquals(true, engine.mapValue(true, "boolean", null));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> engine.mapValue(2, "boolean", null));
        assertTrue(ex.getMessage().contains("boolean"));
        assertThrows(IllegalArgumentException.class, () -> engine.mapValue("maybe", "boolean", null));
    }

    @Test
    void coercesStringsAndEnums() {
        assertEquals("42", engine.mapValue(42, "string", null));
        assertEquals("42", engine.mapValue(42.0, "string", null));
        assertEquals("12.5", engine.mapValue(12.5, "string", null));
        assertEquals("true", engine.mapValue(true, "string", null));
        assertEquals("hello", engine.mapValue("hello", "string", null));
    }

    @Test
    void rejectsNullNonScalarAndUnparseableRawValues() {
        assertThrows(IllegalArgumentException.class, () -> engine.mapValue(null, "number", null));
        assertThrows(IllegalArgumentException.class, () -> engine.mapValue(Map.of("v", 1), "number", null));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> engine.mapValue("abc", "number", null));
        assertTrue(ex.getMessage().contains("abc"));
    }

    /* ==================== validation ==================== */

    @Test
    void normalizeValueTypeDefaultsAndRejectsUnknown() {
        assertEquals("number", engine.normalizeValueType(null));
        assertEquals("number", engine.normalizeValueType("  "));
        assertEquals("enum", engine.normalizeValueType(" ENUM "));
        assertTrue(TwinPointMappingEngine.VALUE_TYPES.contains(engine.normalizeValueType("Boolean")));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> engine.normalizeValueType("date"));
        assertTrue(ex.getMessage().contains("valueType"));
    }

    @Test
    void validateAcceptsWellFormedMapping() {
        engine.validate("number", map("scale", 0.1, "offset", 1, "min", 0, "max", 100, "bitIndex", 3));
        engine.validate("enum", map("enumMap", map("1", "RUNNING"), "enumDefault", "IDLE"));
        engine.validate("boolean", map("trueValue", 1, "falseValue", 0));
        engine.validate("number", null);
        engine.validate("number", Map.of());
    }

    @Test
    void validateRejectsUnknownKeysAndInvalidValues() {
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("number", map("scal", 0.1))).getMessage().contains("scal"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("number", map("scale", "abc"))).getMessage().contains("scale"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("number", map("offset", "NaN"))).getMessage().contains("offset"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("number", map("min", 10, "max", 5))).getMessage().contains("min"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("number", map("bitIndex", 64))).getMessage().contains("bitIndex"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("number", map("bitIndex", -1))).getMessage().contains("bitIndex"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("number", map("bitIndex", 1.5))).getMessage().contains("bitIndex"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("enum", map("enumMap", Map.of()))).getMessage().contains("enumMap"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("enum", map("enumMap", "not-a-map"))).getMessage().contains("enumMap"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("enum", map("enumMap", map("1", map("nested", true))))).getMessage().contains("标量"));
        assertTrue(assertThrows(IllegalArgumentException.class,
                () -> engine.validate("enum", map("enumDefault", java.util.List.of(1)))).getMessage().contains("标量"));
        assertThrows(IllegalArgumentException.class, () -> engine.validate("date", Map.of()));
    }

    @Test
    void scalarKeyFormatsNumbersAndBooleans() {
        assertEquals("1", TwinPointMappingEngine.scalarKey(1));
        assertEquals("1", TwinPointMappingEngine.scalarKey(1.0d));
        assertEquals("1.5", TwinPointMappingEngine.scalarKey(1.5d));
        assertEquals(" true ", " " + TwinPointMappingEngine.scalarKey(true) + " ");
        assertEquals("RUN", TwinPointMappingEngine.scalarKey(" RUN "));
        assertEquals("", TwinPointMappingEngine.scalarKey(null));
        assertFalse(TwinPointMappingEngine.scalarKey(0).contains("."));
    }
}
