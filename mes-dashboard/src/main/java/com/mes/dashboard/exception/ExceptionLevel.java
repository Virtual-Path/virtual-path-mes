package com.mes.dashboard.exception;

import java.util.Locale;

/**
 * Exception grading tier / action enum: {@code AUTO_RESOLVE | DEGRADE | MANUAL}.
 */
public enum ExceptionLevel {
    AUTO_RESOLVE,
    DEGRADE,
    MANUAL;

    /** Case/whitespace tolerant parser returning {@code null} for unknown values. */
    public static ExceptionLevel parse(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (ExceptionLevel level : values()) {
            if (level.name().equals(normalized)) {
                return level;
            }
        }
        return null;
    }
}
