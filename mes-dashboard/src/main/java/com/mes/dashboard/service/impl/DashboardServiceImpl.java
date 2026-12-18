package com.mes.dashboard.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.WriteApiBlocking;
import com.influxdb.client.domain.WritePrecision;
import com.mes.dashboard.dto.OeeQueryDTO;
import com.mes.dashboard.dto.OverviewVO;
import com.mes.dashboard.entity.DeviceStatus;
import com.mes.dashboard.entity.OeeData;
import com.mes.dashboard.entity.ProductionStats;
import com.mes.dashboard.mapper.DeviceStatusMapper;
import com.mes.dashboard.mapper.OeeDataMapper;
import com.mes.dashboard.mapper.ProductionStatsMapper;
import com.mes.dashboard.service.DashboardService;
import com.mes.common.exception.BizException;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * 看板管理服务实现类
 * @author MES
 * @description 看板业务逻辑实现
 */
@Slf4j
@Service
public class DashboardServiceImpl implements DashboardService {

    private final DeviceStatusMapper deviceStatusMapper;
    private final OeeDataMapper oeeDataMapper;
    private final ProductionStatsMapper productionStatsMapper;
    private final StringRedisTemplate redisTemplate;
    private final com.mes.dashboard.service.TelemetryService telemetryService;
    private final ObjectMapper objectMapper;
    private InfluxDBClient influxDBClient;

    @Autowired
    public void setInfluxDBClient(@Autowired(required = false) InfluxDBClient influxDBClient) {
        this.influxDBClient = influxDBClient;
    }

    public DashboardServiceImpl(DeviceStatusMapper deviceStatusMapper, OeeDataMapper oeeDataMapper, 
                                 ProductionStatsMapper productionStatsMapper, StringRedisTemplate redisTemplate,
                                 com.mes.dashboard.service.TelemetryService telemetryService,
                                 ObjectMapper objectMapper) {
        this.deviceStatusMapper = deviceStatusMapper;
        this.oeeDataMapper = oeeDataMapper;
        this.productionStatsMapper = productionStatsMapper;
        this.redisTemplate = redisTemplate;
        this.telemetryService = telemetryService;
        this.objectMapper = objectMapper;
    }

    private static final String CACHE_PREFIX = "dashboard:";
    private static final Duration CACHE_TTL = Duration.ofSeconds(5);

    /**
     * Redis 不可用时只告警一次，避免 WebSocket 广播线程每 5 秒打一条堆栈把日志刷爆。
     */
    private volatile boolean redisDegraded = false;

    /**
     * 获取生产总览数据
     *
     * <p>返回值始终是同一组 Java 类型（{@code long} / {@code List<ProductionStats>}），
     * 与 Redis 缓存命中与否无关，因此序列化后的 JSON 载荷是稳定的。</p>
     *
     * @return 总览数据
     */
    @Override
    public Map<String, Object> getOverview() {
        String cacheKey = CACHE_PREFIX + "overview";
        String cached = readCache(cacheKey);
        if (cached != null) {
            OverviewVO vo = parseOverview(cached);
            if (vo != null) {
                return toMap(vo);
            }
        }

        OverviewVO vo = new OverviewVO();
        LambdaQueryWrapper<DeviceStatus> onlineQuery = new LambdaQueryWrapper<>();
        onlineQuery.eq(DeviceStatus::getStatus, "ONLINE");
        Long onlineCount = deviceStatusMapper.selectCount(onlineQuery);

        LambdaQueryWrapper<DeviceStatus> alarmQuery = new LambdaQueryWrapper<>();
        alarmQuery.eq(DeviceStatus::getStatus, "ALARM");
        Long alarmCount = deviceStatusMapper.selectCount(alarmQuery);

        String today = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        LambdaQueryWrapper<ProductionStats> statsQuery = new LambdaQueryWrapper<>();
        statsQuery.eq(ProductionStats::getStatDate, today);
        List<ProductionStats> statsList = productionStatsMapper.selectList(statsQuery);

        vo.setOnlineDevices(onlineCount == null ? 0L : onlineCount);
        vo.setAlarmCount(alarmCount == null ? 0L : alarmCount);
        vo.setTodayStats(statsList == null ? new ArrayList<>() : statsList);
        vo.setTimestamp(System.currentTimeMillis());

        writeCache(cacheKey, toJson(vo));
        return toMap(vo);
    }

