package com.mes.dashboard.websocket;

import com.mes.dashboard.service.DashboardService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardWebSocketHandlerTest {

    @Mock
    private DashboardService dashboardService;

    private DashboardWebSocketHandler handler;

    @BeforeEach
    void setUp() {
        handler = new DashboardWebSocketHandler(dashboardService);
    }

    @AfterEach
    void tearDown() {
        handler.shutdown();
    }

    private static WebSocketSession session(String id, boolean open) {
        WebSocketSession session = mock(WebSocketSession.class);
        org.mockito.Mockito.lenient().when(session.getId()).thenReturn(id);
        org.mockito.Mockito.lenient().when(session.isOpen()).thenReturn(open);
        return session;
    }

    private static Map<String, Object> twinMessage() {
        Map<String, Object> update = new LinkedHashMap<>();
        update.put("modelInstanceId", "st_20");
        update.put("property", "state");
        update.put("value", "RUNNING");
        update.put("deviceId", "DEV-001");
        update.put("rawValue", 1);
        update.put("ts", 123L);
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("type", "twin.point.update");
        message.put("deviceId", "DEV-001");
        message.put("ts", 123L);
        message.put("updates", List.of(update));
        return message;
    }

    @Test
    void publishTwinPointUpdatesBroadcastsJsonToOpenSessionsOnly() throws Exception {
        WebSocketSession open = session("open", true);
        WebSocketSession closed = session("closed", false);
        handler.afterConnectionEstablished(open);
        handler.afterConnectionEstablished(closed);

        handler.publishTwinPointUpdates(twinMessage());

        ArgumentCaptor<TextMessage> captor = ArgumentCaptor.forClass(TextMessage.class);
        verify(open).sendMessage(captor.capture());
        verify(closed, never()).sendMessage(any());
        String payload = captor.getValue().getPayload();
        assertTrue(payload.contains("\"type\":\"twin.point.update\""), payload);
        assertTrue(payload.contains("\"deviceId\":\"DEV-001\""), payload);
        assertTrue(payload.contains("\"modelInstanceId\":\"st_20\""), payload);
        assertTrue(payload.contains("\"property\":\"state\""), payload);
        assertTrue(payload.contains("\"value\":\"RUNNING\""), payload);
        assertTrue(payload.contains("\"rawValue\":1"), payload);
        assertTrue(payload.contains("\"ts\":123"), payload);

        // Closed session was pruned; a later broadcast only reaches the remaining open session.
        handler.broadcastJson(Map.of("type", "ping"));
        verify(open, times(2)).sendMessage(any());
        verify(closed, never()).sendMessage(any());
    }

    @Test
    void broadcastingWithoutSessionsIsANoOp() {
        assertDoesNotThrow(() -> handler.publishTwinPointUpdates(twinMessage()));
        assertDoesNotThrow(() -> handler.broadcastJson(Map.of("a", 1)));
        assertDoesNotThrow(() -> handler.broadcastText("{}"));
        assertDoesNotThrow(() -> handler.publishTwinPointUpdates(null));
        assertDoesNotThrow(() -> handler.broadcastJson(null));
    }

    @Test
    void sendFailureRemovesSessionAndDoesNotPropagate() throws Exception {
        WebSocketSession broken = session("broken", true);
        doThrow(new IOException("broken pipe")).when(broken).sendMessage(any());
        handler.afterConnectionEstablished(broken);

        assertDoesNotThrow(() -> handler.broadcastJson(Map.of("a", 1)));
        assertDoesNotThrow(() -> handler.broadcastJson(Map.of("a", 2)));

        verify(broken, times(1)).sendMessage(any());
    }

    @Test
    void closedSessionsAreRemoved() throws Exception {
        WebSocketSession session = session("s1", true);
        handler.afterConnectionEstablished(session);
        handler.afterConnectionClosed(session, CloseStatus.NORMAL);

        handler.broadcastJson(Map.of("a", 1));

        verify(session, never()).sendMessage(any());
    }

    @Test
    void subscribeAndUnsubscribeMessagesAreAccepted() throws Exception {
        WebSocketSession session = session("s1", true);
        handler.afterConnectionEstablished(session);
        assertDoesNotThrow(() -> handler.handleTextMessage(session, new TextMessage("SUBSCRIBE:ws-1")));
        assertDoesNotThrow(() -> handler.handleTextMessage(session, new TextMessage("UNSUBSCRIBE")));
    }
}
