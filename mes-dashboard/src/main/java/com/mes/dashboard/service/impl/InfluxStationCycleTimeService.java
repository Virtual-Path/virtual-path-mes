package com.mes.dashboard.service.impl;

import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.QueryApi;
import com.influxdb.query.FluxRecord;
import com.influxdb.query.FluxTable;
import com.mes.dashboard.service.StationCycleTimeService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Pattern;

/**
 * InfluxDB implementation of {@link StationCycleTimeService}.
 *
 * <p>Flux query (measurement {@code station_cycle_time}, tag {@code station_id},
 * field {@code cycle_time} in seconds):</p>
 * <pre>
 * from(bucket: "...") |&gt; range(start: from, stop: to)
 *   |&gt; filter(fn: (r) =&gt; r._measurement == "station_cycle_time" and r._field == "cycle_time" and r.station_id == "&lt;stationId&gt;")
 *   |&gt; limit(n: 50000)
 * </pre>
 *
 * <p>InfluxDB is optional: when {@code INFLUXDB_URL/INFLUXDB_TOKEN} are not configured the
 * client bean is {@code null} and this service reports {@link #isEnabled()} = false.</p>
 */
@Slf4j
@Service
public class InfluxStationCycleTimeService implements StationCycleTimeService {

    public static final String MEASUREMENT = "station_cycle_time";
    public static final String FIELD = "cycle_time";
    public static final int MAX_SAMPLES = 50_000;

    private static final Pattern STATION_ID = Pattern.compile("^[A-Za-z0-9_.:-]{1,128}$");

    @Value("${influxdb.bucket:mes_metrics}")
    String bucketKey = "mes_metrics";

    @Value("${influxdb.org:mes}")
    String orgKey = "mes";

    @Autowired(required = false)
    InfluxDBClient influxDBClient;

    @Override
    public boolean isEnabled() {
        return influxDBClient != null;
    }

    @Override
    public List<Double> queryCycleTimes(String stationId, Instant from, Instant to, Duration window) {
        if (stationId == null || !STATION_ID.matcher(stationId).matches()) {
            throw new IllegalArgumentException("stationId 非法，仅允许字母、数字、下划线、点、冒号与连字符，长度 1~128");
        }
        if (from == null || to == null || !from.isBefore(to)) {
            throw new IllegalArgumentException("时间范围非法：from 必须早于 to");
        }
        if (window != null && (window.isZero() || window.isNegative())) {
            throw new IllegalArgumentException("window 必须大于 0");
        }
        if (!isEnabled()) {
            return new ArrayList<>();
        }
        String flux = String.format(
                "from(bucket: \"%s\") |> range(start: %s, stop: %s) "
                        + "|> filter(fn: (r) => r._measurement == \"%s\" and r._field == \"%s\" and r.station_id == \"%s\") "
                        + "|> limit(n: %d)",
                escapeFluxString(bucketKey),
                DateTimeFormatter.ISO_INSTANT.format(from),
                DateTimeFormatter.ISO_INSTANT.format(to),
                MEASUREMENT,
                FIELD,
                escapeFluxString(stationId),
                MAX_SAMPLES);

        List<FluxTable> tables;
        try {
            QueryApi queryApi = influxDBClient.getQueryApi();
            tables = queryApi.query(flux, orgKey);
        } catch (Exception e) {
            throw new IllegalStateException("读取 InfluxDB 实测节拍失败: " + e.getMessage(), e);
        }

        List<CycleSample> samples = new ArrayList<>();
        if (tables != null) {
            for (FluxTable table : tables) {
                if (table == null || table.getRecords() == null) {
                    continue;
                }
                for (FluxRecord record : table.getRecords()) {
                    if (record == null || record.getTime() == null) {
                        continue;
                    }
                    Object value = record.getValue();
                    if (value instanceof Number number) {
                        double d = number.doubleValue();
                        if (Double.isFinite(d) && d >= 0) {
                            samples.add(new CycleSample(record.getTime(), d));
                        }
                    }
                }
            }
        }
        if (window == null) {
            samples.sort(Comparator.comparing(CycleSample::time));
            List<Double> values = new ArrayList<>(samples.size());
            for (CycleSample sample : samples) {
                values.add(sample.value());
            }
            return values;
        }
        return aggregateByWindow(samples, window);
    }

    /** One measured cycle time sample. */
    public record CycleSample(Instant time, double value) {
    }

    /**
     * Average samples per fixed window bucket ({@code floor(epochMilli / windowMs)}),
     * returned in chronological order.
     */
    public static List<Double> aggregateByWindow(List<CycleSample> samples, Duration window) {
        List<Double> result = new ArrayList<>();
        if (samples == null || samples.isEmpty()) {
            return result;
        }
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("window 必须大于 0");
        }
        long windowMs = Math.max(1L, window.toMillis());
        List<CycleSample> sorted = new ArrayList<>(samples);
        sorted.sort(Comparator.comparing(CycleSample::time));
        // bucket → [sum, count]
        TreeMap<Long, double[]> buckets = new TreeMap<>();
        for (CycleSample sample : sorted) {
            if (sample == null || sample.time() == null) {
                continue;
            }
            long bucket = Math.floorDiv(sample.time().toEpochMilli(), windowMs);
            double[] acc = buckets.computeIfAbsent(bucket, key -> new double[2]);
            acc[0] += sample.value();
            acc[1] += 1.0;
        }
        for (double[] acc : buckets.values()) {
            result.add(acc[0] / acc[1]);
        }
        return result;
    }

    private String escapeFluxString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
