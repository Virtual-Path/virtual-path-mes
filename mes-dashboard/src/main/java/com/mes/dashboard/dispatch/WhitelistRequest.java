package com.mes.dashboard.dispatch;

import lombok.Data;

/**
 * Request body for creating / updating a dispatch whitelist entry.
 */
@Data
public class WhitelistRequest {

    private String deviceId;

    /** Exact address ({@code holding:40001}) or trailing wildcard prefix ({@code holding:400*}). */
    private String addressPattern;

    /** Allowed data type ({@code *} = any). Defaults to {@code *}. */
    private String dataType;

    /** Defaults to enabled when omitted. */
    private Boolean enabled;

    private String remark;
}
