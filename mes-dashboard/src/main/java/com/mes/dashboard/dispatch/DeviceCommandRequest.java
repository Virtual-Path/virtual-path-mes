package com.mes.dashboard.dispatch;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Write command sent to the device gateway {@code POST /api/commands}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeviceCommandRequest {

    private String idempotencyKey;

    private String deviceId;

    /** Point address, e.g. {@code holding:40001}. */
    private String address;

    /** Gateway data type, e.g. {@code UInt16}. */
    private String dataType;

    /** Target value formatted as text. */
    private String value;

    /** Ask the gateway to read the point back after writing. */
    private Boolean readBack;
}
