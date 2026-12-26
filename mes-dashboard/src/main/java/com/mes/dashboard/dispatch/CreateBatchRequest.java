package com.mes.dashboard.dispatch;

import lombok.Data;

import java.util.Map;

/**
 * Request body for {@code POST /dashboard/dispatch/batches}.
 */
@Data
public class CreateBatchRequest {

    /** Optional scenario id; falls back to {@code scenario.scenarioId}. */
    private String scenarioId;

    /** Scenario v1 JSON document used to derive device commands. */
    private Map<String, Object> scenario;

    /** Optional simulation snapshot id the scenario was taken from. */
    private String snapshotId;

    private String note;
}
