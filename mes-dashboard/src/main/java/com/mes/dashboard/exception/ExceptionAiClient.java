package com.mes.dashboard.exception;

import com.mes.dashboard.entity.ExceptionCase;

import java.util.Map;

/**
 * Optional hook to an external AI diagnostic service. Implementations may return {@code null}
 * when the service is not configured or has no suggestion; exceptions are handled by
 * {@link AiSuggestionService} which always falls back to deterministic rule-based text.
 */
public interface ExceptionAiClient {

    String suggest(ExceptionCase exceptionCase, Map<String, Object> facts);
}
