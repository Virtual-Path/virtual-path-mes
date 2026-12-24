package com.mes.auth.service;

import java.util.Map;

/**
 * Outbound HTTP transport abstraction so webhook delivery can be unit tested with fakes.
 */
public interface WebhookTransport {

    WebhookResponse send(String url, Map<String, String> headers, String body);

    record WebhookResponse(int status, String body) {
    }
}
