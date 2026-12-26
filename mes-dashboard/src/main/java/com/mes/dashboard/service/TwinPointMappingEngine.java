package com.mes.dashboard.service;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure mapping engine for point → model property conversion.
 *
 * <p>Mapping spec (all keys optional):</p>
 * <ul>
 *   <li>{@code bitIndex}: extract bit N from an integer raw value ({@code (raw >> bitIndex) & 1});</li>
 *   <li>{@code enumMap} / {@code enumDefault}: translate a scalar key (e.g. {@code {"0":"IDLE","1":"RUNNING"}});</li>
 *   <li>{@code scale} / {@code offset}: numeric conversion {@code raw * scale + offset};</li>
 *   <li>{@code min} / {@code max}: clamp the numeric result;</li>
 *   <li>{@code trueValue} / {@code falseValue}: raw scalar values treated as booleans;</li>
 *   <li>target type ({@code valueType}): {@code number} (default) / {@code boolean} / {@code string} / {@code enum}.</li>
 * </ul>
 *
 * <p>Pipeline order: raw → bitIndex → enumMap → numeric scale/offset/clamp (number only) → type coercion.
 * The class is stateless and thread-safe.</p>
 */
@Component
public class TwinPointMappingEngine {

    public static final Set<String> VALUE_TYPES = Set.of("number", "boolean", "string", "enum");
    public static final Set<String> MAPPING_KEYS = Set.of(
            "scale", "offset", "enumMap", "enumDefault", "bitIndex", "min", "max", "trueValue", "falseValue");

    /** Normalise and validate a value type; blank defaults to {@code number}. */
    public String normalizeValueType(String valueType) {
        if (valueType == null || valueType.isBlank()) {
            return "number";
        }
        String type = valueType.trim().toLowerCase(Locale.ROOT);
        if (!VALUE_TYPES.contains(type)) {
            throw new IllegalArgumentException("valueType 仅支持 number / boolean / string / enum");
        }
        return type;
    }

    /**
     * Validate value type + mapping spec.
     *
     * @throws IllegalArgumentException with a user-facing (Chinese) message when invalid
     */
    public void validate(String valueType, Map<String, Object> mapping) {
        normalizeValueType(valueType);
        if (mapping == null) {
            return;
        }
        for (String key : mapping.keySet()) {
            if (!MAPPING_KEYS.contains(key)) {
                throw new IllegalArgumentException("mapping 含不支持的字段: " + key
                        + "（支持: scale, offset, enumMap, enumDefault, bitIndex, min, max, trueValue, falseValue）");
            }
        }
        if (mapping.containsKey("scale")) {
            requireFinite(mapping.get("scale"), "scale");
        }
        if (mapping.containsKey("offset")) {
            requireFinite(mapping.get("offset"), "offset");
        }
        Double min = optionalDouble(mapping.get("min"), "min");
        Double max = optionalDouble(mapping.get("max"), "max");
        if (min != null && max != null && min > max) {
            throw new IllegalArgumentException("mapping.min 不能大于 mapping.max");
        }
        if (mapping.containsKey("bitIndex")) {
            int bit = requireInt(mapping.get("bitIndex"), "bitIndex");
            if (bit < 0 || bit > 63) {
                throw new IllegalArgumentException("mapping.bitIndex 取值范围为 0~63");
            }
        }
        if (mapping.containsKey("enumMap")) {
            Object enumRaw = mapping.get("enumMap");
            if (!(enumRaw instanceof Map<?, ?> enumMap)) {
                throw new IllegalArgumentException("mapping.enumMap 必须是对象，例如 {\"0\":\"IDLE\",\"1\":\"RUNNING\"}");
            }
            if (enumMap.isEmpty()) {
                throw new IllegalArgumentException("mapping.enumMap 不能为空对象");
            }
            for (Map.Entry<?, ?> entry : enumMap.entrySet()) {
                if (entry.getKey() == null || String.valueOf(entry.getKey()).isBlank()) {
                    throw new IllegalArgumentException("mapping.enumMap 的键不能为空");
                }
                requireScalar(entry.getValue(), "enumMap[" + entry.getKey() + "]");
            }
        }
        if (mapping.containsKey("enumDefault")) {
            requireScalar(mapping.get("enumDefault"), "enumDefault");
        }
        if (mapping.containsKey("trueValue")) {
            requireScalar(mapping.get("trueValue"), "trueValue");
        }
        if (mapping.containsKey("falseValue")) {
            requireScalar(mapping.get("falseValue"), "falseValue");
        }
    }

