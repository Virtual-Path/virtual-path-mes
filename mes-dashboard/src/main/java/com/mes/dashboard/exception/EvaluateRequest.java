package com.mes.dashboard.exception;

import lombok.Data;

import java.util.Map;

/**
 * Request body for {@code POST /dashboard/exceptions/evaluate}.
 */
@Data
public class EvaluateRequest {

    /** ALARM | QUALITY | DEVICE | MANUAL (defaults to MANUAL when omitted). */
    private String sourceType;

    private String sourceId;

    private String deviceId;

    private String title;

    private String detail;

    /** Facts evaluated against enabled rule conditions. */
    private Map<String, Object> facts;
}
