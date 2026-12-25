package com.mes.dashboard.dispatch;

import com.mes.common.exception.BizException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Deterministic Scenario v1 → device command mapping.
 *
 * <h3>Device id resolution (per station)</h3>
 * <ol>
 *   <li>first station tag of the form {@code device:<id>} (case-insensitive prefix), else</li>
 *   <li>{@code scenario.metadata.deviceId} when present and textual, else</li>
 *   <li>the scenario id (also the fallback default passed by the service), else {@code line-mes-01}.</li>
 * </ol>
 *
 * <h3>Per-station register block (Modbus holding registers, UInt16)</h3>
 * Stations are visited in scenario order (zones → lines → stations) and station index {@code i}
 * (0-based) owns a 20-register block starting at {@code 40001 + 20*i}:
 * <pre>
 *   address                parameter            value
 *   holding:(40001+20i)    cycleTimeMeanSec     floor(mean(cycleTime) * 10)       (unit 0.1 s, clamped 0..65535)
 *   holding:(40002+20i)    setupSec             floor(process.setup)              (seconds, default 0, clamped)
 *   holding:(40003+20i)    scrapRateBp          round(process.scrapRate * 10000)  (basis points, default 0, clamped 0..10000)
 *   holding:(40011+20i)    orderQty             sum(order.qty) of orders whose product route visits the station
 * </pre>
 * So the first station ({@code i = 0}) writes {@code holding:40001} = cycle time and
 * {@code holding:40011} = order quantity. Up to 499 stations fit into the 4xxxx holding range.
 *
 * <h3>Cycle time mean by distribution</h3>
 * constant = value; uniform = (min+max)/2; triangular = (min+mode+max)/3; normal = mean;
 * lognormal = exp(mu + sigma²/2); exponential = mean; empirical = average of samples.
 */
@Component
public class DispatchScenarioCommandGenerator {

    public static final String DEFAULT_DEVICE_ID = "line-mes-01";
    public static final int BASE_ADDRESS = 40001;
    public static final int STATION_STRIDE = 20;
    public static final int MAX_STATIONS = 499;
    public static final String DEFAULT_DATA_TYPE = "UInt16";

    public List<DispatchCommandPlan> generate(Map<String, Object> scenario, String defaultDeviceId) {
        if (scenario == null) {
            throw new BizException(400, "scenario document is required (Scenario v1 JSON)");
        }
        Object zonesRaw = scenario.get("zones");
        if (!(zonesRaw instanceof List<?> zones) || zones.isEmpty()) {
            throw new BizException(400, "scenario.zones must contain at least one zone with stations");
        }

        String fallbackDevice = resolveFallbackDevice(scenario, defaultDeviceId);
        Map<String, List<String>> productRoutes = readProductRoutes(scenario.get("products"));
        List<Map<String, Object>> orders = readOrders(scenario.get("orders"));

        List<DispatchCommandPlan> plans = new ArrayList<>();
        int stationIndex = 0;

        for (Object zoneObj : zones) {
            Map<String, Object> zone = asMap(zoneObj);
            if (zone == null) {
                continue;
            }
            for (Object lineObj : asList(zone.get("lines"))) {
                Map<String, Object> line = asMap(lineObj);
                if (line == null) {
                    continue;
                }
                for (Object stationObj : asList(line.get("stations"))) {
                    Map<String, Object> station = asMap(stationObj);
                    if (station == null) {
                        continue;
                    }
                    if (stationIndex >= MAX_STATIONS) {
                        throw new BizException(400, "Too many stations in scenario (max " + MAX_STATIONS + " supported)");
                    }
                    String stationId = text(station.get("id"));
                    if (stationId == null) {
                        stationId = "station-" + (stationIndex + 1);
                    }
                    String deviceId = resolveStationDevice(station, fallbackDevice);
                    Map<String, Object> process = asMap(station.get("process"));
                    if (process == null) {
                        throw new BizException(400, "Station '" + stationId + "' is missing process");
                    }

                    double meanCycleSeconds = meanCycleTime(process.get("cycleTime"), stationId);
                    long cycleTenths = clamp(Math.floor(meanCycleSeconds * 10.0), 0, 65535);
                    long setupSeconds = clamp(Math.floor(numberOrDefault(process.get("setup"), 0.0)), 0, 65535);
                    long scrapBps = clamp(Math.round(numberOrDefault(process.get("scrapRate"), 0.0) * 10000.0), 0, 10000);
                    long orderQty = clamp(sumOrderQtyForStation(stationId, productRoutes, orders), 0, 65535);

                    int base = BASE_ADDRESS + stationIndex * STATION_STRIDE;
                    plans.add(plan(deviceId, base, cycleTenths, "cycleTimeMeanSec", stationId));
                    plans.add(plan(deviceId, base + 1, setupSeconds, "setupSec", stationId));
                    plans.add(plan(deviceId, base + 2, scrapBps, "scrapRateBp", stationId));
                    plans.add(plan(deviceId, base + 10, orderQty, "orderQty", stationId));
                    stationIndex++;
                }
            }
        }

        if (plans.isEmpty()) {
            throw new BizException(400, "scenario contains no stations");
        }
        return plans;
    }

    private DispatchCommandPlan plan(String deviceId, int register, long value, String parameter, String stationId) {
        return new DispatchCommandPlan(
                deviceId,
                "holding:" + register,
                DEFAULT_DATA_TYPE,
                Long.toString(value),
                parameter,
                stationId);
    }

