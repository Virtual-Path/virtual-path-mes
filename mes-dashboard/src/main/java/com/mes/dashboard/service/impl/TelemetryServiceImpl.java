package com.mes.dashboard.service.impl;

import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.QueryApi;
import com.influxdb.client.WriteApiBlocking;
import com.influxdb.client.domain.WritePrecision;
import com.influxdb.query.FluxRecord;
import com.influxdb.query.FluxTable;
import com.mes.dashboard.entity.DeviceStatus;
import com.mes.dashboard.service.TelemetryService;
import com.mes.dashboard.util.DeviceCodeValidator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 设备遥测时序服务实现（InfluxDB）
 * 写入：measurement=device_telemetry，tags=device_code，fields=temperature/speed/pressure/power/status
 */
@Slf4j
@Service
public class TelemetryServiceImpl implements TelemetryService {

    private static final String MEASUREMENT = "device_telemetry";
    private static final String CYCLE_TIME_MEASUREMENT = "station_cycle_time";
    private static final String CYCLE_TIME_TAG = "station_id";
    private static final String CYCLE_TIME_FIELD = "cycle_time";

    @org.springframework.beans.factory.annotation.Value("${influxdb.bucket:mes_metrics}")
    private String bucketKey = "mes_metrics";

    @org.springframework.beans.factory.annotation.Value("${influxdb.org:mes}")
    private String orgKey = "mes";

    /** 是否把遥测中携带的工位节拍同步写入 station_cycle_time（默认开启）。 */
    @org.springframework.beans.factory.annotation.Value("${mes.influx.cycle-time-enabled:true}")
    private boolean cycleTimeEnabled = true;

