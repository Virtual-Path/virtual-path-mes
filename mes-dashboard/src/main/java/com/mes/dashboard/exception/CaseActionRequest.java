package com.mes.dashboard.exception;

import lombok.Data;

/**
 * Optional body for resolving / escalating an exception case.
 */
@Data
public class CaseActionRequest {

    /** Handler name; falls back to the authenticated user, then {@code system}. */
    private String handledBy;

    private String remark;
}
