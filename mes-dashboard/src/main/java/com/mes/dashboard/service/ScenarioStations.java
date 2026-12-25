package com.mes.dashboard.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Helpers for navigating Scenario v1 documents (zones → lines → stations) and validating
 * {@code process.cycleTime} distributions against the scenario contract.
 */
public final class ScenarioStations {

    private static final Map<String, Set<String>> DISTRIBUTION_KEYS = Map.of(
            "constant", Set.of("dist", "value"),
            "uniform", Set.of("dist", "min", "max"),
            "triangular", Set.of("dist", "min", "mode", "max"),
            "normal", Set.of("dist", "mean", "stdDev", "min", "max"),
            "lognormal", Set.of("dist", "mu", "sigma"),
            "exponential", Set.of("dist", "mean"),
            "empirical", Set.of("dist", "samples"));

    private ScenarioStations() {
    }

    /** Find a station map by id, or {@code null} when scenario/stations/id are missing. */
    public static Map<String, Object> findStation(Map<String, Object> scenario, String stationId) {
        if (scenario == null || stationId == null || stationId.isBlank()) {
            return null;
        }
        for (Map<String, Object> station : listStations(scenario)) {
            if (stationId.equals(String.valueOf(station.get("id")))) {
                return station;
            }
        }
        return null;
    }

    /** Flatten all stations across zones and lines. */
    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> listStations(Map<String, Object> scenario) {
        List<Map<String, Object>> stations = new ArrayList<>();
        if (scenario == null) {
            return stations;
        }
        for (Map<String, Object> zone : asMapList(scenario.get("zones"))) {
            for (Map<String, Object> line : asMapList(zone.get("lines"))) {
                for (Object station : asMapList(line.get("stations"))) {
                    stations.add((Map<String, Object>) station);
                }
            }
        }
        return stations;
    }

    /** Current {@code process.cycleTime} distribution of a station, or {@code null}. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> cycleTime(Map<String, Object> station) {
        if (station == null) {
            return null;
        }
        Object process = station.get("process");
        if (!(process instanceof Map<?, ?> processMap)) {
            return null;
        }
        Object cycleTime = ((Map<String, Object>) processMap).get("cycleTime");
        return cycleTime instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }

    /** Replace {@code process.cycleTime} on the station map in place. */
    @SuppressWarnings("unchecked")
    public static void setCycleTime(Map<String, Object> station, Map<String, Object> distribution) {
        if (station == null) {
            throw new IllegalArgumentException("station 不能为空");
        }
        Object process = station.get("process");
        Map<String, Object> processMap;
        if (process instanceof Map<?, ?> existing) {
            processMap = (Map<String, Object>) existing;
        } else {
            processMap = new LinkedHashMap<>();
            station.put("process", processMap);
        }
        processMap.put("cycleTime", distribution);
    }

    /** Compact scenario summary for API responses. */
    public static Map<String, Object> summary(Map<String, Object> scenario) {
        Map<String, Object> summary = new LinkedHashMap<>();
        if (scenario == null) {
            return summary;
        }
        Object scenarioId = scenario.get("scenarioId") != null ? scenario.get("scenarioId") : scenario.get("scenario_id");
        summary.put("scenarioId", scenarioId == null ? null : String.valueOf(scenarioId));
        summary.put("name", scenario.get("name"));
        summary.put("schemaVersion", scenario.get("schemaVersion") != null ? scenario.get("schemaVersion") : scenario.get("schema_version"));
        int stationCount = 0;
        int lineCount = 0;
        for (Map<String, Object> zone : asMapList(scenario.get("zones"))) {
            List<Map<String, Object>> lines = asMapList(zone.get("lines"));
            lineCount += lines.size();
            for (Map<String, Object> line : lines) {
                stationCount += asMapList(line.get("stations")).size();
            }
        }
        summary.put("stationCount", stationCount);
        summary.put("lineCount", lineCount);
        summary.put("productCount", asList(scenario.get("products")).size());
        summary.put("orderCount", asList(scenario.get("orders")).size());
        return summary;
    }