    /**
     * InfluxDB 客户端（可选注入：未配置 INFLUXDB_URL/INFLUXDB_TOKEN 时为 null，历史遥测降级不可用但不影响启动）
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private InfluxDBClient influxDBClient;

    @Override
    public boolean isEnabled() {
        return influxDBClient != null;
    }

    @Override
    public void writeTelemetry(DeviceStatus device) {
        if (!isEnabled() || device == null) {
            return;
        }
        writeTelemetry(
                device.getDeviceCode(),
                device.getStatus(),
                device.getTemperature() != null ? device.getTemperature() : 0,
                device.getSpeed() != null ? device.getSpeed() : 0,
                0, 0);
    }

    @Override
    public void writeTelemetry(String deviceCode, String status, double temperature, double speed, double pressure, double power) {
        if (!isEnabled() || deviceCode == null || deviceCode.isBlank()) {
            return;
        }
        // 白名单校验：不合法直接拒绝写入，避免污染时序库并消除行协议注入面
        if (!DeviceCodeValidator.isValid(deviceCode)) {
            log.warn("Rejected telemetry write for invalid deviceCode: {}", deviceCode);
            return;
        }
        try {
            WriteApiBlocking writeApi = influxDBClient.getWriteApiBlocking();
            String line = String.format(
                    "%s,device_code=%s status=\"%s\",temperature=%f,speed=%f,pressure=%f,power=%f",
                    MEASUREMENT,
                    escapeTag(deviceCode),
                    escapeFieldValue(status == null ? "UNKNOWN" : status),
                    temperature, speed, pressure, power);
            writeApi.writeRecord(bucketKey, orgKey, WritePrecision.S, line);
        } catch (Exception e) {
            log.debug("Write telemetry to InfluxDB failed: {}", e.getMessage());
        }
    }

    @Override
    public void writeStationCycleTime(String stationId, double cycleTimeSeconds) {
        if (!cycleTimeEnabled) {
            log.debug("Station cycle-time write disabled (mes.influx.cycle-time-enabled=false)");
            return;
        }
        if (!isEnabled()) {
            log.debug("InfluxDB not configured; skipping station cycle-time write");
            return;
        }
        String normalizedStationId = stationId == null ? "" : stationId.trim();
        if (normalizedStationId.isEmpty()) {
            log.debug("Skipping station cycle-time write: blank stationId");
            return;
        }
        if (!Double.isFinite(cycleTimeSeconds) || cycleTimeSeconds <= 0d) {
            log.debug("Skipping station cycle-time write for {}: invalid value {}", normalizedStationId, cycleTimeSeconds);
            return;
        }
        try {
            WriteApiBlocking writeApi = influxDBClient.getWriteApiBlocking();
            String line = CYCLE_TIME_MEASUREMENT
                    + "," + CYCLE_TIME_TAG + "=" + escapeTag(normalizedStationId)
                    + " " + CYCLE_TIME_FIELD + "=" + Double.toString(cycleTimeSeconds);
            writeApi.writeRecord(bucketKey, orgKey, WritePrecision.S, line);
        } catch (Exception e) {
            log.debug("Write station cycle time to InfluxDB failed for {}: {}", normalizedStationId, e.getMessage());
        }
    }

    @Override
    public Map<String, Object> getDeviceHistory(String deviceCode, int hours, int interval) {
        Map<String, Object> result = new HashMap<>();
        result.put("times", new ArrayList<String>());
        result.put("temperature", new ArrayList<Double>());
        result.put("speed", new ArrayList<Double>());
        result.put("pressure", new ArrayList<Double>());
        result.put("power", new ArrayList<Double>());
        result.put("enabled", isEnabled());

        // 边界校验：deviceCode 会进入 Flux 查询串，白名单之外的输入一律拒绝（400）。
        // 不依赖「转义后就安全」——转义只是第二道防线，白名单才是根治。
        DeviceCodeValidator.requireValid(deviceCode);

        if (!isEnabled()) {
            return result;
        }

        try {
            int safeHours = Math.max(1, Math.min(hours, 168));
            int safeInterval = Math.max(10, Math.min(interval, 3600));
            // 行式查询（不 pivot，避免客户端类型解析问题），Java 端按 _field 分组
            String flux = String.format(
                    "from(bucket: \"%s\") " +
                    "|> range(start: -%dh) " +
                    "|> filter(fn: (r) => r._measurement == \"%s\" and r.device_code == \"%s\") " +
                    "|> filter(fn: (r) => r._field == \"temperature\" or r._field == \"speed\" or r._field == \"pressure\" or r._field == \"power\") " +
                    "|> aggregateWindow(every: %ds, fn: mean, createEmpty: false)",
                    bucketKey, safeHours, MEASUREMENT, escapeFluxStringLiteral(deviceCode), safeInterval);

            QueryApi queryApi = influxDBClient.getQueryApi();
            List<FluxTable> tables = queryApi.query(flux, orgKey);

            // 按时间轴聚合：time -> field -> value
            Map<Long, Map<String, Double>> series = new java.util.TreeMap<>();

            for (FluxTable table : tables) {
                for (FluxRecord record : table.getRecords()) {
                    Instant time = record.getTime();
                    if (time == null) continue;
                    String field = record.getField();
                    if (field == null) continue;
                    Object value = record.getValue();
                    if (!(value instanceof Number)) continue;
                    series.computeIfAbsent(time.toEpochMilli(), k -> new HashMap<>())
                            .put(field, ((Number) value).doubleValue());
                }
            }

            List<String> times = new ArrayList<>();
            List<Double> temperatures = new ArrayList<>();
            List<Double> speeds = new ArrayList<>();
            List<Double> pressures = new ArrayList<>();
            List<Double> powers = new ArrayList<>();

            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm");

            for (Map.Entry<Long, Map<String, Double>> entry : series.entrySet()) {
                Map<String, Double> row = entry.getValue();
                times.add(OffsetDateTime.ofInstant(Instant.ofEpochMilli(entry.getKey()), ZoneOffset.ofHours(8)).format(fmt));
                temperatures.add(row.getOrDefault("temperature", 0d));
                speeds.add(row.getOrDefault("speed", 0d));
                pressures.add(row.getOrDefault("pressure", 0d));
                powers.add(row.getOrDefault("power", 0d));
            }

            result.put("times", times);
            result.put("temperature", temperatures);
            result.put("speed", speeds);
            result.put("pressure", pressures);
            result.put("power", powers);
        } catch (Exception e) {
            log.warn("Query device history from InfluxDB failed: {}", e.getMessage());
            result.put("enabled", false);
        }
        return result;
    }

    private double num(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        return 0d;
    }

    /**
     * 转义行协议 tag 值：行协议里 {@code \ , = space} 都有语法含义，必须转义。
     * 反斜杠必须最先转义，否则会把后续转义产生的 {@code \} 再转义一次。
     */
    private String escapeTag(String value) {
        return value.replace("\\", "\\\\")
                .replace(",", "\\,")
                .replace(" ", "\\ ")
                .replace("=", "\\=");
    }

    /**
     * 转义 Flux 字符串字面量内容。
     *
     * <p>Flux 的字符串字面量由 {@code "} 界定，其中 {@code "} 与 {@code \} 是转义符。
     * 原实现只转义 tag 字符（{@code , space =}），一旦 deviceCode 里出现 {@code "}
     * 就能提前闭合字面量并插入任意 Flux 表达式（查询注入）。</p>
     */
    private String escapeFluxStringLiteral(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** 转义字段字符串值（引号/反斜杠/换行），防止破坏 InfluxDB 行协议 */
    private String escapeFieldValue(String value) {
        return value.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }
}