    /** DTO → 稳定的 Map 表示（缓存命中与未命中走同一条路径） */
    private Map<String, Object> toMap(OverviewVO vo) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("onlineDevices", vo.getOnlineDevices());
        map.put("alarmCount", vo.getAlarmCount());
        map.put("todayStats", vo.getTodayStats());
        map.put("timestamp", vo.getTimestamp());
        return map;
    }

    private OverviewVO parseOverview(String json) {
        try {
            return objectMapper.readValue(json, OverviewVO.class);
        } catch (Exception e) {
            log.warn("总览缓存反序列化失败，回源数据库: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Redis 降级读取：Redis 宕机时返回 null 走数据库，与 {@code mes-auth.AuthService} 的降级策略一致。
     */
    private String readCache(String key) {
        try {
            return redisTemplate.opsForValue().get(key);
        } catch (Exception e) {
            logRedisUnavailable("读取", key, e);
            return null;
        }
    }

    private void writeCache(String key, String value) {
        try {
            redisTemplate.opsForValue().set(key, value, CACHE_TTL);
        } catch (Exception e) {
            logRedisUnavailable("写入", key, e);
        }
    }

    private void logRedisUnavailable(String op, String key, Exception e) {
        if (!redisDegraded) {
            redisDegraded = true;
            log.warn("Redis 不可用（{} 缓存 {} 失败），已降级为直查数据库: {}", op, key, e.getMessage());
        } else {
            log.debug("Redis 仍不可用（{} 缓存 {} 失败）: {}", op, key, e.getMessage());
        }
    }

    /**
     * 获取所有设备状态
     * @return 设备状态列表
     */
    @Override
    public List<DeviceStatus> getAllDeviceStatus() {
        LambdaQueryWrapper<DeviceStatus> wrapper = new LambdaQueryWrapper<>();
        wrapper.isNotNull(DeviceStatus::getId);
        return deviceStatusMapper.selectList(wrapper);
    }

    /**
     * 获取今日生产统计
     * @return 今日统计列表
     */
    @Override
    public List<ProductionStats> getTodayStats() {
        String today = LocalDate.now().format(DateTimeFormatter.ISO_LOCAL_DATE);
        LambdaQueryWrapper<ProductionStats> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(ProductionStats::getStatDate, today);
        return productionStatsMapper.selectList(wrapper);
    }

    /**
     * 计算OEE
     * @param dto 查询参数
     * @return OEE数据
     */
    @Override
    public OeeData calculateOee(OeeQueryDTO dto) {
        if (dto == null || dto.getDeviceId() == null) {
            OeeData empty = new OeeData();
            empty.setAvailability(0.0);
            empty.setPerformance(0.0);
            empty.setQuality(0.0);
            empty.setOee(0.0);
            return empty;
        }
        LambdaQueryWrapper<OeeData> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(OeeData::getDeviceId, dto.getDeviceId()).last("LIMIT 1");
        OeeData oeeData = oeeDataMapper.selectOne(wrapper);
        if (oeeData == null) {
            oeeData = new OeeData();
            oeeData.setDeviceId(dto.getDeviceId());
            oeeData.setAvailability(0.0);
            oeeData.setPerformance(0.0);
            oeeData.setQuality(0.0);
            oeeData.setOee(0.0);
            return oeeData;
        }

        if (oeeData.getRunTime() == null || oeeData.getRunTime() == 0
                || oeeData.getTotalProducts() == null || oeeData.getTotalProducts() == 0) {
            oeeData.setAvailability(0.0);
            oeeData.setPerformance(0.0);
            oeeData.setQuality(0.0);
            oeeData.setOee(0.0);
            return oeeData;
        }

        // downtime / goodProducts 在 DDL 中可空，必须先做零值兜底，否则求和与除法都会 NPE
        long runTime = oeeData.getRunTime();
        long downtime = oeeData.getDowntime() == null ? 0L : oeeData.getDowntime();
        int totalProducts = oeeData.getTotalProducts();
        int goodProducts = oeeData.getGoodProducts() == null ? 0 : oeeData.getGoodProducts();

        long totalTime = runTime + downtime;
        if (totalTime <= 0) {
            oeeData.setAvailability(0.0);
            oeeData.setPerformance(0.0);
            oeeData.setQuality(0.0);
            oeeData.setOee(0.0);
            return oeeData;
        }

        double availability = (double) runTime / totalTime;
        // idealCycleTime 缺失时按 0 计性能（避免 NPE），产品数/工时已在上方校验非零
        double cycle = oeeData.getIdealCycleTime() != null ? oeeData.getIdealCycleTime() : 0.0;
        double performance = (cycle * totalProducts) / runTime;
        double quality = (double) goodProducts / totalProducts;

        availability = Math.min(availability, 1.0);
        performance = Math.min(performance, 1.0);
        quality = Math.min(quality, 1.0);

        double oee = availability * performance * quality;

        oeeData.setAvailability(round2(availability));
        oeeData.setPerformance(round2(performance));
        oeeData.setQuality(round2(quality));
        oeeData.setOee(round2(oee));

        return oeeData;
    }

    /**
     * 获取趋势数据
     * @param days 天数
     * @return 趋势数据
     */
    @Override
    public Map<String, Object> getTrendData(int days) {
        Map<String, Object> trend = new HashMap<>();
        LocalDate endDate = LocalDate.now();
        LocalDate startDate = endDate.minusDays(days - 1);

        // 单次 IN 查询取回整个窗口的统计数据（原来按天循环查询，days 天 = days 次 DB 往返）
        List<String> dateKeys = new ArrayList<>(days);
        for (int i = 0; i < days; i++) {
            dateKeys.add(startDate.plusDays(i).format(DateTimeFormatter.ISO_LOCAL_DATE));
        }
        Map<String, List<ProductionStats>> byDate = Collections.emptyMap();
        if (!dateKeys.isEmpty()) {
            byDate = productionStatsMapper.selectList(
                            new LambdaQueryWrapper<ProductionStats>()
                                    .in(ProductionStats::getStatDate, dateKeys))
                    .stream()
                    .filter(s -> s.getStatDate() != null)
                    .collect(Collectors.groupingBy(ProductionStats::getStatDate));

        }

        List<Map<String, Object>> dailyData = new ArrayList<>(dateKeys.size());
        for (String dateStr : dateKeys) {
            Map<String, Object> dayMap = new LinkedHashMap<>();
            dayMap.put("date", dateStr);
            dayMap.put("stats", byDate.getOrDefault(dateStr, Collections.emptyList()));
            dailyData.add(dayMap);
        }

        trend.put("startDate", startDate.format(DateTimeFormatter.ISO_LOCAL_DATE));
        trend.put("endDate", endDate.format(DateTimeFormatter.ISO_LOCAL_DATE));
        trend.put("dailyData", dailyData);
        return trend;
    }

    /**
     * 保存设备数据
     * @param data 设备数据
     */
    @Override
    public void saveDeviceData(DeviceStatus data) {
        LambdaQueryWrapper<DeviceStatus> query = new LambdaQueryWrapper<>();
        query.eq(DeviceStatus::getDeviceCode, data.getDeviceCode());
        DeviceStatus existing = deviceStatusMapper.selectOne(query);
        
        if (existing != null) {
            existing.setTemperature(data.getTemperature());
            existing.setSpeed(data.getSpeed());
            existing.setStatus(data.getStatus());
            existing.setDeviceType(data.getDeviceType());
            existing.setLastHeartbeat(data.getLastHeartbeat());
            deviceStatusMapper.updateById(existing);
        } else {
            deviceStatusMapper.insert(data);
        }

        String realtimeKey = CACHE_PREFIX + "device:" + data.getDeviceCode();
        writeCache(realtimeKey, toJson(data));

        // 遥测写入 InfluxDB（历史趋势数据源）
        telemetryService.writeTelemetry(data);
    }

    @Override
    public void createDevice(DeviceStatus device) {
        device.setDeleted(0);
        if (device.getStatus() == null) {
            device.setStatus("OFFLINE");
        }
        device.setLastHeartbeat(LocalDateTime.now());
        deviceStatusMapper.insert(device);
    }

    @Override
    public void deleteDevice(Long deviceId) {
        deviceStatusMapper.deleteById(deviceId);
    }

    @Override
    public void deleteDeviceByCode(String deviceCode) {
        LambdaQueryWrapper<DeviceStatus> query = new LambdaQueryWrapper<>();
        query.eq(DeviceStatus::getDeviceCode, deviceCode);
        deviceStatusMapper.delete(query);
    }

    @Override
    public void deleteAllDevices() {
        LambdaQueryWrapper<DeviceStatus> wrapper = new LambdaQueryWrapper<>();
        wrapper.isNotNull(DeviceStatus::getId);
        deviceStatusMapper.delete(wrapper);
    }

    @Override
    public void updateDevice(DeviceStatus device) {
        if (device.getDeviceCode() == null) return;
        LambdaQueryWrapper<DeviceStatus> query = new LambdaQueryWrapper<>();
        query.eq(DeviceStatus::getDeviceCode, device.getDeviceCode());
        DeviceStatus existing = deviceStatusMapper.selectOne(query);
        if (existing != null) {
            if (device.getDeviceName() != null) existing.setDeviceName(device.getDeviceName());
            if (device.getDeviceType() != null) existing.setDeviceType(device.getDeviceType());
            if (device.getStatus() != null) existing.setStatus(device.getStatus());
            if (device.getTemperature() != null) existing.setTemperature(device.getTemperature());
            if (device.getSpeed() != null) existing.setSpeed(device.getSpeed());
            existing.setLastHeartbeat(LocalDateTime.now());
            deviceStatusMapper.updateById(existing);
        }
    }

    /**
     * 获取告警设备列表
     * @return 告警设备列表
     */
    @Override
    public List<DeviceStatus> getAlarmDevices() {
        LambdaQueryWrapper<DeviceStatus> query = new LambdaQueryWrapper<>();
        query.in(DeviceStatus::getStatus, "ALARM", "OFFLINE", "MAINTENANCE");
        query.orderByDesc(DeviceStatus::getUpdateTime);
        return deviceStatusMapper.selectList(query);
    }

    @Override
    public void startDevice(Long deviceId) {
        DeviceStatus device = deviceStatusMapper.selectById(deviceId);
        if (device == null) {
            throw new BizException("设备不存在: " + deviceId);
        }
        device.setStatus("ONLINE");
        deviceStatusMapper.updateById(device);

        // 下发指令：Redis 不可用时降级（数据库状态已更新，返回 500 会误导调用方）
        try {
            redisTemplate.opsForValue().set("device:control:" + deviceId, "START", Duration.ofMinutes(5));
        } catch (Exception e) {
            logRedisUnavailable("下发启动指令", "device:control:" + deviceId, e);
        }

        log.info("设备启动成功: deviceId={}, code={}", deviceId, device.getDeviceCode());
    }

    @Override
    public void stopDevice(Long deviceId) {
        DeviceStatus device = deviceStatusMapper.selectById(deviceId);
        if (device == null) {
            throw new BizException("设备不存在: " + deviceId);
        }
        device.setStatus("OFFLINE");
        deviceStatusMapper.updateById(device);

        // 下发指令：Redis 不可用时降级（数据库状态已更新，返回 500 会误导调用方）
        try {
            redisTemplate.opsForValue().set("device:control:" + deviceId, "STOP", Duration.ofMinutes(5));
        } catch (Exception e) {
            logRedisUnavailable("下发停止指令", "device:control:" + deviceId, e);
        }

        log.info("设备停止成功: deviceId={}, code={}", deviceId, device.getDeviceCode());
    }

    @Override
    public Map<String, Object> getProductionReport(String startDate, String endDate, String dimension) {
        Map<String, Object> report = new HashMap<>();

        // 用户输入先解析成 LocalDate：非法格式直接 400，而不是让 LocalDate.parse 抛
        // DateTimeParseException 变成 500（并且 SQL 过滤条件也会退化成全表扫描）
        LocalDate parsedStart = parseDate(startDate, "startDate");
        LocalDate parsedEnd = parseDate(endDate, "endDate");
        if (parsedStart != null && parsedEnd != null) {
            // 限制报表跨度，避免按日循环数千年导致 CPU/内存 DoS
            if (parsedEnd.isBefore(parsedStart)) {
                LocalDate tmp = parsedStart;
                parsedStart = parsedEnd;
                parsedEnd = tmp;
            }
            if (parsedEnd.isAfter(parsedStart.plusDays(366))) {
                parsedEnd = parsedStart.plusDays(366);
            }
        }

        LambdaQueryWrapper<ProductionStats> query = new LambdaQueryWrapper<>();
        if (parsedStart != null) {
            query.ge(ProductionStats::getStatDate, parsedStart.format(DateTimeFormatter.ISO_LOCAL_DATE));
        }
        if (parsedEnd != null) {
            query.le(ProductionStats::getStatDate, parsedEnd.format(DateTimeFormatter.ISO_LOCAL_DATE));
        }
        query.orderByDesc(ProductionStats::getStatDate);

        List<ProductionStats> stats = productionStatsMapper.selectList(query);

        // 维度: day(按日) / workstation(按工位) / workOrder(按工单)
        String dim = dimension != null && !dimension.isEmpty() ? dimension : "day";
        List<Map<String, Object>> dailyData = new ArrayList<>();

        if ("workstation".equals(dim)) {
            Map<Long, List<ProductionStats>> groups = stats.stream()
                    .collect(Collectors.groupingBy(s -> s.getWorkstationId() != null ? s.getWorkstationId() : 0L,
                            TreeMap::new, Collectors.toList()));
            groups.forEach((wsId, list) -> {
                Map<String, Object> row = new HashMap<>();
                row.put("key", wsId);
                row.put("date", "工位-" + wsId);
                row.put("output", sumInt(list, ProductionStats::getCompletedQuantity));
                row.put("qualified", sumInt(list, ProductionStats::getQualifiedQuantity));
                row.put("defective", sumInt(list, ProductionStats::getDefectiveQuantity));
                row.put("oee", round2(avgRate(list, ProductionStats::getOeeRate) * 100));
                row.put("availability", round2(avgRate(list, ProductionStats::getAvailabilityRate) * 100));
                row.put("performance", round2(avgRate(list, ProductionStats::getPerformanceRate) * 100));
                row.put("quality", round2(avgRate(list, ProductionStats::getQualityRate) * 100));
                dailyData.add(row);
            });
        } else if ("workOrder".equals(dim)) {
            Map<Long, List<ProductionStats>> groups = stats.stream()
                    .collect(Collectors.groupingBy(s -> s.getWorkOrderId() != null ? s.getWorkOrderId() : 0L,
                            TreeMap::new, Collectors.toList()));
            groups.forEach((woId, list) -> {
                Map<String, Object> row = new HashMap<>();
                row.put("key", woId);
                row.put("date", "工单-" + woId);
                row.put("output", sumInt(list, ProductionStats::getCompletedQuantity));
                row.put("qualified", sumInt(list, ProductionStats::getQualifiedQuantity));
                row.put("defective", sumInt(list, ProductionStats::getDefectiveQuantity));
                row.put("oee", round2(avgRate(list, ProductionStats::getOeeRate) * 100));
                row.put("availability", round2(avgRate(list, ProductionStats::getAvailabilityRate) * 100));
                row.put("performance", round2(avgRate(list, ProductionStats::getPerformanceRate) * 100));
                row.put("quality", round2(avgRate(list, ProductionStats::getQualityRate) * 100));
                dailyData.add(row);
            });
        } else {
            // 按日聚合，区间内无数据日期补零
            LocalDate start = parsedStart != null ? parsedStart : LocalDate.now().minusDays(6);
            LocalDate end = parsedEnd != null ? parsedEnd : LocalDate.now();
            if (end.isBefore(start)) {
                LocalDate tmp = start;
                start = end;
                end = tmp;
            }
            Map<String, List<ProductionStats>> groups = stats.stream()
                    .collect(Collectors.groupingBy(s -> s.getStatDate() != null ? s.getStatDate() : "", LinkedHashMap::new, Collectors.toList()));
            for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
                String dateStr = d.format(DateTimeFormatter.ISO_LOCAL_DATE);
                List<ProductionStats> list = groups.getOrDefault(dateStr, new ArrayList<>());
                Map<String, Object> row = new HashMap<>();
                row.put("key", dateStr);
                row.put("date", dateStr);
                row.put("output", sumInt(list, ProductionStats::getCompletedQuantity));
                row.put("qualified", sumInt(list, ProductionStats::getQualifiedQuantity));
                row.put("defective", sumInt(list, ProductionStats::getDefectiveQuantity));
                row.put("oee", round2(avgRate(list, ProductionStats::getOeeRate) * 100));
                row.put("availability", round2(avgRate(list, ProductionStats::getAvailabilityRate) * 100));
                row.put("performance", round2(avgRate(list, ProductionStats::getPerformanceRate) * 100));
                row.put("quality", round2(avgRate(list, ProductionStats::getQualityRate) * 100));
                dailyData.add(row);
            }
        }

        int totalOutput = dailyData.stream().mapToInt(r -> (Integer) r.get("output")).sum();
        int totalQualified = dailyData.stream().mapToInt(r -> (Integer) r.get("qualified")).sum();
        int totalDefective = dailyData.stream().mapToInt(r -> (Integer) r.get("defective")).sum();
        double avgOee = dailyData.stream().filter(r -> ((Double) r.get("oee")) != 0).mapToDouble(r -> (Double) r.get("oee")).average().orElse(0.0);

        report.put("dimension", dim);
        report.put("totalOutput", totalOutput);
        report.put("totalQualified", totalQualified);
        report.put("totalDefective", totalDefective);
        // 始终返回 double：原来这条分支是 Integer 0、另一分支是 Double，同一字段类型抖动
        report.put("qualifyRate", totalOutput > 0 ? round2((double) totalQualified / totalOutput * 100) : 0.0);
        report.put("avgOee", round2(avgOee));
        report.put("avgAvailability", round2(dailyData.stream().filter(r -> ((Double) r.get("availability")) != 0).mapToDouble(r -> (Double) r.get("availability")).average().orElse(0.0)));
        report.put("avgPerformance", round2(dailyData.stream().filter(r -> ((Double) r.get("performance")) != 0).mapToDouble(r -> (Double) r.get("performance")).average().orElse(0.0)));
        report.put("avgQuality", round2(dailyData.stream().filter(r -> ((Double) r.get("quality")) != 0).mapToDouble(r -> (Double) r.get("quality")).average().orElse(0.0)));
        report.put("dailyData", dailyData);
        report.put("totalDays", dailyData.size());

        return report;
    }

    private int sumInt(List<ProductionStats> list, java.util.function.Function<ProductionStats, Integer> getter) {
        return list.stream().mapToInt(s -> getter.apply(s) != null ? getter.apply(s) : 0).sum();
    }

    /**
     * 解析用户传入的 yyyy-MM-dd 日期；空串视为未传，非法格式抛 400 业务异常。
     */
    private LocalDate parseDate(String raw, String paramName) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim(), DateTimeFormatter.ISO_LOCAL_DATE);
        } catch (Exception e) {
            throw new BizException(400, paramName + " 日期格式非法，应为 yyyy-MM-dd: " + raw);
        }
    }

    private double avgRate(List<ProductionStats> list, java.util.function.Function<ProductionStats, Double> getter) {
        return list.stream().filter(s -> getter.apply(s) != null).mapToDouble(getter::apply).average().orElse(0.0);
    }

    @Override
    public Map<String, Object> getDeviceHistory(String deviceCode, int hours, int interval) {
        return telemetryService.getDeviceHistory(deviceCode, hours, interval);
    }

    private double round2(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            log.error("JSON serialization failed", e);
            return "{}";
        }
    }
}
