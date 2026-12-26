package com.mes.dashboard.dispatch;

/**
 * Pluggable client for the device gateway write-command API ({@code POST /api/commands}).
 */
public interface DeviceCommandClient {

    /**
     * Sends one write command to the device gateway. Implementations must not throw for
     * gateway/device failures; they return a failed {@link DeviceCommandResult} instead.
     */
    DeviceCommandResult send(DeviceCommandRequest request);
}
