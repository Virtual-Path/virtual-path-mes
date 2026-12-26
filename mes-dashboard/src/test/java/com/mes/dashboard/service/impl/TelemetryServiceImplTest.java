package com.mes.dashboard.service.impl;

import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.WriteApiBlocking;
import com.influxdb.client.domain.WritePrecision;
import com.mes.dashboard.entity.DeviceStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TelemetryServiceImplTest {

    @Mock
    private InfluxDBClient client;
    @Mock
    private WriteApiBlocking writeApi;

    private TelemetryServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new TelemetryServiceImpl();
        ReflectionTestUtils.setField(service, "influxDBClient", client);
    }

    private String captureWrittenLine(String expectedBucket, String expectedOrg) {
        ArgumentCaptor<String> bucketCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> orgCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<WritePrecision> precisionCaptor = ArgumentCaptor.forClass(WritePrecision.class);
        ArgumentCaptor<String> lineCaptor = ArgumentCaptor.forClass(String.class);
        verify(writeApi).writeRecord(bucketCaptor.capture(), orgCaptor.capture(), precisionCaptor.capture(), lineCaptor.capture());
        assertEquals(expectedBucket, bucketCaptor.getValue());
        assertEquals(expectedOrg, orgCaptor.getValue());
        assertEquals(WritePrecision.S, precisionCaptor.getValue());
        return lineCaptor.getValue();
    }

    @Test
    void stationCycleTimeWritesLineProtocolToMesMetricsBucket() {
        when(client.getWriteApiBlocking()).thenReturn(writeApi);

        service.writeStationCycleTime("ST-20", 12.5);

        String line = captureWrittenLine("mes_metrics", "mes");
        assertEquals("station_cycle_time,station_id=ST-20 cycle_time=12.5", line);
    }

    @Test
    void stationCycleTimeReusesConfiguredBucketAndOrgAndEscapesTagValues() {
        ReflectionTestUtils.setField(service, "bucketKey", "custom_bucket");
        ReflectionTestUtils.setField(service, "orgKey", "custom_org");
        when(client.getWriteApiBlocking()).thenReturn(writeApi);

        service.writeStationCycleTime("  ST 20,A=B\\C  ", 7.25);

        String line = captureWrittenLine("custom_bucket", "custom_org");
        assertEquals("station_cycle_time,station_id=ST\\ 20\\,A\\=B\\\\C cycle_time=7.25", line);
    }

    @Test
    void stationCycleTimeSkipsInvalidNonPositiveAndBlankInputs() {
        service.writeStationCycleTime("ST-20", 0d);
        service.writeStationCycleTime("ST-20", -1.5d);
        service.writeStationCycleTime("ST-20", Double.NaN);
        service.writeStationCycleTime("ST-20", Double.POSITIVE_INFINITY);
        service.writeStationCycleTime("ST-20", Double.NEGATIVE_INFINITY);
        service.writeStationCycleTime("   ", 10d);
        service.writeStationCycleTime(null, 10d);

        verify(client, never()).getWriteApiBlocking();
        verifyNoInteractions(writeApi);
    }

    @Test
    void stationCycleTimeRespectsToggleAndMissingClient() {
        ReflectionTestUtils.setField(service, "cycleTimeEnabled", false);
        service.writeStationCycleTime("ST-20", 12.5);
        verify(client, never()).getWriteApiBlocking();
        verifyNoInteractions(writeApi);

        TelemetryServiceImpl noClient = new TelemetryServiceImpl();
        assertDoesNotThrow(() -> noClient.writeStationCycleTime("ST-20", 12.5));
    }

    @Test
    void stationCycleTimeFailureIsSwallowedAndDoesNotBreakDeviceTelemetry() {
        when(client.getWriteApiBlocking()).thenThrow(new RuntimeException("influx down")).thenReturn(writeApi);
        assertDoesNotThrow(() -> service.writeStationCycleTime("ST-20", 12.5));

        DeviceStatus device = new DeviceStatus();
        device.setDeviceCode("DEV-001");
        device.setStatus("ONLINE");
        device.setTemperature(42.0);
        device.setSpeed(900.0);
        service.writeTelemetry(device);

        String line = captureWrittenLine("mes_metrics", "mes");
        assertEquals(
                "device_telemetry,device_code=DEV-001 status=\"ONLINE\",temperature=42.000000,speed=900.000000,pressure=0.000000,power=0.000000",
                line);
    }

    @Test
    void stationCycleTimeWriteApiFailureIsSwallowed() {
        when(client.getWriteApiBlocking()).thenReturn(writeApi);
        doThrow(new RuntimeException("write failed"))
                .when(writeApi).writeRecord(anyString(), anyString(), any(WritePrecision.class), anyString());

        assertDoesNotThrow(() -> service.writeStationCycleTime("ST-20", 12.5));
        verify(writeApi).writeRecord(anyString(), anyString(), any(WritePrecision.class), anyString());
    }
}
