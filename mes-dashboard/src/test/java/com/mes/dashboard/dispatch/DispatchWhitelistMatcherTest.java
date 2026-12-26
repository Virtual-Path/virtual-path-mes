package com.mes.dashboard.dispatch;

import com.mes.dashboard.entity.DispatchWhitelist;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DispatchWhitelistMatcherTest {

    private static DispatchWhitelist entry(String deviceId, String pattern, String dataType, int enabled) {
        DispatchWhitelist entry = new DispatchWhitelist();
        entry.setDeviceId(deviceId);
        entry.setAddressPattern(pattern);
        entry.setDataType(dataType);
        entry.setEnabled(enabled);
        return entry;
    }

    @Test
    void exactAddressMatchRequiresSameDeviceAndType() {
        DispatchWhitelist exact = entry("PLC-01", "holding:40001", "UInt16", 1);
        assertTrue(DispatchWhitelistMatcher.matches("PLC-01", "holding:40001", "UInt16", exact));
        assertTrue(DispatchWhitelistMatcher.matches("plc-01", "HOLDING:40001", "uint16", exact));
        assertFalse(DispatchWhitelistMatcher.matches("PLC-01", "holding:40002", "UInt16", exact));
        assertFalse(DispatchWhitelistMatcher.matches("PLC-02", "holding:40001", "UInt16", exact));
        assertFalse(DispatchWhitelistMatcher.matches("PLC-01", "holding:40001", "Float32", exact));
    }

    @Test
    void prefixWildcardMatchesTrailingStarOnly() {
        DispatchWhitelist allHolding = entry("line-mes-01", "holding:*", "*", 1);
        assertTrue(DispatchWhitelistMatcher.matches("line-mes-01", "holding:40001", "UInt16", allHolding));
        assertTrue(DispatchWhitelistMatcher.matches("line-mes-01", "holding:49999", "Float32", allHolding));
        assertFalse(DispatchWhitelistMatcher.matches("line-mes-01", "coil:00001", "UInt16", allHolding));

        DispatchWhitelist range = entry("PLC-01", "holding:400*", "UInt16", 1);
        assertTrue(DispatchWhitelistMatcher.matches("PLC-01", "holding:40001", "UInt16", range));
        assertTrue(DispatchWhitelistMatcher.matches("PLC-01", "holding:40099", "UInt16", range));
        assertFalse(DispatchWhitelistMatcher.matches("PLC-01", "holding:40100", "UInt16", range));
        assertFalse(DispatchWhitelistMatcher.matches("PLC-01", "holding:40001", "Int16", range));
    }

    @Test
    void dataTypeWildcardAndAnyMatchEverything() {
        DispatchWhitelist wildcard = entry("d", "holding:*", null, 1);
        assertTrue(DispatchWhitelistMatcher.matches("d", "holding:1", "Float32", wildcard));
        DispatchWhitelist any = entry("d", "holding:*", "ANY", 1);
        assertTrue(DispatchWhitelistMatcher.matches("d", "holding:1", "Boolean", any));
        DispatchWhitelist star = entry("d", "*", "UInt16", 1);
        assertTrue(DispatchWhitelistMatcher.matches("d", "coil:1", "UInt16", star));
        assertFalse(DispatchWhitelistMatcher.matches("d", "coil:1", "Float32", star));
    }

    @Test
    void disabledEntriesNeverMatch() {
        DispatchWhitelist disabled = entry("line-mes-01", "holding:*", "*", 0);
        assertFalse(DispatchWhitelistMatcher.matches("line-mes-01", "holding:40001", "UInt16", disabled));
        assertFalse(DispatchWhitelistMatcher.isEnabled(null));
    }

    @Test
    void patternEdgeCasesDoNotMatch() {
        assertFalse(DispatchWhitelistMatcher.patternMatches("holding:40001", "hold*ing:40001"));
        assertFalse(DispatchWhitelistMatcher.patternMatches("holding:40001", ""));
        assertFalse(DispatchWhitelistMatcher.patternMatches("holding:40001", null));
        assertFalse(DispatchWhitelistMatcher.patternMatches(null, "holding:*"));
        assertTrue(DispatchWhitelistMatcher.patternMatches("anything", "*"));
        // the prefix before '*' can itself be empty only for the universal "*" pattern
        assertFalse(DispatchWhitelistMatcher.patternMatches("anything", "**"));
    }

    @Test
    void findViolationsListsCommandsWithoutAnEnabledMatchingEntry() {
        List<DispatchCommandPlan> commands = List.of(
                new DispatchCommandPlan("line-mes-01", "holding:40001", "UInt16", "50", "cycleTimeMeanSec", "st_10"),
                new DispatchCommandPlan("line-mes-01", "coil:00001", "UInt16", "1", "flag", "st_10"),
                new DispatchCommandPlan("PLC-01", "holding:40021", "UInt16", "666", "cycleTimeMeanSec", "st_20"));
        List<DispatchWhitelist> whitelist = List.of(
                entry("line-mes-01", "holding:*", "*", 1),
                entry("line-mes-01", "coil:*", "*", 0), // disabled
                entry("PLC-01", "holding:400*", "UInt16", 1));

        List<String> violations = DispatchWhitelistMatcher.findViolations(commands, whitelist);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("line-mes-01"));
        assertTrue(violations.get(0).contains("coil:00001"));
    }
}
