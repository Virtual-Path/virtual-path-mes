package com.mes.dashboard.service;

import com.mes.dashboard.service.TwinPointBindingService.CompiledBinding;
import com.mes.dashboard.websocket.TwinRealtimePublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Runtime mapping dispatcher: incoming telemetry record → matching enabled bindings →
 * mapped values → one batched {@code twin.point.update} message over WebSocket.
 *
 * <p>Message shape (broadcast to every {@code /ws/dashboard} session):</p>
 * <pre>{@code
 * {
 *   "type": "twin.point.update",
 *   "deviceId": "DEV-001",
 *   "ts": 1767225600000,
 *   "updates": [
 *     { "modelInstanceId": "st_20", "property": "state", "value": "RUNNING",
 *       "deviceId": "DEV-001", "rawValue": 1, "ts": 1767225600000 }
 *   ]
 * }
 * }</pre>
 *
 * <p>Failures are isolated per binding and never propagate to the Kafka consumer: telemetry
 * ingestion and alarm handling stay intact when a binding or the WebSocket broadcast fails.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TwinPointDispatcher {

    public static final String MESSAGE_TYPE = "twin.point.update";

    private final TwinPointBindingService bindingService;
    private final TwinPointMappingEngine mappingEngine;
    private final TwinRealtimePublisher realtimePublisher;

    /**
     * Map one telemetry record and publish the resulting updates.
     *
     * @return number of point updates published (0 when no binding matches)
     */
    public int dispatch(String deviceId, Map<String, Object> record, long ts) {
        if (deviceId == null || deviceId.isBlank() || record == null) {
            return 0;
        }
        List<CompiledBinding> bindings;
        try {
            bindings = bindingService.getBindingsForDevice(deviceId.trim());
        } catch (Exception e) {
            log.warn("Loading twin bindings for device {} failed: {}", deviceId, e.getMessage());
            return 0;
        }
        if (bindings == null || bindings.isEmpty()) {
            return 0;
        }

        List<Map<String, Object>> updates = new ArrayList<>();
        for (CompiledBinding binding : bindings) {
            try {
                Optional<Object> raw = TwinPointValueResolver.resolve(record, binding.pointKey());
                if (raw.isEmpty()) {
                    continue;
                }
                Object value = mappingEngine.mapValue(raw.get(), binding.valueType(), binding.mapping());
                if (value == null) {
                    continue;
                }
                Map<String, Object> update = new LinkedHashMap<>();
                update.put("modelInstanceId", binding.modelInstanceId());
                update.put("property", binding.property());
                update.put("value", value);
                update.put("deviceId", deviceId);
                update.put("rawValue", raw.get());
                update.put("ts", ts);
                updates.add(update);
            } catch (Exception e) {
                log.debug("Twin binding {} mapping failed for device {}: {}", binding.id(), deviceId, e.getMessage());
            }
        }
        if (updates.isEmpty()) {
            return 0;
        }

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", MESSAGE_TYPE);
        message.put("deviceId", deviceId);
        message.put("ts", ts);
        message.put("updates", updates);
        try {
            realtimePublisher.publishTwinPointUpdates(message);
        } catch (Exception e) {
            log.warn("Publishing twin point updates for device {} failed: {}", deviceId, e.getMessage());
        }
        return updates.size();
    }

    /** Dispatch with the current wall-clock timestamp. */
    public int dispatch(String deviceId, Map<String, Object> record) {
        return dispatch(deviceId, record, System.currentTimeMillis());
    }
}
