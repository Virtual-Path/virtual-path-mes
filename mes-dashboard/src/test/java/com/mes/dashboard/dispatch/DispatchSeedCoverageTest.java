package com.mes.dashboard.dispatch;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.dashboard.entity.DispatchWhitelist;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Guards the M6 demo whitelist seeds in {@code sql/V29__dispatch_exceptions.sql} and
 * {@code sql/init.sql}: both files must seed the same enabled rows, and the shipped reference
 * scenario must generate only commands that are covered by those rows.
 *
 * <p>Regression guard: the reference scenario {@code scenario-inspection-line.json} has no
 * {@code device:<id>} station tags and no {@code metadata.deviceId}, so its commands resolve to
 * the scenario id ({@code scn_inspection_line}); the original seeds only covered
 * {@code line-mes-01} / {@code PLC-01} and rejected batch creation with a whitelist violation.</p>
 */
class DispatchSeedCoverageTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern WHITELIST_ROW = Pattern.compile(
            "\\('([^']+)',\\s*'([^']+)',\\s*'([^']+)',\\s*(\\d+),");
    private static final Pattern WHITELIST_BLOCK = Pattern.compile(
            "INSERT\\s+(?:IGNORE\\s+)?INTO\\s+`?dispatch_whitelist`?\\s*\\([^)]*\\)\\s*VALUES(.*?);",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private final DispatchScenarioCommandGenerator generator = new DispatchScenarioCommandGenerator();

    private static Path repoFile(String relative) {
        Path direct = Path.of(relative);
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path parent = Path.of("..").resolve(relative);
        if (Files.isRegularFile(parent)) {
            return parent;
        }
        throw new IllegalStateException("Test fixture not found: " + relative);
    }

    private static List<DispatchWhitelist> parseSeeds(String relativeSqlPath) throws Exception {
        String sql = Files.readString(repoFile(relativeSqlPath), StandardCharsets.UTF_8);
        Matcher block = WHITELIST_BLOCK.matcher(sql);
        assertTrue(block.find(), "dispatch_whitelist INSERT block missing from " + relativeSqlPath);
        List<DispatchWhitelist> rows = new ArrayList<>();
        Matcher row = WHITELIST_ROW.matcher(block.group(1));
        while (row.find()) {
            DispatchWhitelist entry = new DispatchWhitelist();
            entry.setDeviceId(row.group(1));
            entry.setAddressPattern(row.group(2));
            entry.setDataType(row.group(3));
            entry.setEnabled(Integer.parseInt(row.group(4)));
            rows.add(entry);
        }
        return rows;
    }

    private static Set<String> keys(List<DispatchWhitelist> rows) {
        Set<String> out = new LinkedHashSet<>();
        for (DispatchWhitelist row : rows) {
            out.add(row.getDeviceId() + "|" + row.getAddressPattern() + "|" + row.getDataType() + "|" + row.getEnabled());
        }
        return out;
    }

    @Test
    void v29AndInitSqlSeedTheSameWhitelistRows() throws Exception {
        List<DispatchWhitelist> migrationRows = parseSeeds("sql/V29__dispatch_exceptions.sql");
        List<DispatchWhitelist> initRows = parseSeeds("sql/init.sql");

        assertFalse(migrationRows.isEmpty(), "V29 must seed demo whitelist rows");
        assertEquals(keys(migrationRows), keys(initRows),
                "init.sql must fold the same dispatch_whitelist seeds as V29");
        Set<String> devices = new LinkedHashSet<>();
        for (DispatchWhitelist row : migrationRows) {
            devices.add(row.getDeviceId());
        }
        assertTrue(devices.containsAll(Set.of("line-mes-01", "PLC-01", "scn_inspection_line", "scn_machining_cell")),
                "expected demo devices in whitelist seeds, got " + devices);
    }

    @Test
    void shippedInspectionLineScenarioCommandsAreCoveredBySeededWhitelist() throws Exception {
        Map<String, Object> scenario = MAPPER.readValue(
                Files.readString(repoFile("contracts/sim/examples/scenario-inspection-line.json"), StandardCharsets.UTF_8),
                new TypeReference<>() {
                });
        String scenarioId = String.valueOf(scenario.get("scenarioId"));
        List<DispatchCommandPlan> plans = generator.generate(scenario, scenarioId);
        List<DispatchWhitelist> whitelist = parseSeeds("sql/V29__dispatch_exceptions.sql");

        assertEquals(16, plans.size());
        assertTrue(plans.stream().allMatch(p -> scenarioId.equals(p.deviceId())),
                "scenario without metadata.deviceId / device: tags resolves commands to the scenario id");
        List<String> violations = DispatchWhitelistMatcher.findViolations(plans, whitelist);
        assertTrue(violations.isEmpty(), "seeded whitelist must cover the reference scenario: " + violations);
    }

    @Test
    void unseededDeviceIsStillRejectedByWhitelist() throws Exception {
        Map<String, Object> scenario = MAPPER.readValue(
                Files.readString(repoFile("contracts/sim/examples/scenario-inspection-line.json"), StandardCharsets.UTF_8),
                new TypeReference<>() {
                });
        scenario.put("metadata", Map.of("deviceId", "not-whitelisted-device"));
        List<DispatchCommandPlan> plans = generator.generate(scenario, "scn_inspection_line");
        List<String> violations = DispatchWhitelistMatcher.findViolations(
                plans, parseSeeds("sql/V29__dispatch_exceptions.sql"));
        assertFalse(violations.isEmpty());
        assertTrue(violations.get(0).contains("not-whitelisted-device"));
    }
}
