package com.mes.dashboard.exception;

import com.mes.dashboard.websocket.DashboardWebSocketHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Publishes exception notifications on the existing dashboard WebSocket ({@code /ws/dashboard}).
 * Delivery failures are logged and swallowed so they never break exception handling.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSocketExceptionNotifier implements ExceptionNotifier {

    private final DashboardWebSocketHandler webSocketHandler;

    @Override
    public void notify(String event, Map<String, Object> payload) {
        try {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("event", event);
            if (payload != null) {
                data.putAll(payload);
            }
            webSocketHandler.broadcastEvent("EXCEPTION", data);
        } catch (Exception e) {
            log.warn("Failed to push exception notification '{}': {}", event, e.getMessage());
        }
    }
}
