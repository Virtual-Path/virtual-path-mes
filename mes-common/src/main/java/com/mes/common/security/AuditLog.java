package com.mes.common.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Structured audit log writer for security-sensitive integration events.
 *
 * <p>Events are emitted through the dedicated {@code AUDIT} logger as single-line
 * {@code key=value} records. Secrets (passwords, raw tokens) must never be passed here.
 * Persistent audit storage, query APIs and the UI viewer are tracked separately (#102).</p>
 */
public final class AuditLog {

    private static final Logger AUDIT = LoggerFactory.getLogger("AUDIT");

    private AuditLog() {
    }

    public static void event(String action, String actor, String target, String result, String details) {
        AUDIT.info("action={} actor={} target={} result={} details={}",
                clean(action), clean(actor), clean(target), clean(result), clean(details));
    }

    private static String clean(String value) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        return value.replace('\r', '_').replace('\n', '_').replace('\t', '_');
    }
}
