package com.mes.dashboard.service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Resolve the raw point value for a {@code pointKey} from an incoming telemetry record.
 *
 * <p>Supported telemetry shapes:</p>
 * <ul>
 *   <li>{@code { deviceId, data: { temperature, speed } }} ({@code params} is treated the same way)</li>
 *   <li>{@code { deviceCode, temperature, speed }} (flat)</li>
 *   <li>namespace containers inside {@code data}/{@code params}/root: {@code holding: {"40001": 1}}, {@code db1: {"0": 7}}, ...</li>
 * </ul>
 *
 * <p>Supported point keys:</p>
 * <ul>
 *   <li>plain keys: {@code temperature}, {@code status}, {@code speed}; dotted paths: {@code data.temperature}, {@code holding.40001}</li>
 *   <li>{@code mqtt:<key>} / {@code telemetry:<key>} / {@code tag:<key>}: lookup {@code <key>} in data/params/root</li>
 *   <li>{@code holding:<addr>} (aliases register/reg/hr/coil/discrete/input): {@code holding[addr]} etc.</li>
 *   <li>{@code db:<dbNo>:<offset>}: {@code db<dbNo>[offset]} / {@code db[dbNo][offset]}</li>
 * </ul>
 */
public final class TwinPointValueResolver {

    private static final List<String> REGISTER_CONTAINERS = List.of(
            "holding", "holdingRegisters", "holding_registers", "registers", "hr", "coil", "discrete", "input");

    private TwinPointValueResolver() {
    }

    /**
     * @return the resolved non-null raw value, or {@link Optional#empty()} when the point is absent
     */
    public static Optional<Object> resolve(Map<String, Object> record, String pointKey) {
        if (record == null || pointKey == null) {
            return Optional.empty();
        }
        String key = pointKey.trim();
        if (key.isEmpty()) {
            return Optional.empty();
        }

        // 1) dotted path, e.g. data.temperature / holding.40001
        if (key.indexOf('.') > 0) {
            Object pathValue = resolvePath(record, key);
            if (pathValue != null) {
                return Optional.of(pathValue);
            }
        }

        // 2) exact key in data / params / root
        Optional<Object> direct = lookupInRoots(record, key);
        if (direct.isPresent()) {
            return direct;
        }

        // 3) namespaced key, e.g. holding:40001 / db:1:0 / mqtt:speed
        int idx = key.indexOf(':');
        if (idx > 0 && idx < key.length() - 1) {
            String namespace = key.substring(0, idx).toLowerCase(Locale.ROOT);
            String rest = key.substring(idx + 1);
            String[] parts = rest.split(":");
            switch (namespace) {
                case "mqtt", "telemetry", "tag", "field", "plc", "point" -> {
                    String name = String.join(":", parts);
                    Optional<Object> found = lookupInRoots(record, name);
                    if (found.isEmpty() && parts.length > 1) {
                        found = lookupInRoots(record, parts[parts.length - 1]);
                    }
                    return found;
                }
                case "holding", "register", "reg", "hr", "coil", "discrete", "input" -> {
                    Optional<Object> found = lookupInContainers(record, REGISTER_CONTAINERS, parts[0]);
                    return found.isPresent() ? found : lookupInRoots(record, rest);
                }
                case "db" -> {
                    Optional<Object> found = lookupDb(record, parts);
                    return found.isPresent() ? found : lookupInRoots(record, rest);
                }
                default -> {
                    return lookupInRoots(record, rest);
                }
            }
        }
        return Optional.empty();
    }

    private static List<Map<String, Object>> roots(Map<String, Object> record) {
        Set<Map<String, Object>> ordered = new LinkedHashSet<>();
        Map<String, Object> data = asMap(record.get("data"));
        if (data != null) {
            ordered.add(data);
        }
        Map<String, Object> params = asMap(record.get("params"));
        if (params != null) {
            ordered.add(params);
        }
        ordered.add(record);
        return List.copyOf(ordered);
    }

    private static Optional<Object> lookupInRoots(Map<String, Object> record, String key) {
        for (Map<String, Object> root : roots(record)) {
            Object value = root.get(key);
            if (value != null) {
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    private static Optional<Object> lookupInContainers(Map<String, Object> record, List<String> containers, String key) {
        for (Map<String, Object> root : roots(record)) {
            for (String container : containers) {
                Object value = readContainer(root.get(container), key);
                if (value != null) {
                    return Optional.of(value);
                }
            }
        }
        return Optional.empty();
    }

    private static Optional<Object> lookupDb(Map<String, Object> record, String[] parts) {
        if (parts.length < 2) {
            return Optional.empty();
        }
        String dbNo = parts[0];
        String offset = parts[1];
        for (Map<String, Object> root : roots(record)) {
            for (String dbKey : List.of("db" + dbNo, "DB" + dbNo, "dataBlock" + dbNo, "datablock" + dbNo, "db")) {
                Object container = root.get(dbKey);
                if ("db".equals(dbKey) && container instanceof Map<?, ?> dbMap) {
                    Object nested = readContainer(dbMap.get(dbNo), offset);
                    if (nested != null) {
                        return Optional.of(nested);
                    }
                    Object flat = dbMap.get(dbNo + ":" + offset);
                    if (flat != null) {
                        return Optional.of(flat);
                    }
                } else {
                    Object found = readContainer(container, offset);
                    if (found != null) {
                        return Optional.of(found);
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static Object readContainer(Object container, String key) {
        if (container instanceof Map<?, ?> map) {
            Object value = map.get(key);
            if (value != null) {
                return value;
            }
            // tolerate numeric keys without leading zeros
            try {
                int numeric = Integer.parseInt(key);
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    String entryKey = String.valueOf(entry.getKey());
                    try {
                        if (Integer.parseInt(entryKey) == numeric) {
                            return entry.getValue();
                        }
                    } catch (NumberFormatException ignored) {
                        // not numeric
                    }
                }
            } catch (NumberFormatException ignored) {
                // non-numeric key
            }
            return null;
        }
        if (container instanceof List<?> list) {
            try {
                int index = Integer.parseInt(key.trim());
                if (index >= 0 && index < list.size()) {
                    return list.get(index);
                }
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Object resolvePath(Map<String, Object> record, String path) {
        String[] segments = path.split("\\.");
        for (Map<String, Object> root : roots(record)) {
            Object current = root;
            boolean found = true;
            for (String segment : segments) {
                if (segment.isEmpty() || !(current instanceof Map<?, ?> map)) {
                    found = false;
                    break;
                }
                current = map.get(segment);
                if (current == null) {
                    found = false;
                    break;
                }
            }
            if (found) {
                return current;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }
}
