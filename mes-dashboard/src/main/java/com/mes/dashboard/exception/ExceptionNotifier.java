package com.mes.dashboard.exception;

import java.util.Map;

/**
 * Pushes exception notifications to connected dashboard clients (WebSocket in production).
 */
public interface ExceptionNotifier {

    /**
     * @param event   event name, e.g. {@code EXCEPTION_CREATED} / {@code EXCEPTION_ESCALATED}
     * @param payload notification body
     */
    void notify(String event, Map<String, Object> payload);
}
