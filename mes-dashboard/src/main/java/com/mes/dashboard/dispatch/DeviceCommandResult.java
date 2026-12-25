package com.mes.dashboard.dispatch;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Acknowledgement returned by the device gateway for a write command.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DeviceCommandResult {

    private boolean accepted;

    private boolean acked;

    /** Echo of the value written, as reported by the gateway. */
    private String value;

    /** Value read back from the device after the write (when readBack was requested). */
    private String readbackValue;

    private String error;

    public static DeviceCommandResult failure(String error) {
        return DeviceCommandResult.builder()
                .accepted(false)
                .acked(false)
                .error(error == null || error.isBlank() ? "Device gateway error" : error)
                .build();
    }
}
