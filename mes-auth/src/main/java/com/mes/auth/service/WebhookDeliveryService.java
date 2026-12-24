package com.mes.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mes.common.entity.SysOutboxEvent;
import com.mes.common.entity.SysWebhookDelivery;
import com.mes.common.entity.SysWebhookSubscription;
import com.mes.common.mapper.SysOutboxEventMapper;
import com.mes.common.mapper.SysWebhookDeliveryMapper;
import com.mes.common.mapper.SysWebhookSubscriptionMapper;
import com.mes.common.result.PageResult;
import com.mes.common.service.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Outbox fan-out and signed webhook delivery worker.
 *
 * <p>Delivery flow: PENDING outbox event -> one delivery row per matching active
 * subscription -> HTTP POST with HMAC signature -> bounded retries with exponential
 * backoff -> DEAD after max attempts. Replay resets a delivery to PENDING.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookDeliveryService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int DISPATCH_BATCH = 50;
    private static final int DELIVERY_BATCH = 30;
    private static final int MAX_ATTEMPTS = 5;
    private static final long MAX_BACKOFF_SECONDS = 300L;

    private final SysOutboxEventMapper outboxEventMapper;
    private final SysWebhookSubscriptionMapper subscriptionMapper;
    private final SysWebhookDeliveryMapper deliveryMapper;
    private final WebhookSubscriptionService subscriptionService;
    private final WebhookTransport transport;
    private final AuditService auditService;

    @Scheduled(fixedDelayString = "${mes.webhook.dispatch-delay-ms:2000}")
    public void dispatchOutbox() {
        LocalDateTime now = LocalDateTime.now();
        List<SysOutboxEvent> events = outboxEventMapper.selectList(
                new LambdaQueryWrapper<SysOutboxEvent>()
                        .eq(SysOutboxEvent::getStatus, "PENDING")
                        .and(w -> w.isNull(SysOutboxEvent::getNextRetryAt)
                                .or().le(SysOutboxEvent::getNextRetryAt, now))
                        .orderByAsc(SysOutboxEvent::getCreateTime)
                        .last("LIMIT " + DISPATCH_BATCH));
        if (events.isEmpty()) {
            return;
        }
        List<SysWebhookSubscription> subscriptions = subscriptionMapper.selectList(
                new LambdaQueryWrapper<SysWebhookSubscription>()
                        .eq(SysWebhookSubscription::getActive, 1)
                        .eq(SysWebhookSubscription::getDeleted, 0));
        for (SysOutboxEvent event : events) {
            try {
                int created = 0;
                for (SysWebhookSubscription subscription : subscriptions) {
                    if (!matches(subscription.getEventTypes(), event.getEventType())) {
                        continue;
                    }
                    SysWebhookDelivery delivery = new SysWebhookDelivery();
                    delivery.setSubscriptionId(subscription.getId());
                    delivery.setOutboxEventId(event.getId());
                    delivery.setEventId(event.getEventId());
                    delivery.setEventType(event.getEventType());
                    delivery.setUrl(subscription.getUrl());
                    delivery.setRequestBody(event.getEnvelope());
                    delivery.setStatus("PENDING");
                    delivery.setAttempt(0);
                    delivery.setMaxAttempts(MAX_ATTEMPTS);
                    delivery.setNextRetryAt(now);
                    delivery.setCreateTime(now);
                    delivery.setUpdateTime(now);
                    deliveryMapper.insert(delivery);
                    created++;
                }
                event.setStatus("PUBLISHED");
                event.setPublishedAt(now);
                event.setLastError(null);
                event.setUpdateTime(now);
                outboxEventMapper.updateById(event);
                if (created > 0) {
                    log.info("Outbox event {} ({}) fanned out to {} webhook subscription(s)",
                            event.getEventId(), event.getEventType(), created);
                }
            } catch (Exception e) {
                int retries = (event.getRetryCount() == null ? 0 : event.getRetryCount()) + 1;
                event.setRetryCount(retries);
                event.setLastError(truncate("Fan-out failed: " + e.getMessage(), 500));
                event.setUpdateTime(now);
                if (retries >= MAX_ATTEMPTS) {
                    event.setStatus("FAILED");
                    event.setNextRetryAt(null);
                } else {
                    event.setNextRetryAt(now.plusSeconds(30));
                }
                outboxEventMapper.updateById(event);
                log.warn("Outbox fan-out failed for event {}: {}", event.getEventId(), e.getMessage());
            }
        }
    }

    @Scheduled(fixedDelayString = "${mes.webhook.delivery-delay-ms:3000}")
    public void deliverDue() {
        LocalDateTime now = LocalDateTime.now();
        List<SysWebhookDelivery> due = deliveryMapper.selectList(
                new LambdaQueryWrapper<SysWebhookDelivery>()
                        .in(SysWebhookDelivery::getStatus, "PENDING", "FAILED")
                        .and(w -> w.isNull(SysWebhookDelivery::getNextRetryAt)
                                .or().le(SysWebhookDelivery::getNextRetryAt, now))
                        .orderByAsc(SysWebhookDelivery::getCreateTime)
                        .last("LIMIT " + DELIVERY_BATCH));
        for (SysWebhookDelivery delivery : due) {
            deliverOne(delivery);
        }
    }

    public void deliverOne(SysWebhookDelivery delivery) {
        LocalDateTime now = LocalDateTime.now();
        SysWebhookSubscription subscription = delivery.getSubscriptionId() == null
                ? null : subscriptionMapper.selectById(delivery.getSubscriptionId());
        if (subscription == null || !StringUtils.hasText(subscription.getSecret())) {
            markDead(delivery, "Subscription missing or secret unavailable");
            return;
        }
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String body = delivery.getRequestBody() == null ? "{}" : delivery.getRequestBody();
        String signature = WebhookSigner.sign(subscription.getSecret(), timestamp, body);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("User-Agent", "VirtualPathMES-Webhook/1.0");
        headers.put("X-MES-Event-Id", delivery.getEventId());
        headers.put("X-MES-Event-Type", delivery.getEventType());
        headers.put("X-MES-Delivery-Id", String.valueOf(delivery.getId()));
        headers.put("X-MES-Timestamp", timestamp);
        headers.put("X-MES-Signature", signature);

        int attempt = (delivery.getAttempt() == null ? 0 : delivery.getAttempt()) + 1;
        delivery.setAttempt(attempt);
        delivery.setLastAttemptAt(now);
        try {
            WebhookTransport.WebhookResponse response = transport.send(delivery.getUrl(), headers, body);
            delivery.setHttpStatus(response.status());
            if (response.status() >= 200 && response.status() < 300) {
                delivery.setStatus("SUCCESS");
                delivery.setDeliveredAt(LocalDateTime.now());
                delivery.setNextRetryAt(null);
                delivery.setErrorMessage(null);
                delivery.setUpdateTime(LocalDateTime.now());
                deliveryMapper.updateById(delivery);
                return;
            }
            recordFailure(delivery, "HTTP " + response.status());
        } catch (Exception e) {
            recordFailure(delivery, e.getMessage() == null ? "request failed" : e.getMessage());
        }
    }

    public PageResult<SysWebhookDelivery> pageDeliveries(Long subscriptionId, String status, String eventType,
                                                         long current, long size) {
        LambdaQueryWrapper<SysWebhookDelivery> wrapper = new LambdaQueryWrapper<>();
        if (subscriptionId != null) {
            wrapper.eq(SysWebhookDelivery::getSubscriptionId, subscriptionId);
        }
        if (StringUtils.hasText(status)) {
            wrapper.eq(SysWebhookDelivery::getStatus, status.trim());
        }
        if (StringUtils.hasText(eventType)) {
            wrapper.like(SysWebhookDelivery::getEventType, eventType.trim());
        }
        wrapper.orderByDesc(SysWebhookDelivery::getCreateTime).orderByDesc(SysWebhookDelivery::getId);
        long safeCurrent = Math.max(1L, current);
        long safeSize = Math.min(100L, Math.max(1L, size));
        Page<SysWebhookDelivery> page = deliveryMapper.selectPage(new Page<>(safeCurrent, safeSize), wrapper);
        return PageResult.of(page);
    }

    public void replay(Long deliveryId) {
        SysWebhookDelivery delivery = deliveryId == null ? null : deliveryMapper.selectById(deliveryId);
        if (delivery == null) {
            throw new com.mes.common.exception.BizException(404, "Webhook 投递记录不存在");
        }
        LocalDateTime now = LocalDateTime.now();
        delivery.setStatus("PENDING");
        delivery.setAttempt(0);
        delivery.setNextRetryAt(now);
        delivery.setLastAttemptAt(null);
        delivery.setDeliveredAt(null);
        delivery.setHttpStatus(null);
        delivery.setErrorMessage(null);
        delivery.setUpdateTime(now);
        deliveryMapper.updateById(delivery);
        auditService.record("webhook.delivery.replay", "webhook_delivery", String.valueOf(deliveryId),
                "SUCCESS", Map.of("eventId", delivery.getEventId() == null ? "" : delivery.getEventId()));
    }

    /**
     * Queue an immediate test event targeted at a single subscription.
     */
    public SysWebhookDelivery enqueueTest(Long subscriptionId) {
        SysWebhookSubscription subscription = subscriptionService.requireSubscription(subscriptionId);
        LocalDateTime now = LocalDateTime.now();
        String eventId = UUID.randomUUID().toString();
        String envelope;
        try {
            ObjectNode root = MAPPER.createObjectNode();
            root.put("eventId", eventId);
            root.put("eventType", "webhook.test");
            root.put("schemaVersion", 1);
            root.put("occurredAt", Instant.now().toString());
            root.putObject("source").put("system", "mes-auth");
            root.put("idempotencyKey", eventId);
            ObjectNode payload = root.putObject("payload");
            payload.put("message", "Virtual Path MES webhook test event");
            payload.put("subscriptionId", String.valueOf(subscription.getId()));
            envelope = MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to build test webhook envelope", e);
        }
        SysWebhookDelivery delivery = new SysWebhookDelivery();
        delivery.setSubscriptionId(subscription.getId());
        delivery.setEventId(eventId);
        delivery.setEventType("webhook.test");
        delivery.setUrl(subscription.getUrl());
        delivery.setRequestBody(envelope);
        delivery.setStatus("PENDING");
        delivery.setAttempt(0);
        delivery.setMaxAttempts(MAX_ATTEMPTS);
        delivery.setNextRetryAt(now);
        delivery.setCreateTime(now);
        delivery.setUpdateTime(now);
        deliveryMapper.insert(delivery);
        auditService.record("webhook.test.enqueue", "webhook_subscription", String.valueOf(subscriptionId),
                "SUCCESS", Map.of("eventId", eventId));
        return delivery;
    }

    private void recordFailure(SysWebhookDelivery delivery, String error) {
        LocalDateTime now = LocalDateTime.now();
        int attempt = delivery.getAttempt() == null ? 1 : delivery.getAttempt();
        int maxAttempts = delivery.getMaxAttempts() == null ? MAX_ATTEMPTS : delivery.getMaxAttempts();
        delivery.setErrorMessage(truncate(error, 500));
        delivery.setUpdateTime(now);
        if (attempt >= maxAttempts) {
            delivery.setStatus("DEAD");
            delivery.setNextRetryAt(null);
        } else {
            delivery.setStatus("FAILED");
            long backoff = Math.min(MAX_BACKOFF_SECONDS, 10L * (1L << Math.min(attempt, 5)));
            delivery.setNextRetryAt(now.plusSeconds(backoff));
        }
        deliveryMapper.updateById(delivery);
    }

    private void markDead(SysWebhookDelivery delivery, String error) {
        delivery.setStatus("DEAD");
        delivery.setErrorMessage(truncate(error, 500));
        delivery.setNextRetryAt(null);
        delivery.setUpdateTime(LocalDateTime.now());
        deliveryMapper.updateById(delivery);
    }

    static boolean matches(String eventTypesCsv, String eventType) {
        if (!StringUtils.hasText(eventTypesCsv)) {
            return false;
        }
        for (String part : eventTypesCsv.split(",")) {
            String value = part.trim();
            if ("*".equals(value) || value.equalsIgnoreCase(eventType)) {
                return true;
            }
        }
        return false;
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
