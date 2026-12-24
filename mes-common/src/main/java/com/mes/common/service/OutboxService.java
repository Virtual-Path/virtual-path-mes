package com.mes.common.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mes.common.entity.SysOutboxEvent;
import com.mes.common.mapper.SysOutboxEventMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

/**
 * Transactional outbox writer. Events are appended to {@code sys_outbox_event}
 * in the same business transaction and later fanned out to webhook subscriptions.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OutboxService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final SysOutboxEventMapper outboxEventMapper;

    @Transactional(rollbackFor = Exception.class)
    public String publish(String eventType, String aggregateType, String aggregateId, Map<String, ?> payload) {
        return publish("mes-core", eventType, aggregateType, aggregateId, payload, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public String publish(String sourceSystem, String eventType, String aggregateType, String aggregateId,
                          Map<String, ?> payload, String correlationId) {
        String eventId = UUID.randomUUID().toString();
        String envelope;
        try {
            ObjectNode root = MAPPER.createObjectNode();
            root.put("eventId", eventId);
            root.put("eventType", eventType);
            root.put("schemaVersion", 1);
            root.put("occurredAt", Instant.now().toString());
            ObjectNode source = root.putObject("source");
            source.put("system", sourceSystem == null || sourceSystem.isBlank() ? "mes-core" : sourceSystem);
            if (correlationId != null && !correlationId.isBlank()) {
                root.put("correlationId", correlationId);
            }
            root.put("idempotencyKey", eventId);
            JsonNode payloadNode = payload == null
                    ? MAPPER.createObjectNode()
                    : MAPPER.valueToTree(payload);
            root.set("payload", payloadNode);
            envelope = MAPPER.writeValueAsString(root);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize outbox event envelope", e);
        }

        SysOutboxEvent event = new SysOutboxEvent();
        event.setEventId(eventId);
        event.setEventType(eventType);
        event.setAggregateType(aggregateType);
        event.setAggregateId(aggregateId);
        event.setCorrelationId(correlationId);
        event.setEnvelope(envelope);
        event.setStatus("PENDING");
        event.setRetryCount(0);
        event.setNextRetryAt(LocalDateTime.now());
        LocalDateTime now = LocalDateTime.now();
        event.setCreateTime(now);
        event.setUpdateTime(now);
        outboxEventMapper.insert(event);
        log.debug("Outbox event queued: type={}, eventId={}, aggregate={}:{}",
                eventType, eventId, aggregateType, aggregateId);
        return eventId;
    }
}
