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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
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
}
