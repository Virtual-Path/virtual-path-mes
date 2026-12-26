package com.mes.dashboard.dispatch;

import com.mes.dashboard.entity.DispatchWhitelist;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure whitelist matching rules for writable dispatch points.
 *
 * <ul>
 *   <li>Device id is compared case-insensitively.</li>
 *   <li>Address pattern is matched case-insensitively: an exact address
 *       ({@code holding:40001}) must be equal, a trailing {@code *} turns the pattern into a
 *       prefix match ({@code holding:400*}, {@code holding:*}), and {@code *} alone matches all.</li>
 *   <li>Data type {@code *}, {@code ANY} or blank on the whitelist entry matches any command type;
 *       otherwise the types must be equal ignoring case.</li>
 *   <li>Only enabled entries ({@code enabled == 1}) participate.</li>
 * </ul>
 */
public final class DispatchWhitelistMatcher {

    private DispatchWhitelistMatcher() {
    }

    public static boolean isEnabled(DispatchWhitelist entry) {
        return entry != null && Integer.valueOf(1).equals(entry.getEnabled());
    }

    public static boolean matches(String deviceId, String address, String dataType, DispatchWhitelist entry) {
        if (entry == null || !isEnabled(entry)) {
            return false;
        }
        if (deviceId == null || entry.getDeviceId() == null
                || !deviceId.trim().equalsIgnoreCase(entry.getDeviceId().trim())) {
            return false;
        }
        if (!patternMatches(address, entry.getAddressPattern())) {
            return false;
        }
        return dataTypeMatches(dataType, entry.getDataType());
    }

    public static boolean patternMatches(String address, String pattern) {
        if (address == null || pattern == null) {
            return false;
        }
        String normalizedAddress = address.trim().toLowerCase(Locale.ROOT);
        String normalizedPattern = pattern.trim().toLowerCase(Locale.ROOT);
        if (normalizedPattern.isEmpty() || normalizedAddress.isEmpty()) {
            return false;
        }
        if ("*".equals(normalizedPattern)) {
            return true;
        }
        int star = normalizedPattern.indexOf('*');
        if (star < 0) {
            return normalizedAddress.equals(normalizedPattern);
        }
        // Only a trailing wildcard is supported; a '*' in the middle is treated as an error -> no match.
        if (star != normalizedPattern.length() - 1) {
            return false;
        }
        String prefix = normalizedPattern.substring(0, star);
        return normalizedAddress.startsWith(prefix);
    }

    public static boolean dataTypeMatches(String commandDataType, String whitelistDataType) {
        if (whitelistDataType == null) {
            return true;
        }
        String normalized = whitelistDataType.trim();
        if (normalized.isEmpty() || "*".equals(normalized) || "ANY".equalsIgnoreCase(normalized)) {
            return true;
        }
        return commandDataType != null && commandDataType.trim().equalsIgnoreCase(normalized);
    }

    /** Returns human-readable descriptions of commands not covered by any enabled whitelist entry. */
    public static List<String> findViolations(List<DispatchCommandPlan> commands, List<DispatchWhitelist> whitelist) {
        List<String> violations = new ArrayList<>();
        if (commands == null) {
            return violations;
        }
        List<DispatchWhitelist> entries = whitelist == null ? List.of() : whitelist;
        for (DispatchCommandPlan command : commands) {
            boolean allowed = entries.stream()
                    .anyMatch(entry -> matches(command.deviceId(), command.address(), command.dataType(), entry));
            if (!allowed) {
                violations.add(command.deviceId() + " " + command.address() + " (" + command.dataType() + ")");
            }
        }
        return violations;
    }

    /** Same as {@link #findViolations(List, List)} but for persisted commands. */
    public static List<String> findCommandViolations(List<com.mes.dashboard.entity.DispatchCommand> commands,
                                                     List<DispatchWhitelist> whitelist) {
        List<DispatchCommandPlan> plans = new ArrayList<>();
        if (commands != null) {
            for (com.mes.dashboard.entity.DispatchCommand command : commands) {
                plans.add(new DispatchCommandPlan(
                        command.getDeviceId(), command.getAddress(), command.getDataType(),
                        command.getValueText(), null, null));
            }
        }
        return findViolations(plans, whitelist);
    }
}