    /**
     * Validate a Scenario v1 {@code cycleTime} distribution and return a clean copy
     * containing only the fields allowed for that distribution type.
     *
     * @throws IllegalArgumentException with a user-facing message when invalid
     */
    public static Map<String, Object> validateDistribution(Map<String, Object> raw) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException("distribution 不能为空");
        }
        Object distRaw = raw.get("dist");
        if (!(distRaw instanceof String distText) || distText.isBlank()) {
            throw new IllegalArgumentException("distribution.dist 不能为空");
        }
        String dist = distText.trim().toLowerCase(Locale.ROOT);
        Set<String> allowed = DISTRIBUTION_KEYS.get(dist);
        if (allowed == null) {
            throw new IllegalArgumentException("不支持的分布类型: " + distRaw
                    + "（支持 constant / uniform / triangular / normal / lognormal / exponential / empirical）");
        }
        for (String key : raw.keySet()) {
            if (!allowed.contains(key)) {
                throw new IllegalArgumentException(dist + " 分布不支持字段: " + key);
            }
        }
        LinkedHashMap<String, Object> out = new LinkedHashMap<>();
        out.put("dist", dist);
        switch (dist) {
            case "constant" -> out.put("value", requireNonNegative(raw, "value"));
            case "uniform" -> {
                double min = requireNonNegative(raw, "min");
                double max = requireNonNegative(raw, "max");
                if (min > max) {
                    throw new IllegalArgumentException("uniform 分布需要 min <= max");
                }
                out.put("min", min);
                out.put("max", max);
            }
            case "triangular" -> {
                double min = requireNonNegative(raw, "min");
                double mode = requireNonNegative(raw, "mode");
                double max = requireNonNegative(raw, "max");
                if (min > mode || mode > max) {
                    throw new IllegalArgumentException("triangular 分布需要 min <= mode <= max");
                }
                out.put("min", min);
                out.put("mode", mode);
                out.put("max", max);
            }
            case "normal" -> {
                double mean = requireNonNegative(raw, "mean");
                double stdDev = requireFinite(raw, "stdDev");
                if (stdDev <= 0) {
                    throw new IllegalArgumentException("normal 分布需要 stdDev > 0");
                }
                Double min = raw.containsKey("min") && raw.get("min") != null ? requireNonNegative(raw, "min") : null;
                Double max = raw.containsKey("max") && raw.get("max") != null ? requireNonNegative(raw, "max") : null;
                if (min != null && max != null && min > max) {
                    throw new IllegalArgumentException("normal 分布需要 min <= max");
                }
                out.put("mean", mean);
                out.put("stdDev", stdDev);
                if (min != null) {
                    out.put("min", min);
                }
                if (max != null) {
                    out.put("max", max);
                }
            }
            case "lognormal" -> {
                double mu = requireFinite(raw, "mu");
                double sigma = requireFinite(raw, "sigma");
                if (sigma <= 0) {
                    throw new IllegalArgumentException("lognormal 分布需要 sigma > 0");
                }
                out.put("mu", mu);
                out.put("sigma", sigma);
            }
            case "exponential" -> {
                double mean = requireFinite(raw, "mean");
                if (mean <= 0) {
                    throw new IllegalArgumentException("exponential 分布需要 mean > 0");
                }
                out.put("mean", mean);
            }
            case "empirical" -> {
                Object samplesRaw = raw.get("samples");
                if (!(samplesRaw instanceof List<?> list) || list.isEmpty()) {
                    throw new IllegalArgumentException("empirical 分布需要非空的 samples 数组");
                }
                if (list.size() > 100_000) {
                    throw new IllegalArgumentException("empirical 分布的 samples 数量不能超过 100000");
                }
                List<Double> samples = new ArrayList<>(list.size());
                for (Object item : list) {
                    Double value = TwinPointMappingEngine.tryDouble(item);
                    if (value == null || !Double.isFinite(value) || value < 0) {
                        throw new IllegalArgumentException("empirical 分布的 samples 必须是非负数值");
                    }
                    samples.add(value);
                }
                out.put("samples", samples);
            }
            default -> throw new IllegalArgumentException("不支持的分布类型: " + dist);
        }
        return out;
    }

    /** Extract the distribution's central tendency (mean / value / midpoint) for deviation display. */
    public static Double centerOf(Map<String, Object> distribution) {
        if (distribution == null) {
            return null;
        }
        Object dist = distribution.get("dist");
        String type = dist == null ? "" : String.valueOf(dist).trim().toLowerCase(Locale.ROOT);
        switch (type) {
            case "normal": {
                return TwinPointMappingEngine.tryDouble(distribution.get("mean"));
            }
            case "constant": {
                return TwinPointMappingEngine.tryDouble(distribution.get("value"));
            }
            case "exponential": {
                return TwinPointMappingEngine.tryDouble(distribution.get("mean"));
            }
            case "uniform":
            case "triangular": {
                Double min = TwinPointMappingEngine.tryDouble(distribution.get("min"));
                Double max = TwinPointMappingEngine.tryDouble(distribution.get("max"));
                return min != null && max != null ? (min + max) / 2.0 : null;
            }
            case "lognormal": {
                Double mu = TwinPointMappingEngine.tryDouble(distribution.get("mu"));
                Double sigma = TwinPointMappingEngine.tryDouble(distribution.get("sigma"));
                return mu != null && sigma != null ? Math.exp(mu + sigma * sigma / 2.0) : null;
            }
            case "empirical": {
                Object samples = distribution.get("samples");
                if (!(samples instanceof List<?> list) || list.isEmpty()) {
                    return null;
                }
                double sum = 0;
                int count = 0;
                for (Object item : list) {
                    Double value = TwinPointMappingEngine.tryDouble(item);
                    if (value != null) {
                        sum += value;
                        count++;
                    }
                }
                return count == 0 ? null : sum / count;
            }
            default: {
                return TwinPointMappingEngine.tryDouble(distribution.get("mean"));
            }
        }
    }

    private static double requireNonNegative(Map<String, Object> raw, String key) {
        double value = requireFinite(raw, key);
        if (value < 0) {
            throw new IllegalArgumentException("字段 " + key + " 必须 >= 0");
        }
        return value;
    }

    private static double requireFinite(Map<String, Object> raw, String key) {
        Object value = raw.get(key);
        if (value == null) {
            throw new IllegalArgumentException("缺少必填数值字段: " + key);
        }
        Double parsed = TwinPointMappingEngine.tryDouble(value);
        if (parsed == null || !Double.isFinite(parsed)) {
            throw new IllegalArgumentException("字段 " + key + " 必须是有限数值");
        }
        return parsed;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> asMapList(Object value) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    result.add((Map<String, Object>) map);
                }
            }
        }
        return result;
    }

    private static List<?> asList(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }
}
