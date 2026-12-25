package com.mes.dashboard.service.impl;

import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.QueryApi;
import com.influxdb.query.FluxRecord;
import com.influxdb.query.FluxTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InfluxStationCycleTimeServiceTest {

    @Mock
    private InfluxDBClient client;
    @Mock
    private QueryApi queryApi;

    private InfluxStationCycleTimeService service;

    @BeforeEach
    void setUp() {
        service = new InfluxStationCycleTimeService();
    }

    private void enable() {
        service.influxDBClient = client;
        service.bucketKey = "test_bucket";
        service.orgKey = "test_org";
    }

    private static FluxRecord record(Instant time, Object value) {
        FluxRecord record = mock(FluxRecord.class);
        org.mockito.Mockito.lenient().when(record.getTime()).thenReturn(time);
        org.mockito.Mockito.lenient().when(record.getValue()).thenReturn(value);
        return record;
    }

    private static FluxTable table(FluxRecord... records) {
        FluxTable table = mock(FluxTable.class);
        when(table.getRecords()).thenReturn(List.of(records));
        return table;
    }

    private static final Instant FROM = Instant.parse("2026-12-01T00:00:00Z");
    private static final Instant TO = Instant.parse("2026-12-02T00:00:00Z");

    @Test
    void disabledWithoutClientReturnsEmptyWithoutThrowing() {
        assertFalse(service.isEnabled());
        assertTrue(service.queryCycleTimes("st_20", FROM, TO, null).isEmpty());
        assertTrue(service.queryCycleTimes("st_20", FROM, TO, Duration.ofMinutes(1)).isEmpty());
    }

    @Test
    void rejectsInvalidStationIdRangeAndWindowEvenWhenDisabled() {
        assertThrows(IllegalArgumentException.class, () -> service.queryCycleTimes("st 20", FROM, TO, null));
        assertThrows(IllegalArgumentException.class, () -> service.queryCycleTimes("st\"20", FROM, TO, null));
        assertThrows(IllegalArgumentException.class, () -> service.queryCycleTimes(null, FROM, TO, null));
        assertThrows(IllegalArgumentException.class, () -> service.queryCycleTimes("st_20", TO, FROM, null));
        assertThrows(IllegalArgumentException.class, () -> service.queryCycleTimes("st_20", FROM, FROM, null));
        assertThrows(IllegalArgumentException.class, () -> service.queryCycleTimes("st_20", null, TO, null));
        assertThrows(IllegalArgumentException.class, () -> service.queryCycleTimes("st_20", FROM, TO, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> service.queryCycleTimes("st_20", FROM, TO, Duration.ofSeconds(-5)));
        verify(client, never()).getQueryApi();
    }

    @Test
    void queriesFluxWithStationFilterAndReturnsSortedRawSamples() {
        enable();
        when(client.getQueryApi()).thenReturn(queryApi);
        FluxTable table = mock(FluxTable.class);
        FluxRecord first = record(Instant.parse("2026-12-01T10:00:05Z"), 14.0);
        FluxRecord second = record(Instant.parse("2026-12-01T10:00:01Z"), 10.5);
        FluxRecord noTime = record(null, 99.0);
        FluxRecord notNumber = record(Instant.parse("2026-12-01T10:00:02Z"), "not-a-number");
        FluxRecord nullValue = record(Instant.parse("2026-12-01T10:00:03Z"), null);
        when(table.getRecords()).thenReturn(List.of(first, second, noTime, notNumber, nullValue));
        when(queryApi.query(anyString(), eq("test_org"))).thenReturn(List.of(table));

        List<Double> samples = service.queryCycleTimes("st_20", FROM, TO, null);

        assertTrue(service.isEnabled());
        assertEquals(List.of(10.5, 14.0), samples);
        ArgumentCaptor<String> fluxCaptor = ArgumentCaptor.forClass(String.class);
        verify(queryApi).query(fluxCaptor.capture(), eq("test_org"));
        String flux = fluxCaptor.getValue();
        assertTrue(flux.contains("from(bucket: \"test_bucket\")"), flux);
        assertTrue(flux.contains("range(start: 2026-12-01T00:00:00Z, stop: 2026-12-02T00:00:00Z)"), flux);
        assertTrue(flux.contains("r._measurement == \"station_cycle_time\""), flux);
        assertTrue(flux.contains("r._field == \"cycle_time\""), flux);
        assertTrue(flux.contains("r.station_id == \"st_20\""), flux);
        assertTrue(flux.contains("limit(n: 50000)"), flux);
    }

    @Test
    void aggregatesSamplesPerWindowChronologically() {
        enable();
        when(client.getQueryApi()).thenReturn(queryApi);
        FluxTable table = table(
                record(Instant.parse("2026-12-01T00:00:10Z"), 10.0),
                record(Instant.parse("2026-12-01T00:00:40Z"), 20.0),
                record(Instant.parse("2026-12-01T00:01:05Z"), 30.0),
                record(Instant.parse("2026-12-01T00:01:30Z"), 40.0),
                record(Instant.parse("2026-12-01T00:03:00Z"), 50.0));
        when(queryApi.query(anyString(), eq("test_org"))).thenReturn(List.of(table));

        List<Double> windowed = service.queryCycleTimes("st_20", FROM, TO, Duration.ofMinutes(1));

        assertEquals(3, windowed.size());
        assertEquals(15.0, windowed.get(0), 1e-9);
        assertEquals(35.0, windowed.get(1), 1e-9);
        assertEquals(50.0, windowed.get(2), 1e-9);
    }

    @Test
    void handlesEmptyAndNullQueryResults() {
        enable();
        when(client.getQueryApi()).thenReturn(queryApi);
        when(queryApi.query(anyString(), eq("test_org"))).thenReturn(null);
        assertTrue(service.queryCycleTimes("st_20", FROM, TO, null).isEmpty());

        when(queryApi.query(anyString(), eq("test_org"))).thenReturn(List.of());
        assertTrue(service.queryCycleTimes("st_20", FROM, TO, Duration.ofMinutes(5)).isEmpty());
    }

    @Test
    void wrapsQueryFailuresInIllegalStateException() {
        enable();
        when(client.getQueryApi()).thenReturn(queryApi);
        when(queryApi.query(anyString(), eq("test_org"))).thenThrow(new RuntimeException("boom"));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.queryCycleTimes("st_20", FROM, TO, null));
        assertTrue(ex.getMessage().contains("读取 InfluxDB 实测节拍失败"));
        assertTrue(ex.getMessage().contains("boom"));
    }

    @Test
    void aggregateByWindowAveragesBucketsAndValidatesWindow() {
        List<InfluxStationCycleTimeService.CycleSample> samples = List.of(
                new InfluxStationCycleTimeService.CycleSample(Instant.ofEpochSecond(120), 8.0),
                new InfluxStationCycleTimeService.CycleSample(Instant.ofEpochSecond(59), 1.0),
                new InfluxStationCycleTimeService.CycleSample(Instant.ofEpochSecond(60), 2.0),
                new InfluxStationCycleTimeService.CycleSample(Instant.ofEpochSecond(119), 4.0));

        assertEquals(List.of(1.0, 3.0, 8.0),
                InfluxStationCycleTimeService.aggregateByWindow(samples, Duration.ofSeconds(60)));
        assertTrue(InfluxStationCycleTimeService.aggregateByWindow(List.of(), Duration.ofSeconds(60)).isEmpty());
        assertTrue(InfluxStationCycleTimeService.aggregateByWindow(null, Duration.ofSeconds(60)).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> InfluxStationCycleTimeService.aggregateByWindow(samples, Duration.ZERO));
    }
}
