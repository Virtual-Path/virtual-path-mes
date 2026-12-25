package com.mes.dashboard.exception;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mes.common.exception.BizException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Iterator;
import java.util.Map;

/**
 * Validates and normalises rule conditions, action configs and levels before persistence.
 */
@Component
@RequiredArgsConstructor
public class ExceptionRuleValidator {

    private static final String[] NUMERIC_OPERATORS = {"Gte", "Gt", "Lte", "Lt"};
    private static final String[] OPERATORS = {"Contains", "Gte", "Gt", "Lte", "Lt", "Ne", "In", "Eq"};

    private final ObjectMapper objectMapper;

    /** Parses, validates and returns the compact condition JSON. */
    public String validateCondition(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new BizException(400, "conditionJson is required");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (Exception e) {
            throw new BizException(400, "conditionJson is not valid JSON");
        }
        if (root == null || !root.isObject() || root.isEmpty()) {
            throw new BizException(400, "conditionJson must be a non-empty JSON object");
        }
        validateConditionObject(root, "conditionJson");
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new BizException(400, "conditionJson cannot be normalised");
        }
    }

    /** Parses and validates action flags; blank input becomes {@code {}}. */
    public String validateActionConfig(String raw) {
        if (!StringUtils.hasText(raw)) {
            return "{}";
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(raw);
        } catch (Exception e) {
            throw new BizException(400, "actionConfig is not valid JSON");
        }
        if (root == null || !root.isObject()) {
            throw new BizException(400, "actionConfig must be a JSON object");
        }
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception e) {
            throw new BizException(400, "actionConfig cannot be normalised");
        }
    }

    public String validateLevel(String raw) {
        ExceptionLevel level = ExceptionLevel.parse(raw);
        if (level == null) {
            throw new BizException(400, "level must be one of AUTO_RESOLVE, DEGRADE, MANUAL");
        }
        return level.name();
    }

    private void validateConditionObject(JsonNode node, String path) {
        if (!node.isObject() || node.isEmpty()) {
            throw new BizException(400, path + " must be a non-empty JSON object");
        }
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            String key = field.getKey();
            JsonNode value = field.getValue();
            if ("all".equals(key) || "any".equals(key)) {
                if (!value.isArray() || value.isEmpty()) {
                    throw new BizException(400, path + "." + key + " must be a non-empty array of conditions");
                }
                for (JsonNode child : value) {
                    validateConditionObject(child, path + "." + key);
                }
                continue;
            }
            if ("not".equals(key)) {
                validateConditionObject(value, path + ".not");
                continue;
            }
            validateLeaf(key, value, path);
        }
    }

    private void validateLeaf(String key, JsonNode value, String path) {
        String operator = null;
        String factName = key;
        for (String suffix : OPERATORS) {
            if (key.length() > suffix.length() && key.endsWith(suffix)) {
                operator = suffix;
                factName = key.substring(0, key.length() - suffix.length());
                break;
            }
        }
        if (!StringUtils.hasText(factName)) {
            throw new BizException(400, path + ": predicate '" + key + "' has an empty fact name");
        }
        String fieldPath = path + "." + key;
        if (operator != null) {
            switch (operator) {
                case "In" -> {
                    if (!value.isArray() || value.isEmpty()) {
                        throw new BizException(400, fieldPath + " must be a non-empty array");
                    }
                    for (JsonNode element : value) {
                        if (!element.isValueNode()) {
                            throw new BizException(400, fieldPath + " elements must be scalar values");
                        }
                    }
                    return;
                }
                case "Contains" -> {
                    if (!value.isTextual()) {
                        throw new BizException(400, fieldPath + " must be a string");
                    }
                    return;
                }
                default -> {
                    if (isNumericOperator(operator)) {
                        if (!(value.isNumber() || (value.isTextual() && isNumericText(value.asText())))) {
                            throw new BizException(400, fieldPath + " must be a number");
                        }
                        return;
                    }
                    // Ne / Eq fall through to scalar validation
                }
            }
        }
        if (value.isArray()) {
            if (value.isEmpty()) {
                throw new BizException(400, fieldPath + " array must not be empty");
            }
            for (JsonNode element : value) {
                if (!element.isValueNode()) {
                    throw new BizException(400, fieldPath + " elements must be scalar values");
                }
            }
            return;
        }
        if (!value.isValueNode()) {
            throw new BizException(400, fieldPath + " must be a scalar value");
        }
    }

    private boolean isNumericOperator(String operator) {
        for (String numeric : NUMERIC_OPERATORS) {
            if (numeric.equals(operator)) {
                return true;
            }
        }
        return false;
    }

    private boolean isNumericText(String text) {
        try {
            Double.parseDouble(text.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** Best-effort parse of a stored condition into a JSON object node (used by the clone helper). */
    public ObjectNode parseObject(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            return node instanceof ObjectNode objectNode ? objectNode : null;
        } catch (Exception e) {
            return null;
        }
    }
}
