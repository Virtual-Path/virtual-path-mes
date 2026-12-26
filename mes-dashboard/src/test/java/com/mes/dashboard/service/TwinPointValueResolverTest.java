package com.mes.dashboard.service;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TwinPointValueResolverTest {

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    @Test
    void resolvesFlatAndNestedTelemetryKeys() {
        Map<String, Object> flat = map("deviceCode", "DEV-1", "temperature", 45.2, "speed", 1200);
        assertEquals(Optional.of(45.2), TwinPointValueResolver.resolve(flat, "temperature"));
        assertEquals(Optional.of(1200), TwinPointValueResolver.resolve(flat, " speed "));

        Map<String, Object> nested = map("deviceId", "DEV-1", "status", "ONLINE",
                "data", map("temperature", 40.5, "speed", 900),
                "params", map("pressure", 3.2, "speed", 111));
        assertEquals(Optional.of(40.5), TwinPointValueResolver.resolve(nested, "temperature"));
        assertEquals(Optional.of(900), TwinPointValueResolver.resolve(nested, "speed"), "data wins over params");
        assertEquals(Optional.of(3.2), TwinPointValueResolver.resolve(nested, "pressure"));
        assertEquals(Optional.of("ONLINE"), TwinPointValueResolver.resolve(nested, "status"), "top-level fallback");
        assertEquals(Optional.of(40.5), TwinPointValueResolver.resolve(nested, "data.temperature"));
        assertEquals(Optional.empty(), TwinPointValueResolver.resolve(nested, "missing"));
    }

    @Test
    void resolvesMqttAliases() {
        Map<String, Object> record = map("data", map("speed", 1500, "nested.value", 7), "status", "ALARM");
        assertEquals(Optional.of(1500), TwinPointValueResolver.resolve(record, "mqtt:speed"));
        assertEquals(Optional.of("ALARM"), TwinPointValueResolver.resolve(record, "mqtt:status"));
        assertEquals(Optional.of(7), TwinPointValueResolver.resolve(record, "tag:nested.value"));
        assertEquals(Optional.of(7), TwinPointValueResolver.resolve(record, "telemetry:nested.value"));
        assertEquals(Optional.of(1500), TwinPointValueResolver.resolve(record, "MQTT:speed"), "namespace is case-insensitive");
        assertEquals(Optional.empty(), TwinPointValueResolver.resolve(record, "mqtt:unknown"));
    }

    @Test
    void resolvesHoldingRegisterKeysFromMapsAndLists() {
        Map<String, Object> mapContainer = map("deviceId", "PLC-1",
                "data", map("holding", map("40001", 7, "40002", 0)),
                "params", map("registers", map("10", 3)));
        assertEquals(Optional.of(7), TwinPointValueResolver.resolve(mapContainer, "holding:40001"));
        assertEquals(Optional.of(0), TwinPointValueResolver.resolve(mapContainer, "register:40002"));
        assertEquals(Optional.of(3), TwinPointValueResolver.resolve(mapContainer, "holding:10"));
        assertEquals(Optional.of(7), TwinPointValueResolver.resolve(mapContainer, "coil:40001"));
        assertEquals(Optional.of(7), TwinPointValueResolver.resolve(mapContainer, "holding.40001"));

        List<Object> registers = new ArrayList<>(List.of(11, 22, 33));
        Map<String, Object> listContainer = map("data", map("holding", registers));
        assertEquals(Optional.of(33), TwinPointValueResolver.resolve(listContainer, "holding:2"));
        assertEquals(Optional.empty(), TwinPointValueResolver.resolve(listContainer, "holding:9"));
    }

    @Test
    void resolvesDbBlockKeysInSeveralShapes() {
        Map<String, Object> flatDb = map("data", map("db1", map("0", 42, "4", 99)));
        assertEquals(Optional.of(42), TwinPointValueResolver.resolve(flatDb, "db:1:0"));
        assertEquals(Optional.of(99), TwinPointValueResolver.resolve(flatDb, "db:1:4"));

        Map<String, Object> nestedDb = map("params", map("db", map("2", map("0", 5))));
        assertEquals(Optional.of(5), TwinPointValueResolver.resolve(nestedDb, "db:2:0"));

        Map<String, Object> flatKeyDb = map("data", map("db", map("1:0", 8)));
        assertEquals(Optional.of(8), TwinPointValueResolver.resolve(flatKeyDb, "db:1:0"));

        Map<String, Object> listDb = map("data", map("db1", List.of(3, 4, 5)));
        assertEquals(Optional.of(5), TwinPointValueResolver.resolve(listDb, "db:1:2"));
        assertEquals(Optional.empty(), TwinPointValueResolver.resolve(listDb, "db:2:0"));
    }

    @Test
    void returnsEmptyForMissingBlankOrNullValues() {
        Map<String, Object> record = map("data", map("temperature", null, "speed", 0), "zero", 0, "flag", false);
        assertEquals(Optional.empty(), TwinPointValueResolver.resolve(record, "temperature"), "null values are skipped");
        assertEquals(Optional.of(0), TwinPointValueResolver.resolve(record, "speed"), "zero is a real value");
        assertEquals(Optional.of(0), TwinPointValueResolver.resolve(record, "zero"));
        assertEquals(Optional.of(false), TwinPointValueResolver.resolve(record, "flag"));
        assertEquals(Optional.empty(), TwinPointValueResolver.resolve(record, " "));
        assertEquals(Optional.empty(), TwinPointValueResolver.resolve(record, null));
        assertEquals(Optional.empty(), TwinPointValueResolver.resolve(null, "speed"));
        assertEquals(Optional.empty(), TwinPointValueResolver.resolve(record, "unknown:key"));
        assertTrue(TwinPointValueResolver.resolve(record, "a.b.c").isEmpty());
    }
}
