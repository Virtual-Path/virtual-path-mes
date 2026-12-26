package com.mes.dashboard.websocket;

import java.util.Map;

/**
 * Real-time publisher abstraction for twin point updates.
 *
 * <p>Implemented by {@link DashboardWebSocketHandler} (broadcasts to every open
 * {@code /ws/dashboard} session); mocked in dispatcher unit tests.</p>
 */
public interface TwinRealtimePublisher {

    /**
     * Broadcast one {@code twin.point.update} message:
     * {@code { type: "twin.point.update", deviceId, ts, updates: [{modelInstanceId, property, value, deviceId, rawValue, ts}] }}.
     */
    void publishTwinPointUpdates(Map<String, Object> message);
}