    /**
     * Apply the mapping spec to a raw value.
     *
     * @throws IllegalArgumentException when the raw value cannot be converted
     */
    public Object mapValue(Object rawValue, String valueType, Map<String, Object> mapping) {
        if (rawValue == null) {
            throw new IllegalArgumentException("原始值为空，无法映射");
        }
        if (rawValue instanceof Map || rawValue instanceof Iterable || rawValue.getClass().isArray()) {
            throw new IllegalArgumentException("原始值必须是标量（数字/字符串/布尔）");
        }
        String type = normalizeValueType(valueType);
        Map<String, Object> spec = mapping == null ? Map.of() : mapping;
        Object current = rawValue;

        // 1. bit extraction
        if (spec.get("bitIndex") != null) {
            int bit = requireInt(spec.get("bitIndex"), "bitIndex");
            if (bit < 0 || bit > 63) {
                throw new IllegalArgumentException("mapping.bitIndex 取值范围为 0~63");
            }
            long integer = requireIntegralLong(rawValue);
            current = (integer >> bit) & 1L;
        }

        // 2. enum translation (with optional fallback)
        if (spec.get("enumMap") instanceof Map<?, ?> enumMap && !enumMap.isEmpty()) {
            String key = scalarKey(current);
            Map<String, Object> keyed = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : enumMap.entrySet()) {
                keyed.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            if (keyed.containsKey(key)) {
                current = keyed.get(key);
            } else if (spec.containsKey("enumDefault")) {
                current = spec.get("enumDefault");
            } else {
                throw new IllegalArgumentException("枚举映射未命中: " + key + "（已配置键: " + keyed.keySet() + "）");
            }
        }

        // 3. numeric transform + clamp, 4. type coercion
        return switch (type) {
            case "number" -> {
                double numeric = requireDouble(current);
                double scale = spec.containsKey("scale") ? requireFinite(spec.get("scale"), "scale") : 1.0;
                double offset = spec.containsKey("offset") ? requireFinite(spec.get("offset"), "offset") : 0.0;
                numeric = numeric * scale + offset;
                Double min = optionalDouble(spec.get("min"), "min");
                Double max = optionalDouble(spec.get("max"), "max");
                if (min != null && numeric < min) {
                    numeric = min;
                }
                if (max != null && numeric > max) {
                    numeric = max;
                }
                if (!Double.isFinite(numeric)) {
                    throw new IllegalArgumentException("映射结果不是有限数值");
                }
                yield numeric;
            }
            case "boolean" -> coerceBoolean(current, spec);
            case "string", "enum" -> scalarText(current);
            default -> throw new IllegalArgumentException("不支持的 valueType: " + type);
        };
    }

    private boolean coerceBoolean(Object value, Map<String, Object> spec) {
        if (value instanceof Boolean b) {
            return b;
        }
        if (spec.containsKey("trueValue") && scalarEquals(value, spec.get("trueValue"))) {
            return true;
        }
        if (spec.containsKey("falseValue") && scalarEquals(value, spec.get("falseValue"))) {
            return false;
        }
        if (value instanceof Number n) {
            double d = n.doubleValue();
            if (d == 1d) {
                return true;
            }
            if (d == 0d) {
                return false;
            }
            throw new IllegalArgumentException("无法将数值 " + scalarKey(value) + " 转换为 boolean（仅支持 0/1，或配置 trueValue/falseValue）");
        }
        String text = String.valueOf(value).trim().toLowerCase(Locale.ROOT);
        switch (text) {
            case "true", "1", "on", "yes" -> {
                return true;
            }
            case "false", "0", "off", "no" -> {
                return false;
            }
            default -> throw new IllegalArgumentException("无法将原始值 \"" + value + "\" 转换为 boolean");
        }
    }

    /** Canonical scalar key used for enum lookups (integers drop the trailing .0). */
    public static String scalarKey(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof String s) {
            return s.trim();
        }
        if (value instanceof Boolean b) {
            return b ? "true" : "false";
        }
        if (value instanceof Number n) {
            double d = n.doubleValue();
            if (Double.isFinite(d) && d == Math.rint(d) && Math.abs(d) < 9.0e15) {
                return Long.toString((long) d);
            }
            try {
                return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
            } catch (NumberFormatException e) {
                return String.valueOf(d);
            }
        }
        return String.valueOf(value);
    }

    private String scalarText(Object value) {
        if (value instanceof String s) {
            return s;
        }
        if (value instanceof Boolean b) {
            return b.toString();
        }
        if (value instanceof Number) {
            return scalarKey(value);
        }
        return String.valueOf(value);
    }

    private boolean scalarEquals(Object a, Object b) {
        Double na = tryDouble(a);
        Double nb = tryDouble(b);
        if (na != null && nb != null) {
            return Double.compare(na, nb) == 0;
        }
        return scalarKey(a).equalsIgnoreCase(scalarKey(b));
    }

    /** Parse a value as double; returns null when it is not numeric. */
    public static Double tryDouble(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Double.parseDouble(s.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private double requireDouble(Object value) {
        Double parsed = tryDouble(value);
        if (parsed == null || !Double.isFinite(parsed)) {
            throw new IllegalArgumentException("无法将原始值 \"" + value + "\" 转换为数值");
        }
        return parsed;
    }

    private long requireIntegralLong(Object value) {
        Double parsed = tryDouble(value);
        if (parsed == null || !Double.isFinite(parsed) || parsed != Math.rint(parsed)) {
            throw new IllegalArgumentException("按位提取 (bitIndex) 需要整数原始值，实际为: " + value);
        }
        return (long) (double) parsed;
    }

    private double requireFinite(Object value, String field) {
        Double parsed = tryDouble(value);
        if (parsed == null || !Double.isFinite(parsed)) {
            throw new IllegalArgumentException("mapping." + field + " 必须是有限数值");
        }
        return parsed;
    }

    private Double optionalDouble(Object value, String field) {
        if (value == null) {
            return null;
        }
        return requireFinite(value, field);
    }

    private int requireInt(Object value, String field) {
        Double parsed = tryDouble(value);
        if (parsed == null || !Double.isFinite(parsed) || parsed != Math.rint(parsed)
                || parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("mapping." + field + " 必须是整数");
        }
        return (int) (double) parsed;
    }

    private void requireScalar(Object value, String field) {
        if (value == null || value instanceof Map || value instanceof Iterable || value.getClass().isArray()) {
            throw new IllegalArgumentException("mapping." + field + " 必须是标量（字符串/数字/布尔）");
        }
    }
}
