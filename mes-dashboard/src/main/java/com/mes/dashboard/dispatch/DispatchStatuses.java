package com.mes.dashboard.dispatch;

import java.util.Map;
import java.util.Set;

/**
 * Batch / command lifecycle constants and allowed transitions for parameter dispatch.
 *
 * <pre>
 * DRAFT ──dry-run──▶ DRY_RUN ──approve──▶ APPROVED ──dispatch──▶ DISPATCHING ──▶ COMPLETED | FAILED
 *   │                   │                                            │                 │
 *   └─────approve───────┘                                            │                 │
 *                                                                    ▼                 ▼
 *                                                              COMPLETED/FAILED ──rollback──▶ ROLLED_BACK
 * </pre>
 *
 * <ul>
 *   <li>dry-run: DRAFT | DRY_RUN (re-validating is idempotent, no device contact)</li>
 *   <li>approve: DRAFT | DRY_RUN</li>
 *   <li>dispatch: APPROVED only</li>
 *   <li>rollback: COMPLETED | FAILED only (ROLLED_BACK is terminal)</li>
 * </ul>
 */
public final class DispatchStatuses {

    public static final String DRAFT = "DRAFT";
    public static final String DRY_RUN = "DRY_RUN";
    public static final String APPROVED = "APPROVED";
    public static final String DISPATCHING = "DISPATCHING";
    public static final String COMPLETED = "COMPLETED";
    public static final String FAILED = "FAILED";
    public static final String ROLLED_BACK = "ROLLED_BACK";

    public static final Set<String> ALL = Set.of(
            DRAFT, DRY_RUN, APPROVED, DISPATCHING, COMPLETED, FAILED, ROLLED_BACK);

    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            DRAFT, Set.of(DRY_RUN, APPROVED),
            DRY_RUN, Set.of(DRY_RUN, APPROVED),
            APPROVED, Set.of(DISPATCHING),
            DISPATCHING, Set.of(COMPLETED, FAILED),
            COMPLETED, Set.of(ROLLED_BACK),
            FAILED, Set.of(ROLLED_BACK),
            ROLLED_BACK, Set.of());

    private DispatchStatuses() {
    }

    public static boolean canTransition(String from, String to) {
        if (from == null) {
            return false;
        }
        return TRANSITIONS.getOrDefault(from, Set.of()).contains(to);
    }

    public static void requireTransition(String from, String to, String action) {
        if (!canTransition(from, to)) {
            throw new com.mes.common.exception.BizException(400,
                    "Invalid dispatch batch transition for " + action + ": " + from + " -> " + to);
        }
    }
}
