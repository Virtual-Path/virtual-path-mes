package com.mes.dashboard.service;

import com.mes.common.exception.BizException;
import com.mes.common.service.AuditService;
import com.mes.dashboard.dto.SimCalibrationApplyRequest;
import com.mes.dashboard.dto.SimCalibrationFitRequest;
import com.mes.dashboard.service.SimScenarioClient.SimNotFoundException;
import com.mes.dashboard.service.SimScenarioClient.SimUnavailableException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M5 simulation ↔ real-time data bidirectional sync (cycle-time calibration).
 *
 * <ul>
 *   <li>{@link #fit}: read measured station cycle times (InfluxDB), compute statistics and
 *       suggest a Scenario v1 cycleTime distribution; compares with the current scenario
 *       station value when the sim service is reachable (tolerant when it is not).</li>
 *   <li>{@link #apply}: after explicit approval ({@code approved=true}) read the scenario from
 *       sim, replace the station's {@code process.cycleTime}, PUT it back and record an audit
 *       line ({@value #AUDIT_ACTION}).</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SimCalibrationService {

    public static final String AUDIT_ACTION = "sim.calibration.apply";
    public static final int SMALL_SAMPLE_THRESHOLD = 30;
    public static final String MEASUREMENT_HINT =
            "InfluxDB measurement station_cycle_time (tag station_id, field cycle_time, seconds)";

    private static final Pattern ID_PATTERN = Pattern.compile("^[A-Za-z0-9_.:-]{1,128}$");
    private static final Pattern WINDOW_PATTERN = Pattern.compile("^(\\d+)(ms|s|m|h)$");

    private final StationCycleTimeService cycleTimeService;
    private final SimScenarioClient simScenarioClient;
    private final AuditService auditService;

    /* ==================== Fit ==================== */

    public Map<String, Object> fit(SimCalibrationFitRequest request) {
        if (request == null) {
            throw new BizException(400, "请求体不能为空");
        }
        String scenarioId = requireId(request.getScenarioId(), "scenarioId");
        String stationId = requireId(request.getStationId(), "stationId");
        Instant from = parseInstant(request.getFrom(), "from", false);
        Instant to = parseInstant(request.getTo(), "to", true);
        Duration window = parseWindow(request.getWindow());
        if (!from.isBefore(to)) {
            throw new BizException(400, "from 必须早于 to");
        }

        boolean influxEnabled = cycleTimeService.isEnabled();
        List<Double> samples = new ArrayList<>();
        if (influxEnabled) {
            List<Double> raw;
            try {
                raw = cycleTimeService.queryCycleTimes(stationId, from, to, window);
            } catch (IllegalArgumentException e) {
                throw new BizException(400, e.getMessage());
            } catch (RuntimeException e) {
                throw new BizException(502, "读取实测节拍数据失败: " + e.getMessage());
            }
            if (raw != null) {
                for (Double value : raw) {
                    if (value != null && Double.isFinite(value) && value >= 0) {
                        samples.add(value);
                    }
                }
            }
            Collections.sort(samples);
        }

        Map<String, Object> stats = samples.isEmpty() ? null : computeStats(samples);
        Map<String, Object> suggested = samples.isEmpty() ? null : suggestDistribution(samples, stats);

        // Current scenario value — tolerant when sim is not reachable.
        Map<String, Object> scenario = null;
        String simError = null;
        try {
            scenario = simScenarioClient.getScenario(scenarioId);
        } catch (SimNotFoundException e) {
            simError = "仿真方案不存在: " + scenarioId;
        } catch (SimUnavailableException e) {
            simError = e.getMessage();
        } catch (RuntimeException e) {
            simError = "仿真服务调用失败: " + e.getMessage();
        }
        Map<String, Object> station = scenario == null ? null : ScenarioStations.findStation(scenario, stationId);
        Map<String, Object> current = station == null ? null : ScenarioStations.cycleTime(station);
        Double currentCenter = ScenarioStations.centerOf(current);
        Double suggestedCenter = stats == null ? null : (Double) stats.get("mean");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scenarioId", scenarioId);
        result.put("stationId", stationId);
        result.put("from", from.toString());
        result.put("to", to.toString());
        result.put("window", window == null ? null : formatWindow(window));
        result.put("influxEnabled", influxEnabled);
        result.put("sampleCount", samples.size());
        result.put("measurement", MEASUREMENT_HINT);
        result.put("stats", stats);
        result.put("suggestedDistribution", suggested);
        result.put("suggestedMean", suggestedCenter == null ? null : round4(suggestedCenter));
        result.put("simAvailable", scenario != null);
        result.put("simError", simError);
        result.put("stationFound", station != null);
        result.put("stationName", station == null ? null : station.get("name"));
        result.put("currentDistribution", current);
        result.put("currentMean", currentCenter == null ? null : round4(currentCenter));
        result.put("deviation", computeDeviation(currentCenter, suggestedCenter));

        String note;
        if (!influxEnabled) {
            note = "InfluxDB 未配置，无法读取实测节拍数据；请配置 INFLUXDB_URL / INFLUXDB_TOKEN";
        } else if (samples.isEmpty()) {
            note = "所选时间范围内没有实测节拍数据";
        } else if (window != null) {
            note = "已按 window=" + formatWindow(window) + " 聚合实测节拍均值后再拟合";
        } else {
            note = null;
        }
        result.put("note", note);
        result.put("generatedAt", Instant.now().toString());
        return result;
    }

    /* ==================== Apply ==================== */

    public Map<String, Object> apply(SimCalibrationApplyRequest request) {
        if (request == null) {
            throw new BizException(400, "请求体不能为空");
        }
        String scenarioId = requireId(request.getScenarioId(), "scenarioId");
        String stationId = requireId(request.getStationId(), "stationId");
        if (!Boolean.TRUE.equals(request.getApproved())) {
            throw new BizException(400, "必须显式审批通过（approved=true）才能回写仿真参数");
        }
        Map<String, Object> distribution;
        try {
            distribution = ScenarioStations.validateDistribution(request.getDistribution());
        } catch (IllegalArgumentException e) {
            throw new BizException(400, "分布参数不合法: " + e.getMessage());
        }

        Map<String, Object> scenario;
        try {
            scenario = simScenarioClient.getScenario(scenarioId);
        } catch (SimNotFoundException e) {
            throw new BizException(404, "仿真方案不存在: " + scenarioId);
        } catch (SimUnavailableException e) {
            throw new BizException(502, e.getMessage());
        }
        Map<String, Object> station = ScenarioStations.findStation(scenario, stationId);
        if (station == null) {
            throw new BizException(404, "仿真方案 " + scenarioId + " 中不存在工位: " + stationId);
        }
        Map<String, Object> previous = ScenarioStations.cycleTime(station);
        ScenarioStations.setCycleTime(station, distribution);

        Map<String, Object> updated;
        try {
            updated = simScenarioClient.putScenario(scenarioId, scenario);
        } catch (SimNotFoundException e) {
            throw new BizException(404, "仿真方案不存在: " + scenarioId);
        } catch (SimUnavailableException e) {
            throw new BizException(502, e.getMessage());
        }

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("stationId", stationId);
        auditDetail.put("previousDistribution", previous);
        auditDetail.put("distribution", distribution);
        auditDetail.put("approved", true);
        boolean auditRecorded = true;
        try {
            auditService.record(AUDIT_ACTION, "sim_scenario", scenarioId, "SUCCESS", auditDetail);
        } catch (Exception e) {
            auditRecorded = false;
            log.warn("Recording calibration audit failed (scenario={}, station={}): {}",
                    scenarioId, stationId, e.getMessage());
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scenarioId", scenarioId);
        result.put("stationId", stationId);
        result.put("stationName", station.get("name"));
        result.put("previousDistribution", previous);
        result.put("distribution", distribution);
        result.put("approved", true);
        result.put("appliedAt", Instant.now().toString());
        result.put("auditAction", AUDIT_ACTION);
        result.put("auditRecorded", auditRecorded);
        result.put("scenario", ScenarioStations.summary(updated == null ? scenario : updated));
        return result;
    }

    /* ==================== Input parsing ==================== */

    private static String requireId(String raw, String label) {
        if (!StringUtils.hasText(raw)) {
            throw new BizException(400, label + " 不能为空");
        }
        String value = raw.trim();
        if (!ID_PATTERN.matcher(value).matches()) {
            throw new BizException(400, label + " 含非法字符（仅允许字母、数字、下划线、点、冒号与连字符）");
        }
        return value;
    }

    /**
     * Parse ISO-8601 instant / offset datetime / local datetime (UTC) / date-only (UTC).
     * For date-only {@code to}, the whole day is included (next day 00:00 UTC as exclusive end).
     */
    static Instant parseInstant(String raw, String field, boolean endOfDayForDateOnly) {
        if (!StringUtils.hasText(raw)) {
            throw new BizException(400, field + " 不能为空（ISO-8601 时间，例如 2026-12-01T00:00:00Z）");
        }
        String text = raw.trim();
        try {
            if (text.matches("^\\d{13,}$")) {
                return Instant.ofEpochMilli(Long.parseLong(text));
            }
            if (text.matches("^\\d{4}-\\d{2}-\\d{2}$")) {
                LocalDate date = LocalDate.parse(text);
                return endOfDayForDateOnly
                        ? date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()
                        : date.atStartOfDay(ZoneOffset.UTC).toInstant();
            }
            try {
                return OffsetDateTime.parse(text).toInstant();
            } catch (DateTimeParseException ignored) {
                // try next format
            }
            try {
                return Instant.parse(text);
            } catch (DateTimeParseException ignored) {
                // try next format
            }
            return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException | NumberFormatException e) {
            throw new BizException(400, field + " 时间格式非法（需 ISO-8601，例如 2026-12-01T00:00:00Z 或 2026-12-01）: " + raw);
        }
    }

    static Duration parseWindow(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String text = raw.trim().toLowerCase(Locale.ROOT);
        Matcher matcher = WINDOW_PATTERN.matcher(text);
        if (!matcher.matches()) {
            throw new BizException(400, "window 格式非法，示例: 60s / 5m / 1h / 500ms");
        }
        long amount;
        try {
            amount = Long.parseLong(matcher.group(1));
        } catch (NumberFormatException e) {
            throw new BizException(400, "window 数值过大");
        }
        if (amount <= 0 || amount > 1_000_000_000L) {
            throw new BizException(400, "window 必须大于 0 且不超过 7 天");
        }
        long millis = switch (matcher.group(2)) {
            case "ms" -> amount;
            case "s" -> amount * 1_000L;
            case "m" -> amount * 60_000L;
            default -> amount * 3_600_000L;
        };
        if (millis > 7L * 24 * 3_600_000L) {
            throw new BizException(400, "window 不能超过 7 天");
        }
        return Duration.ofMillis(millis);
    }

    static String formatWindow(Duration duration) {
        long millis = duration.toMillis();
        if (millis % 3_600_000L == 0) {
            return (millis / 3_600_000L) + "h";
        }
        if (millis % 60_000L == 0) {
            return (millis / 60_000L) + "m";
        }
        if (millis % 1_000L == 0) {
            return (millis / 1_000L) + "s";
        }
        return millis + "ms";
    }

    /* ==================== Statistics ==================== */

    /** Compute count / mean / sample stdDev / min / max / p50 / p95 on sorted non-negative samples. */
    static Map<String, Object> computeStats(List<Double> sorted) {
        int n = sorted.size();
        double sum = 0;
        for (double value : sorted) {
            sum += value;
        }
        double mean = sum / n;
        double squared = 0;
        for (double value : sorted) {
            double diff = value - mean;
            squared += diff * diff;
        }
        double stdDev = n > 1 ? Math.sqrt(squared / (n - 1)) : 0.0;
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("count", n);
        stats.put("mean", round4(mean));
        stats.put("stdDev", round4(stdDev));
        stats.put("min", round4(sorted.get(0)));
        stats.put("max", round4(sorted.get(n - 1)));
        stats.put("p50", round4(percentile(sorted, 50)));
        stats.put("p95", round4(percentile(sorted, 95)));
        return stats;
    }

    /** Linear-interpolation percentile on a sorted list (same as numpy's default). */
    static double percentile(List<Double> sorted, double percentile) {
        int n = sorted.size();
        if (n == 1) {
            return sorted.get(0);
        }
        double rank = (percentile / 100.0) * (n - 1);
        int low = (int) Math.floor(rank);
        int high = (int) Math.ceil(rank);
        double fraction = rank - low;
        return sorted.get(low) + (sorted.get(high) - sorted.get(low)) * fraction;
    }

    /**
     * Suggest a Scenario v1 cycleTime distribution: {@code empirical} for small samples
     * (&lt; 30), {@code constant} when all samples are equal, otherwise {@code normal}.
     */
    static Map<String, Object> suggestDistribution(List<Double> sorted, Map<String, Object> stats) {
        int n = sorted.size();
        double mean = (Double) stats.get("mean");
        double stdDev = (Double) stats.get("stdDev");
        Map<String, Object> distribution = new LinkedHashMap<>();
        if (n < SMALL_SAMPLE_THRESHOLD) {
            distribution.put("dist", "empirical");
            List<Double> values = new ArrayList<>(n);
            for (double value : sorted) {
                values.add(round4(value));
            }
            distribution.put("samples", values);
            return distribution;
        }
        if (stdDev <= 1e-9) {
            distribution.put("dist", "constant");
            distribution.put("value", mean);
            return distribution;
        }
        distribution.put("dist", "normal");
        distribution.put("mean", mean);
        double roundedStdDev = round4(stdDev);
        distribution.put("stdDev", roundedStdDev > 0 ? roundedStdDev : 0.0001);
        distribution.put("min", round4(sorted.get(0)));
        distribution.put("max", round4(sorted.get(n - 1)));
        return distribution;
    }

    private static Map<String, Object> computeDeviation(Double currentCenter, Double suggestedCenter) {
        if (currentCenter == null || suggestedCenter == null) {
            return null;
        }
        double absolute = suggestedCenter - currentCenter;
        Map<String, Object> deviation = new LinkedHashMap<>();
        deviation.put("metric", "mean");
        deviation.put("current", round4(currentCenter));
        deviation.put("suggested", round4(suggestedCenter));
        deviation.put("absolute", round4(absolute));
        deviation.put("percent", currentCenter == 0 ? null : round4(absolute / Math.abs(currentCenter) * 100.0));
        return deviation;
    }

    static double round4(double value) {
        if (!Double.isFinite(value)) {
            return value;
        }
        double rounded = Math.round(value * 10_000.0) / 10_000.0;
        return rounded == 0.0 ? 0.0 : rounded;
    }
}
