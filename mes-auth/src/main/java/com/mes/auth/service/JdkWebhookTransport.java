package com.mes.auth.service;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * JDK HttpClient implementation with explicit connect/request timeouts.
 */
@Component
public class JdkWebhookTransport implements WebhookTransport {

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Override
    public WebhookResponse send(String url, Map<String, String> headers, String body) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
            if (headers != null) {
                headers.forEach(builder::header);
            }
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new WebhookResponse(response.statusCode(), response.body());
        } catch (Exception e) {
            throw new IllegalStateException("Webhook request failed: " + e.getMessage(), e);
        }
    }
}
