package com.mes.dashboard.consumer;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.dashboard.entity.AlarmEvent;
import com.mes.dashboard.entity.DeviceStatus;
import com.mes.dashboard.mapper.AlarmMapper;
import com.mes.dashboard.mapper.DeviceStatusMapper;
import com.mes.dashboard.service.TelemetryService;
import com.mes.dashboard.service.TwinPointDispatcher;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.listener.ListenerExecutionFailedException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KafkaDeviceDataConsumerTest {

    @Mock
    private DeviceStatusMapper deviceStatusMapper;
    @Mock
    private AlarmMapper alarmMapper;
    @Mock
    private TelemetryService telemetryService;
    @Mock
    private TwinPointDispatcher twinPointDispatcher;

    private KafkaDeviceDataConsumer consumer;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, DeviceStatus.class);
        TableInfoHelper.initTableInfo(assistant, AlarmEvent.class);
    }

    @BeforeEach
    void setUp() {
        consumer = new KafkaDeviceDataConsumer(deviceStatusMapper, alarmMapper, telemetryService,
                twinPointDispatcher, new ObjectMapper());
    }

    private static DeviceStatus existing(String status) {
        DeviceStatus device = new DeviceStatus();
        device.setId(1L);
        device.setDeviceCode("DEV-001");
        device.setDeviceName("CNC-1");
        device.setStatus(status);
        device.setTemperature(30.0);
        device.setSpeed(0.0);
        device.setDeleted(0);
        return device;
    }

    @Test
    @SuppressWarnings("unchecked")
    void consumeUpdatesDeviceWritesTelemetryAndDispatchesTwinPoints() {
        DeviceStatus device = existing("ONLINE");
        when(deviceStatusMapper.selectOne(any())).thenReturn(device);

        consumer.consumeDeviceData("{\"deviceId\":\"DEV-001\",\"status\":\"ONLINE\",\"data\":{\"temperature\":55.0,\"speed\":1200}}");

        assertEquals(55.0, device.getTemperature());
        assertEquals(1200.0, device.getSpeed());
        assertEquals("ONLINE", device.getStatus());
        verify(deviceStatusMapper).updateById(device);
        verify(telemetryService).writeTelemetry(device);
        verify(alarmMapper, never()).insert(any(AlarmEvent.class));

        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(twinPointDispatcher).dispatch(eq("DEV-001"), captor.capture());
        assertEquals("ONLINE", captor.getValue().get("status"));
        assertEquals("DEV-001", captor.getValue().get("deviceId"));
    }

    @Test
    void dispatcherFailureDoesNotBreakTheTelemetryFlow() {
        DeviceStatus device = existing("ONLINE");
        when(deviceStatusMapper.selectOne(any())).thenReturn(device);
        doThrow(new RuntimeException("dispatch exploded")).when(twinPointDispatcher).dispatch(anyString(), any());

        consumer.consumeDeviceData("{\"deviceId\":\"DEV-001\",\"data\":{\"temperature\":50}}");

        assertEquals(50.0, device.getTemperature());
        verify(deviceStatusMapper).updateById(device);
        verify(telemetryService).writeTelemetry(device);
    }

    @Test
    void alarmTransitionCreatesAlarmAndStillDispatchesTwinPoints() {
        DeviceStatus device = existing("ONLINE");
        when(deviceStatusMapper.selectOne(any())).thenReturn(device);
        when(alarmMapper.selectCount(any())).thenReturn(0L);

        consumer.consumeDeviceData("{\"deviceId\":\"DEV-001\",\"status\":\"ALARM\",\"data\":{\"temperature\":90}}");

        assertEquals("ALARM", device.getStatus());
        ArgumentCaptor<AlarmEvent> alarmCaptor = ArgumentCaptor.forClass(AlarmEvent.class);
        verify(alarmMapper).insert(alarmCaptor.capture());
        assertEquals("DEV-001", alarmCaptor.getValue().getDeviceCode());
        assertEquals("ACTIVE", alarmCaptor.getValue().getStatus());
        verify(twinPointDispatcher).dispatch(eq("DEV-001"), any());
    }

    @Test
    void telemetryWorksWithoutTwinBindings() {
        DeviceStatus device = existing("ONLINE");
        when(deviceStatusMapper.selectOne(any())).thenReturn(device);
        when(twinPointDispatcher.dispatch(anyString(), any())).thenReturn(0);

        consumer.consumeDeviceData("{\"deviceCode\":\"DEV-001\",\"params\":{\"temperature\":41.5,\"speed\":800}}");

        assertEquals(41.5, device.getTemperature());
        assertEquals(800.0, device.getSpeed());
        verify(telemetryService).writeTelemetry(device);
        verify(twinPointDispatcher).dispatch(eq("DEV-001"), any());
    }

    @Test
    void rejectsInvalidJsonAndMessagesWithoutDeviceId() {
        assertThrows(ListenerExecutionFailedException.class, () -> consumer.consumeDeviceData("{bad json"));
        assertThrows(ListenerExecutionFailedException.class, () -> consumer.consumeDeviceData("{\"temperature\":10}"));
        verifyNoInteractions(twinPointDispatcher);
        verifyNoInteractions(telemetryService);
    }

    /* ==================== Station cycle time → InfluxDB ==================== */

    @Test
    void consumesCycleTimeFromTelemetryAndWritesStationCycleTime() {
        DeviceStatus device = existing("ONLINE");
        when(deviceStatusMapper.selectOne(any())).thenReturn(device);

        consumer.consumeDeviceData(
                "{\"deviceId\":\"DEV-001\",\"status\":\"ONLINE\",\"stationId\":\"ST-20\",\"cycleTime\":12.5,\"data\":{\"temperature\":48.0}}");

        assertEquals(48.0, device.getTemperature());
        verify(telemetryService).writeTelemetry(device);
        verify(telemetryService).writeStationCycleTime("ST-20", 12.5);
    }

    @Test
    void supportsSnakeCaseKeysNestedStationIdAndNumericStrings() {
        DeviceStatus device = existing("ONLINE");
        when(deviceStatusMapper.selectOne(any())).thenReturn(device);

        consumer.consumeDeviceData("{\"deviceId\":\"DEV-001\",\"station_id\":\"ST-07\",\"cycle_time\":\"9.75\"}");
        verify(telemetryService).writeStationCycleTime("ST-07", 9.75);

        consumer.consumeDeviceData(
                "{\"deviceId\":\"DEV-001\",\"data\":{\"temperature\":40,\"stationId\":\"ST-11\",\"cycle_time\":8}}");
        verify(telemetryService).writeStationCycleTime("ST-11", 8.0);
    }

    @Test
    void fallsBackToDeviceIdWhenStationIdIsMissing() {
        DeviceStatus device = existing("ONLINE");
        when(deviceStatusMapper.selectOne(any())).thenReturn(device);

        consumer.consumeDeviceData("{\"deviceCode\":\"DEV-001\",\"params\":{\"temperature\":41.5,\"cycleTime\":7.25}}");

        assertEquals(41.5, device.getTemperature());
        verify(telemetryService).writeStationCycleTime("DEV-001", 7.25);
    }

    @Test
    void skipsInvalidAndNonPositiveCycleTimes() {
        DeviceStatus device = existing("ONLINE");
        when(deviceStatusMapper.selectOne(any())).thenAnswer(inv -> device);

        String[] messages = {
                "{\"deviceId\":\"DEV-001\",\"cycleTime\":0}",
                "{\"deviceId\":\"DEV-001\",\"cycleTime\":-5}",
                "{\"deviceId\":\"DEV-001\",\"cycleTime\":\"abc\"}",
                "{\"deviceId\":\"DEV-001\",\"cycleTime\":null}",
                "{\"deviceId\":\"DEV-001\",\"cycleTime\":true}",
                "{\"deviceId\":\"DEV-001\",\"cycle_time\":\"\"}",
                "{\"deviceId\":\"DEV-001\",\"data\":{\"cycle_time\":-1}}",
                "{\"deviceId\":\"DEV-001\",\"status\":\"ONLINE\"}"
        };
        for (String message : messages) {
            consumer.consumeDeviceData(message);
        }

        verify(telemetryService, never()).writeStationCycleTime(anyString(), anyDouble());
        verify(twinPointDispatcher, org.mockito.Mockito.atLeastOnce()).dispatch(eq("DEV-001"), any());
    }

    @Test
    void cycleTimeExtractionHelpersHandleInvalidInputs() {
        assertNull(KafkaDeviceDataConsumer.extractCycleTime(null));
        assertEquals(12.5, KafkaDeviceDataConsumer.extractCycleTime(Map.of("cycleTime", 12.5)));
        assertEquals(6.5, KafkaDeviceDataConsumer.extractCycleTime(Map.of("data", Map.of("cycle_time", 6.5))));
        assertNull(KafkaDeviceDataConsumer.extractCycleTime(Map.of("cycleTime", 0)));
        assertNull(KafkaDeviceDataConsumer.extractCycleTime(Map.of("cycleTime", "nope")));
        assertNull(KafkaDeviceDataConsumer.extractCycleTime(Map.of("cycleTime", "  ")));
        assertNull(KafkaDeviceDataConsumer.extractCycleTime(Map.of("cycleTime", Double.NaN)));
        assertEquals("ST-9", KafkaDeviceDataConsumer.extractStationId(Map.of("stationId", " ST-9 "), "DEV-1"));
        assertEquals("ST-8", KafkaDeviceDataConsumer.extractStationId(Map.of("data", Map.of("station_id", "ST-8")), "DEV-1"));
        assertEquals("DEV-1", KafkaDeviceDataConsumer.extractStationId(Map.of("stationId", "  "), "DEV-1"));
        assertEquals("DEV-1", KafkaDeviceDataConsumer.extractStationId(null, "DEV-1"));
    }

    @Test
    void cycleTimeWriterFailureDoesNotBreakTelemetryFlow() {
        DeviceStatus device = existing("ONLINE");
        when(deviceStatusMapper.selectOne(any())).thenReturn(device);
        doThrow(new RuntimeException("influx down")).when(telemetryService).writeStationCycleTime(anyString(), anyDouble());

        consumer.consumeDeviceData("{\"deviceId\":\"DEV-001\",\"status\":\"ONLINE\",\"data\":{\"temperature\":50,\"cycleTime\":11.2}}");

        verify(deviceStatusMapper).updateById(device);
        verify(telemetryService).writeTelemetry(device);
        verify(twinPointDispatcher).dispatch(eq("DEV-001"), any());
    }
}