    /**
     * Mean of a Scenario v1 cycle time distribution in seconds.
     */
    public double meanCycleTime(Object cycleTimeRaw, String stationId) {
        Map<String, Object> dist = asMap(cycleTimeRaw);
        if (dist == null) {
            throw new BizException(400, "Station '" + stationId + "' is missing process.cycleTime");
        }
        String kind = text(dist.get("dist"));
        if (kind == null) {
            throw new BizException(400, "Station '" + stationId + "' cycleTime.dist is required");
        }
        String ctx = "station '" + stationId + "' cycleTime";
        return switch (kind.toLowerCase(Locale.ROOT)) {
            case "constant" -> requireNumber(dist, "value", ctx);
            case "uniform" -> (requireNumber(dist, "min", ctx) + requireNumber(dist, "max", ctx)) / 2.0;
            case "triangular" -> (requireNumber(dist, "min", ctx)
                    + requireNumber(dist, "mode", ctx)
                    + requireNumber(dist, "max", ctx)) / 3.0;
            case "normal" -> requireNumber(dist, "mean", ctx);
            case "lognormal" -> {
                double mu = requireNumber(dist, "mu", ctx);
                double sigma = requireNumber(dist, "sigma", ctx);
                yield Math.exp(mu + (sigma * sigma) / 2.0);
            }
            case "exponential" -> requireNumber(dist, "mean", ctx);
            case "empirical" -> {
                List<?> samples = asList(dist.get("samples"));
                if (samples.isEmpty()) {
                    throw new BizException(400, ctx + ": empirical samples must not be empty");
                }
                double sum = 0;
                for (Object sample : samples) {
                    Double value = toNumber(sample);
                    if (value == null) {
                        throw new BizException(400, ctx + ": empirical samples must be numbers");
                    }
                    sum += value;
                }
                yield sum / samples.size();
            }
            default -> throw new BizException(400, "Unsupported cycle time distribution '" + kind + "' (" + ctx + ")");
        };
    }

    /** Rollback value used when no previous value was captured: numeric zero for every supported type. */
    public static String defaultValueFor(String dataType) {
        return "0";
    }

    private String resolveFallbackDevice(Map<String, Object> scenario, String defaultDeviceId) {
        Map<String, Object> metadata = asMap(scenario.get("metadata"));
        if (metadata != null) {
            String metaDevice = text(metadata.get("deviceId"));
            if (metaDevice != null) {
                return metaDevice;
            }
        }
        String candidate = text(scenario.get("scenarioId"));
        if (candidate == null) {
            candidate = text(defaultDeviceId);
        }
        return candidate == null ? DEFAULT_DEVICE_ID : candidate;
    }

    private String resolveStationDevice(Map<String, Object> station, String fallbackDevice) {
        for (Object tagObj : asList(station.get("tags"))) {
            String tag = text(tagObj);
            if (tag != null && tag.toLowerCase(Locale.ROOT).startsWith("device:")) {
                String device = tag.substring("device:".length()).trim();
                if (!device.isEmpty()) {
                    return device;
                }
            }
        }
        return fallbackDevice;
    }

    private Map<String, List<String>> readProductRoutes(Object productsRaw) {
        Map<String, List<String>> routes = new LinkedHashMap<>();
        for (Object productObj : asList(productsRaw)) {
            Map<String, Object> product = asMap(productObj);
            if (product == null) {
                continue;
            }
            String productId = text(product.get("id"));
            if (productId == null) {
                continue;
            }
            List<String> route = new ArrayList<>();
            for (Object stationRef : asList(product.get("route"))) {
                String stationId = text(stationRef);
                if (stationId != null) {
                    route.add(stationId);
                }
            }
            routes.put(productId, route);
        }
        return routes;
    }

    private List<Map<String, Object>> readOrders(Object ordersRaw) {
        List<Map<String, Object>> orders = new ArrayList<>();
        for (Object orderObj : asList(ordersRaw)) {
            Map<String, Object> order = asMap(orderObj);
            if (order != null) {
                orders.add(order);
            }
        }
        return orders;
    }

    private long sumOrderQtyForStation(String stationId, Map<String, List<String>> productRoutes,
                                       List<Map<String, Object>> orders) {
        long total = 0;
        for (Map<String, Object> order : orders) {
            String productId = text(order.get("productId"));
            if (productId == null) {
                continue;
            }
            List<String> route = productRoutes.get(productId);
            if (route == null || !route.contains(stationId)) {
                continue;
            }
            Double qty = toNumber(order.get("qty"));
            if (qty != null && qty > 0) {
                total += Math.round(qty);
            }
        }
        return total;
    }

    private static double requireNumber(Map<String, Object> map, String key, String context) {
        Double value = toNumber(map.get(key));
        if (value == null || value.isNaN() || value.isInfinite()) {
            throw new BizException(400, context + ": '" + key + "' must be a number");
        }
        return value;
    }

    private static double numberOrDefault(Object raw, double fallback) {
        Double value = toNumber(raw);
        return value == null || value.isNaN() || value.isInfinite() ? fallback : value;
    }

    private static Double toNumber(Object raw) {
        if (raw instanceof Number number) {
            return number.doubleValue();
        }
        if (raw instanceof String str && !str.isBlank()) {
            try {
                return Double.parseDouble(str.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static long clamp(double value, long min, long max) {
        long rounded = (long) value;
        return Math.max(min, Math.min(max, rounded));
    }

    private static String text(Object raw) {
        if (raw instanceof String str) {
            String trimmed = str.trim();
            return trimmed.isEmpty() ? null : trimmed;
        }
        if (raw instanceof Number number) {
            return number.toString();
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object raw) {
        return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : null;
    }

    private static List<?> asList(Object raw) {
        return raw instanceof List<?> list ? list : List.of();
    }
}
