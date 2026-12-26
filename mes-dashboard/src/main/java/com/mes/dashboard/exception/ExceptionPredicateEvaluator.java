package com.mes.dashboard.exception;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic predicate evaluator for exception rule conditions.
 *
 * <h3>DSL</h3>
 * A condition is a JSON object whose fields are ANDed together. Fields are either nested
 * combinators or fact predicates:
 * <ul>
 *   <li>{@code "alarmLevel":"CRITICAL"} — equality (case-insensitive strings, numeric-aware,
 *       booleans, or {@code null}); an array value means "fact is one of" ({@code In}).</li>
 *   <li>{@code "<fact>Gt" | "<fact>Gte" | "<fact>Lt" | "<fact>Lte": number} — numeric comparison
 *       ({@code qualityDefectRateGt: 0.05} reads fact {@code qualityDefectRate}).</li>
 *   <li>{@code "<fact>Ne": value} — not equal (the fact must exist).</li>
 *   <li>{@code "<fact>In": [v1, v2]} — membership.</li>
 *   <li>{@code "<fact>Contains": "text"} — case-insensitive substring on the fact's string form.</li>
 *   <li>{@code "all": [ {...}, ... ]} (every sub-condition), {@code "any": [ ... ]} (at least one),
 *       {@code "not": {...}} (negation).</li>
 * </ul>
 * A missing fact never matches any leaf predicate. Empty conditions ({@code {}}) and malformed
 * conditions never match (they are logged and treated as {@code false}), so a broken rule can
 * never auto-resolve an exception. All predicates are pure functions of the facts map.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExceptionPredicateEvaluator {

    private final ObjectMapper objectMapper;

    public boolean matches(String conditionJson, Map<String, Object> facts) {
        if (!StringUtils.hasText(conditionJson)) {
            return false;
        }
        try {
            JsonNode root = objectMapper.readTree(conditionJson);
            if (root == null || !root.isObject() || root.isEmpty()) {
                return false;
            }
            return evaluateObject(root, facts == null ? Map.of() : facts);
        } catch (Exception e) {
            log.warn("Invalid exception rule condition ignored: {}", e.getMessage());
            return false;
        }
    }

    private boolean evaluateObject(JsonNode node, Map<String, Object> facts) {
        if (node == null || !node.isObject() || node.isEmpty()) {
            return false;
        }
        int predicates = 0;
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            String key = field.getKey();
            JsonNode value = field.getValue();
            boolean ok;
            switch (key) {
                case "all" -> ok = evaluateAll(value, facts);
                case "any" -> ok = evaluateAny(value, facts);
                case "not" -> ok = value.isObject() && !evaluateObject(value, facts);
                default -> ok = evaluateLeaf(key, value, facts);
            }
            if (!ok) {
                return false;
            }
            predicates++;
        }
        return predicates > 0;
    }

    private boolean evaluateAll(JsonNode node, Map<String, Object> facts) {
        if (!node.isArray() || node.isEmpty()) {
            return false;
        }
        for (JsonNode child : node) {
            if (!child.isObject() || !evaluateObject(child, facts)) {
                return false;
            }
        }
        return true;
    }

    private boolean evaluateAny(JsonNode node, Map<String, Object> facts) {
        if (!node.isArray()) {
            return false;
        }
        for (JsonNode child : node) {
            if (child.isObject() && evaluateObject(child, facts)) {
                return true;
            }
        }
        return false;
    }

    private boolean evaluateLeaf(String key, JsonNode expected, Map<String, Object> facts) {
        if (!StringUtils.hasText(key) || expected == null) {
            return false;
        }
        String operator = null;
        String factName = key;
        for (String suffix : new String[]{"Contains", "Gte", "Gt", "Lte", "Lt", "Ne", "In", "Eq"}) {
            if (key.length() > suffix.length() && key.endsWith(suffix)) {
                operator = suffix;
                factName = key.substring(0, key.length() - suffix.length());
                break;
            }
        }
        if (!facts.containsKey(factName)) {
            return false;
        }
        Object fact = facts.get(factName);
        if (operator == null || "Eq".equals(operator)) {
            if (expected.isArray()) {
                return anyEquals(expected, fact);
            }
            return valueEquals(expected, fact);
        }
        return switch (operator) {
            case "Ne" -> expected.isArray() ? !anyEquals(expected, fact) : !valueEquals(expected, fact);
            case "In" -> expected.isArray() && anyEquals(expected, fact);
            case "Gt" -> compareNumeric(fact, expected, cmp -> cmp > 0);
            case "Gte" -> compareNumeric(fact, expected, cmp -> cmp >= 0);
            case "Lt" -> compareNumeric(fact, expected, cmp -> cmp < 0);
            case "Lte" -> compareNumeric(fact, expected, cmp -> cmp <= 0);
            case "Contains" -> {
                if (!expected.isTextual() || fact == null) {
                    yield false;
                }
                yield stringValue(fact).toLowerCase(Locale.ROOT)
                        .contains(expected.asText().toLowerCase(Locale.ROOT));
            }
            default -> false;
        };
    }

    private boolean anyEquals(JsonNode array, Object fact) {
        for (JsonNode element : array) {
            if (valueEquals(element, fact)) {
                return true;
            }
        }
        return false;
    }

    private boolean valueEquals(JsonNode expected, Object fact) {
        if (expected.isNull()) {
            return fact == null;
        }
        if (fact == null) {
            return false;
        }
        if (expected.isNumber()) {
            BigDecimal factNumber = toBigDecimal(fact);
            return factNumber != null && factNumber.compareTo(expected.decimalValue()) == 0;
        }
        if (expected.isBoolean()) {
            Boolean factBoolean = toBoolean(fact);
            return factBoolean != null && factBoolean == expected.asBoolean();
        }
        if (expected.isTextual()) {
            String expectedText = expected.asText();
            BigDecimal left = toBigDecimal(fact);
            BigDecimal right = toBigDecimal(expectedText);
            if (left != null && right != null) {
                return left.compareTo(right) == 0;
            }
            return stringValue(fact).trim().equalsIgnoreCase(expectedText.trim());
        }
        return false;
    }

    /** Numeric comparison that never matches when either side is missing or non-numeric. */
    private boolean compareNumeric(Object fact, JsonNode expected, java.util.function.IntPredicate test) {
        BigDecimal left = toBigDecimal(fact);
        BigDecimal right;
        if (expected.isNumber()) {
            right = expected.decimalValue();
        } else if (expected.isTextual()) {
            right = toBigDecimal(expected.asText());
        } else {
            right = null;
        }
        if (left == null || right == null) {
            return false;
        }
        return test.test(left.compareTo(right));
    }

    private static String stringValue(Object fact) {
        if (fact instanceof String str) {
            return str;
        }
        if (fact instanceof BigDecimal decimal) {
            return decimal.toPlainString();
        }
        return String.valueOf(fact);
    }

    private static BigDecimal toBigDecimal(Object raw) {
        if (raw == null || raw instanceof Boolean) {
            return null;
        }
        if (raw instanceof BigDecimal decimal) {
            return decimal;
        }
        if (raw instanceof Number number) {
            double d = number.doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                return null;
            }
            return new BigDecimal(number.toString());
        }
        if (raw instanceof String str && !str.isBlank()) {
            try {
                return new BigDecimal(str.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static Boolean toBoolean(Object raw) {
        if (raw instanceof Boolean bool) {
            return bool;
        }
        if (raw instanceof String str) {
            if ("true".equalsIgnoreCase(str.trim())) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(str.trim())) {
                return Boolean.FALSE;
            }
        }
        return null;
    }
}
