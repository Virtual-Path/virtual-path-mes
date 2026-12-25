package com.mes.dashboard.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.dashboard.entity.TwinPointBinding;
import com.mes.dashboard.mapper.TwinPointBindingMapper;
import com.mes.dashboard.service.TwinPointBindingService.CompiledBinding;
import com.mes.dashboard.websocket.TwinRealtimePublisher;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TwinPointDispatcherTest {

    @Mock
    private TwinPointBindingService bindingService;
    @Mock
    private TwinRealtimePublisher publisher;

    private final TwinPointMappingEngine mappingEngine = new TwinPointMappingEngine();
    private TwinPointDispatcher dispatcher;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, TwinPointBinding.class);
    }

    @BeforeEach
    void setUp() {
        dispatcher = new TwinPointDispatcher(bindingService, mappingEngine, publisher);
    }

    private static CompiledBinding binding(long id, String pointKey, String modelInstanceId, String property,
                                           String valueType, Map<String, Object> mapping) {
        return new CompiledBinding(id, "DEV-001", pointKey, modelInstanceId, property, valueType, mapping);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> captureMessage() {
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(publisher).publishTwinPointUpdates(captor.capture());
        return captor.getValue();
    }

    @Test
    @SuppressWarnings("unchecked")
    void dispatchesAllMatchedBindingsInOneBatchedMessage() {
        List<CompiledBinding> bindings = List.of(
                binding(1L, "holding:40001", "st_20", "state", "enum",
                        Map.of("enumMap", Map.of("0", "IDLE", "1", "RUNNING"))),
                binding(2L, "mqtt:speed", "st_20", "speed", "number", Map.of("scale", 0.1)),
                binding(3L, "db:1:0", "st_30", "temperature", "number", Map.of()));
        when(bindingService.getBindingsForDevice("DEV-001")).thenReturn(bindings);
        Map<String, Object> record = Map.of(
                "deviceId", "DEV-001",
                "status", "ALARM",
                "data", Map.of("holding", Map.of("40001", 1), "speed", 1500, "db1", Map.of("0", 42.5)));

        int published = dispatcher.dispatch("DEV-001", record, 1_700_000_000_000L);

        assertEquals(3, published);
        Map<String, Object> message = captureMessage();
        assertEquals("twin.point.update", message.get("type"));
        assertEquals("DEV-001", message.get("deviceId"));
        assertEquals(1_700_000_000_000L, message.get("ts"));
        List<Map<String, Object>> updates = (List<Map<String, Object>>) message.get("updates");
        assertEquals(3, updates.size());

        Map<String, Object> state = updates.get(0);
        assertEquals("st_20", state.get("modelInstanceId"));
        assertEquals("state", state.get("property"));
        assertEquals("RUNNING", state.get("value"));
        assertEquals("DEV-001", state.get("deviceId"));
        assertEquals(1, state.get("rawValue"));
        assertEquals(1_700_000_000_000L, state.get("ts"));

        Map<String, Object> speed = updates.get(1);
        assertEquals("speed", speed.get("property"));
        assertEquals(150.0, ((Number) speed.get("value")).doubleValue(), 1e-9);
        assertEquals(1500, speed.get("rawValue"));

        Map<String, Object> temperature = updates.get(2);
        assertEquals("st_30", temperature.get("modelInstanceId"));
        assertEquals("temperature", temperature.get("property"));
        assertEquals(42.5, ((Number) temperature.get("value")).doubleValue(), 1e-9);
        assertEquals(42.5, ((Number) temperature.get("rawValue")).doubleValue(), 1e-9);
    }

    @Test
    @SuppressWarnings("unchecked")
    void skipsMissingPointsAndIsolatesFailingBindings() {
        List<CompiledBinding> bindings = List.of(
                binding(1L, "mqtt:missing", "st_20", "speed", "number", Map.of()),
                binding(2L, "holding:40001", "st_20", "state", "enum", Map.of("enumMap", Map.of("1", "RUNNING"))),
                binding(3L, "mqtt:speed", "st_20", "speed", "number", Map.of("scale", 0.1, "max", 10)));
        when(bindingService.getBindingsForDevice("DEV-001")).thenReturn(bindings);
        Map<String, Object> record = Map.of(
                "deviceId", "DEV-001",
                "data", Map.of("holding", Map.of("40001", 9), "speed", 200));

        int published = dispatcher.dispatch("DEV-001", record, 55L);

        assertEquals(1, published, "enum miss is skipped and the remaining good binding still publishes");
        Map<String, Object> message = captureMessage();
        assertEquals(55L, message.get("ts"));
        List<Map<String, Object>> updates = (List<Map<String, Object>>) message.get("updates");
        assertEquals(1, updates.size());
        assertEquals("speed", updates.get(0).get("property"));
        assertEquals(10.0, ((Number) updates.get(0).get("value")).doubleValue(), 1e-9, "200*0.1=20 clamped to 10");
    }

    @Test
    void returnsZeroWithoutPublishingWhenNoBindingMatches() {
        when(bindingService.getBindingsForDevice("DEV-001")).thenReturn(List.of());
        assertEquals(0, dispatcher.dispatch("DEV-001", Map.of("data", Map.of("speed", 10)), 1L));

        when(bindingService.getBindingsForDevice("DEV-001")).thenReturn(List.of(
                binding(1L, "mqtt:missing", "st_20", "speed", "number", Map.of())));
        assertEquals(0, dispatcher.dispatch("DEV-001", Map.of("data", Map.of("speed", 10)), 2L));

        verifyNoInteractions(publisher);
    }

    @Test
    void ignoresBlankDeviceOrNullRecord() {
        assertEquals(0, dispatcher.dispatch(null, Map.of("a", 1)));
        assertEquals(0, dispatcher.dispatch("  ", Map.of("a", 1)));
        assertEquals(0, dispatcher.dispatch("DEV-001", null));
        verifyNoInteractions(bindingService);
        verifyNoInteractions(publisher);
    }

    @Test
    void isolatesPublisherFailure() {
        when(bindingService.getBindingsForDevice("DEV-001")).thenReturn(List.of(
                binding(1L, "mqtt:speed", "st_20", "speed", "number", Map.of())));
        doThrow(new RuntimeException("ws down")).when(publisher).publishTwinPointUpdates(any());

        int published = dispatcher.dispatch("DEV-001", Map.of("data", Map.of("speed", 10)), 1L);

        assertEquals(1, published, "publisher failure never propagates to the caller");
    }

    @Test
    void isolatesBindingLookupFailure() {
        when(bindingService.getBindingsForDevice("DEV-001")).thenThrow(new RuntimeException("db down"));

        int published = dispatcher.dispatch("DEV-001", Map.of("data", Map.of("speed", 10)), 1L);

        assertEquals(0, published);
        verifyNoInteractions(publisher);
    }

    @Test
    @SuppressWarnings("unchecked")
    void dispatchesEndToEndWithCachedBindingService() {
        TwinPointBindingMapper mapper = mock(TwinPointBindingMapper.class);
        TwinPointBinding row = new TwinPointBinding();
        row.setId(11L);
        row.setDeviceId("DEV-9");
        row.setPointKey("mqtt:temperature");
        row.setModelInstanceId("st_10");
        row.setProperty("temperature");
        row.setValueType("number");
        row.setMapping("{\"scale\":1,\"offset\":0,\"max\":80}");
        row.setEnabled(1);
        row.setDeleted(0);
        when(mapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(row));

        TwinPointBindingService realService = new TwinPointBindingService(mapper, mappingEngine, new ObjectMapper());
        TwinRealtimePublisher realtimePublisher = mock(TwinRealtimePublisher.class);
        TwinPointDispatcher realDispatcher = new TwinPointDispatcher(realService, mappingEngine, realtimePublisher);

        assertEquals(1, realDispatcher.dispatch("DEV-9", Map.of("data", Map.of("temperature", 95)), 100L));
        assertEquals(1, realDispatcher.dispatch("DEV-9", Map.of("data", Map.of("temperature", 50)), 200L));
        verify(mapper, times(1)).selectList(any(LambdaQueryWrapper.class));

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(realtimePublisher, times(2)).publishTwinPointUpdates(captor.capture());
        List<Map<String, Object>> messages = new ArrayList<>(captor.getAllValues());
        Map<String, Object> first = messages.get(0);
        assertEquals("twin.point.update", first.get("type"));
        List<Map<String, Object>> updates = (List<Map<String, Object>>) first.get("updates");
        assertEquals(80.0, ((Number) updates.get(0).get("value")).doubleValue(), 1e-9);
        assertEquals("st_10", updates.get(0).get("modelInstanceId"));
        assertEquals("temperature", updates.get(0).get("property"));
        assertEquals(95, updates.get(0).get("rawValue"));
        assertEquals(100L, updates.get(0).get("ts"));
        Map<String, Object> secondUpdates = (Map<String, Object>) ((List<?>) messages.get(1).get("updates")).get(0);
        assertEquals(50.0, ((Number) secondUpdates.get("value")).doubleValue(), 1e-9);
        assertTrue(realService.cachedBindingCount() == 1);
    }
}
