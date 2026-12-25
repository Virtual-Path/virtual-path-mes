package com.mes.dashboard.exception;

import lombok.Data;

/**
 * Request body for creating / updating an exception grading rule.
 */
@Data
public class RuleRequest {

    private String name;

    /** Higher value = higher priority; defaults to 100. */
    private Integer priority;

    /** Defaults to enabled when omitted. */
    private Boolean enabled;

    /** Predicate DSL condition (JSON object text). */
    private String conditionJson;

    /** AUTO_RESOLVE | DEGRADE | MANUAL. */
    private String level;

    /** Action flags JSON (optional). */
    private String actionConfig;
}
