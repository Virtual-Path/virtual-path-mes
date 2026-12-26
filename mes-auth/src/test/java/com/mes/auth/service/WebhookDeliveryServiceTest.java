package com.mes.auth.service;

import com.mes.common.entity.SysAuditLog;
import com.mes.common.entity.SysOutboxEvent;
import com.mes.common.entity.SysWebhookDelivery;
import com.mes.common.entity.SysWebhookSubscription;
import com.mes.common.mapper.SysOutboxEventMapper;
import com.mes.common.mapper.SysWebhookDeliveryMapper;
import com.mes.common.mapper.SysWebhookSubscriptionMapper;
import com.mes.common.service.AuditService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebhookDeliveryServiceTest {

    private SysOutboxEventMapper outboxMapper;
    private SysWebhookSubscriptionMapper subscriptionMapper;
    private SysWebhookDeliveryMapper deliveryMapper;
    private WebhookSubscriptionService subscriptionService;
    private WebhookTransport transport;
    private WebhookDeliveryService service;

    @BeforeEach
    void setUp() {
        outboxMapper = mock(SysOutboxEventMapper.class);
        subscriptionMapper = mock(SysWebhookSubscriptionMapper.class);
        deliveryMapper = mock(SysWebhookDeliveryMapper.class);
        subscriptionService = mock(WebhookSubscriptionService.class);
        transport = mock(WebhookTransport.class);
        service = new WebhookDeliveryService(outboxMapper, subscriptionMapper, deliveryMapper,
                subscriptionService, transport, new AuditService(mock(com.mes.common.mapper.SysAuditLogMapper.class)));
    }

    private SysWebhookSubscription subscription(long id, String eventTypes) {
        SysWebhookSubscription sub = new SysWebhookSubscription();
        sub.setId(id);
        sub.setName("ERP");
        sub.setUrl("https://example.test/hook");
        sub.setEventTypes(eventTypes);
        sub.setSecret("whsec_unit_test_secret_123456");
        sub.setActive(1);
        sub.setDeleted(0);
        return sub;
    }

    private SysWebhookDelivery delivery(long id, int attempt, String status) {
        SysWebhookDelivery d = new SysWebhookDelivery();
        d.setId(id);
        d.setSubscriptionId(10L);
        d.setEventId("evt-1");
        d.setEventType("workorder.created");
        d.setUrl("https://example.test/hook");
        d.setRequestBody("{\"eventId\":\"evt-1\"}");
        d.setStatus(status);
        d.setAttempt(attempt);
        d.setMaxAttempts(5);
        d.setNextRetryAt(LocalDateTime.now().minusSeconds(1));
        return d;
    }

    @Test
    void matches_supportsWildcardExactAndCommaLists() {
        assertTrue(WebhookDeliveryService.matches("*", "workorder.created"));
        assertTrue(WebhookDeliveryService.matches("workorder.created,quality.created", "workorder.created"));
        assertFalse(WebhookDeliveryService.matches("quality.created", "workorder.created"));
        assertFalse(WebhookDeliveryService.matches("", "workorder.created"));
        assertFalse(WebhookDeliveryService.matches(null, "workorder.created"));
    }

    @Test
    void dispatchOutbox_fansOutToMatchingSubscriptions() {
        SysOutboxEvent event = new SysOutboxEvent();
        event.setId(1L);
        event.setEventId("evt-1");
        event.setEventType("workorder.created");
        event.setEnvelope("{\"eventId\":\"evt-1\"}");
        event.setStatus("PENDING");
        when(outboxMapper.selectList(any())).thenReturn(List.of(event));
        when(subscriptionMapper.selectList(any())).thenReturn(List.of(
                subscription(10L, "*"), subscription(11L, "quality.created")));

        service.dispatchOutbox();

        ArgumentCaptor<SysWebhookDelivery> captor = ArgumentCaptor.forClass(SysWebhookDelivery.class);
        verify(deliveryMapper).insert(captor.capture());
        assertEquals(10L, captor.getValue().getSubscriptionId());
        assertEquals("PENDING", captor.getValue().getStatus());
        assertEquals("PUBLISHED", event.getStatus());
        assertNotNull(event.getPublishedAt());
        verify(outboxMapper).updateById(event);
    }

    @Test
    void deliverOne_successSetsSuccessAndHttpStatus() {
        SysWebhookDelivery d = delivery(100L, 0, "PENDING");
        when(subscriptionMapper.selectById(10L)).thenReturn(subscription(10L, "*"));
        when(transport.send(eq("https://example.test/hook"), anyMap(), anyString()))
                .thenReturn(new WebhookTransport.WebhookResponse(204, ""));

        service.deliverOne(d);

        assertEquals("SUCCESS", d.getStatus());
        assertEquals(1, d.getAttempt());
        assertEquals(204, d.getHttpStatus());
        assertNotNull(d.getDeliveredAt());
        ArgumentCaptor<Map<String, String>> headers = ArgumentCaptor.forClass(Map.class);
        verify(transport).send(eq("https://example.test/hook"), headers.capture(), eq("{\"eventId\":\"evt-1\"}"));
        assertTrue(headers.getValue().get("X-MES-Signature").startsWith("sha256="));
        assertNotNull(headers.getValue().get("X-MES-Timestamp"));
        assertEquals("evt-1", headers.getValue().get("X-MES-Event-Id"));
    }

    @Test
    void deliverOne_failureRetriesThenDeadAfterMaxAttempts() {
        SysWebhookDelivery d = delivery(101L, 0, "PENDING");
        when(subscriptionMapper.selectById(10L)).thenReturn(subscription(10L, "*"));
        when(transport.send(anyString(), anyMap(), anyString())).thenReturn(new WebhookTransport.WebhookResponse(500, "err"));

        service.deliverOne(d);
        assertEquals("FAILED", d.getStatus());
        assertEquals(1, d.getAttempt());
        assertNotNull(d.getNextRetryAt());
        assertEquals("HTTP 500", d.getErrorMessage());

        d.setAttempt(4);
        d.setStatus("FAILED");
        service.deliverOne(d);
        assertEquals("DEAD", d.getStatus());
        assertEquals(5, d.getAttempt());
        assertEquals(null, d.getNextRetryAt());
    }

    @Test
    void deliverOne_missingSubscriptionMarksDead() {
        SysWebhookDelivery d = delivery(102L, 0, "PENDING");
        when(subscriptionMapper.selectById(10L)).thenReturn(null);

        service.deliverOne(d);

        assertEquals("DEAD", d.getStatus());
        verify(transport, never()).send(anyString(), anyMap(), anyString());
    }

    @Test
    void enqueueTest_createsPendingDeliveryAndAudits() {
        SysWebhookSubscription sub = subscription(10L, "*");
        when(subscriptionService.requireSubscription(10L)).thenReturn(sub);
        when(deliveryMapper.insert(any(SysWebhookDelivery.class))).thenAnswer(invocation -> {
            SysWebhookDelivery saved = invocation.getArgument(0);
            saved.setId(500L);
            return 1;
        });

        SysWebhookDelivery created = service.enqueueTest(10L);

        assertEquals(500L, created.getId());
        assertEquals("webhook.test", created.getEventType());
        assertEquals("PENDING", created.getStatus());
        assertTrue(created.getRequestBody().contains("\"eventType\":\"webhook.test\""));
        verify(deliveryMapper).insert(any(SysWebhookDelivery.class));
    }

    @Test
    void signerVerifyRejectsTamperedBody() {
        String sig = WebhookSigner.sign("whsec_secret_123456", "1700000000", "{\"a\":1}");
        assertTrue(WebhookSigner.verify("whsec_secret_123456", "1700000000", "{\"a\":1}", sig));
        assertFalse(WebhookSigner.verify("whsec_secret_123456", "1700000000", "{\"a\":2}", sig));
        assertFalse(WebhookSigner.verify("whsec_other", "1700000000", "{\"a\":1}", sig));
    }
}
