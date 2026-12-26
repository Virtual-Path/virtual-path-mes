package com.mes.dashboard.service.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.WriteApiBlocking;
import com.influxdb.client.domain.WritePrecision;
import com.mes.dashboard.dto.OeeQueryDTO;
import com.mes.dashboard.dto.OeeDailyAverage;
import com.mes.dashboard.dto.OverviewVO;
import com.mes.dashboard.dto.WorkReportStatRow;
import com.mes.dashboard.entity.DeviceStatus;
import com.mes.dashboard.entity.OeeData;
import com.mes.dashboard.entity.ProductionStats;
import com.mes.dashboard.mapper.DeviceStatusMapper;
import com.mes.dashboard.mapper.OeeDataMapper;
import com.mes.dashboard.mapper.ProductionStatsMapper;
import com.mes.dashboard.mapper.WorkReportStatsMapper;
import com.mes.dashboard.service.DashboardService;
import com.mes.dashboard.util.DeviceCodeValidator;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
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
    private final WorkReportStatsMapper workReportStatsMapper;
    private final StringRedisTemplate redisTemplate;
    private final com.mes.dashboard.service.TelemetryService telemetryService;
    private final ObjectMapper objectMapper;
    private InfluxDBClient influxDBClient;

    @Autowired
    public void setInfluxDBClient(@Autowired(required = false) InfluxDBClient influxDBClient) {
        this.influxDBClient = influxDBClient;
    }

    public DashboardServiceImpl(DeviceStatusMapper deviceStatusMapper, OeeDataMapper oeeDataMapper, 
                                 ProductionStatsMapper productionStatsMapper,
                                 WorkReportStatsMapper workReportStatsMapper,
                                 StringRedisTemplate redisTemplate,
                                 com.mes.dashboard.service.TelemetryService telemetryService,
                                 ObjectMapper objectMapper) {
        this.deviceStatusMapper = deviceStatusMapper;
        this.oeeDataMapper = oeeDataMapper;
        this.productionStatsMapper = productionStatsMapper;
        this.workReportStatsMapper = workReportStatsMapper;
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
            if (data.getDeviceName() != null && !data.getDeviceName().trim().isEmpty()) {
                existing.setDeviceName(data.getDeviceName().trim());
            }
            if (data.getDeviceType() != null && !data.getDeviceType().trim().isEmpty()) {
                existing.setDeviceType(data.getDeviceType().trim());
            }
            if (data.getProtocol() != null && !data.getProtocol().trim().isEmpty()) {
                existing.setProtocol(normalizeDeviceProtocol(data.getProtocol()));
            }
            existing.setLastHeartbeat(data.getLastHeartbeat());
            deviceStatusMapper.updateById(existing);
        } else {
            if (data.getProtocol() == null || data.getProtocol().trim().isEmpty()) {
                data.setProtocol("HTTP");
            } else {
                data.setProtocol(normalizeDeviceProtocol(data.getProtocol()));
            }
            deviceStatusMapper.insert(data);
        }

        String realtimeKey = CACHE_PREFIX + "device:" + data.getDeviceCode();
        writeCache(realtimeKey, toJson(data));

        // 遥测写入 InfluxDB（历史趋势数据源）
        telemetryService.writeTelemetry(data);
    }

    private static final Set<String> DEVICE_STATUSES = Set.of("ONLINE", "OFFLINE", "ALARM", "MAINTENANCE");

    @Override
    public DeviceStatus createDevice(DeviceStatus device) {
        if (device == null) {
            throw new BizException(400, "设备信息不能为空");
        }
        String code = normalizeDeviceCode(device.getDeviceCode());
        requireValidDeviceCode(code);
        Long duplicate = deviceStatusMapper.selectCount(new LambdaQueryWrapper<DeviceStatus>()
                .eq(DeviceStatus::getDeviceCode, code)
                .eq(DeviceStatus::getDeleted, 0));
        if (duplicate != null && duplicate > 0) {
            throw new BizException(400, "设备编码已存在: " + code);
        }
        String name = validateDeviceName(device.getDeviceName());
        String type = normalizeOptionalText(device.getDeviceType(), 50, "设备类型");
        String protocol = normalizeDeviceProtocol(device.getProtocol());
        String status = normalizeDeviceStatus(device.getStatus(), "OFFLINE");
        validateDeviceMetrics(device);

        device.setId(null);
        device.setDeviceCode(code);
        device.setDeviceName(name);
        device.setDeviceType(type);
        device.setProtocol(protocol);
        device.setStatus(status);
        device.setDeleted(0);
        if (device.getLastHeartbeat() == null) {
            device.setLastHeartbeat(LocalDateTime.now());
        }
        deviceStatusMapper.insert(device);
        return device;
    }

    @Override
    public void deleteDevice(Long deviceId) {
        deviceStatusMapper.deleteById(deviceId);
    }

    @Override
    public void deleteDeviceByCode(String deviceCode) {
        String code = normalizeDeviceCode(deviceCode);
        if (code == null) {
            throw new BizException(400, "设备编码不能为空");
        }
        LambdaQueryWrapper<DeviceStatus> query = new LambdaQueryWrapper<>();
        query.eq(DeviceStatus::getDeviceCode, code);
        deviceStatusMapper.delete(query);
    }

    @Override
    public void deleteAllDevices() {
        LambdaQueryWrapper<DeviceStatus> wrapper = new LambdaQueryWrapper<>();
        wrapper.isNotNull(DeviceStatus::getId);
        deviceStatusMapper.delete(wrapper);
    }

    @Override
    public DeviceStatus updateDevice(DeviceStatus device) {
        if (device == null) {
            throw new BizException(400, "设备信息不能为空");
        }
        DeviceStatus existing;
        if (device.getId() != null) {
            existing = deviceStatusMapper.selectById(device.getId());
        } else {
            String code = normalizeDeviceCode(device.getDeviceCode());
            if (code == null) {
                throw new BizException(400, "设备ID或设备编码不能为空");
            }
            existing = deviceStatusMapper.selectOne(new LambdaQueryWrapper<DeviceStatus>()
                    .eq(DeviceStatus::getDeviceCode, code)
                    .eq(DeviceStatus::getDeleted, 0)
                    .last("LIMIT 1"));
        }
        if (existing == null) {
            throw new BizException(404, "设备不存在");
        }
        if (device.getDeviceCode() != null && !device.getDeviceCode().trim().isEmpty()) {
            String newCode = normalizeDeviceCode(device.getDeviceCode());
            requireValidDeviceCode(newCode);
            if (!newCode.equals(existing.getDeviceCode())) {
                throw new BizException(400, "设备编码不可修改");
            }
        }
        if (device.getDeviceName() != null) {
            existing.setDeviceName(validateDeviceName(device.getDeviceName()));
        }
        if (device.getDeviceType() != null) {
            existing.setDeviceType(normalizeOptionalText(device.getDeviceType(), 50, "设备类型"));
        }
        if (device.getProtocol() != null) {
            existing.setProtocol(normalizeDeviceProtocol(device.getProtocol()));
        }
        if (device.getStatus() != null) {
            existing.setStatus(normalizeDeviceStatus(device.getStatus(), existing.getStatus()));
        }
        validateDeviceMetrics(device);
        if (device.getTemperature() != null) {
            existing.setTemperature(device.getTemperature());
        }
        if (device.getSpeed() != null) {
            existing.setSpeed(device.getSpeed());
        }
        // 带 id 的表单更新视为完整主数据编辑，允许清空工位 / 生产线归属；
        // 模拟器仅按 deviceCode 做局部更新时不触碰归属字段。
        if (device.getId() != null) {
            existing.setWorkstationId(device.getWorkstationId());
            existing.setProductionLineId(device.getProductionLineId());
        } else {
            if (device.getWorkstationId() != null) {
                existing.setWorkstationId(device.getWorkstationId());
            }
            if (device.getProductionLineId() != null) {
                existing.setProductionLineId(device.getProductionLineId());
            }
        }
        deviceStatusMapper.updateById(existing);
        return existing;
    }

    private String normalizeDeviceCode(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private void requireValidDeviceCode(String code) {
        if (code == null) {
            throw new BizException(400, "设备编码不能为空");
        }
        if (code.length() > 50) {
            throw new BizException(400, "设备编码长度不能超过50个字符");
        }
        DeviceCodeValidator.requireValid(code);
    }

    private String validateDeviceName(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new BizException(400, "设备名称不能为空");
        }
        String name = raw.trim();
        if (name.length() > 100) {
            throw new BizException(400, "设备名称长度不能超过100个字符");
        }
        return name;
    }

    private String normalizeOptionalText(String raw, int maxLength, String label) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLength) {
            throw new BizException(400, label + "长度不能超过" + maxLength + "个字符");
        }
        return trimmed;
    }

    private String normalizeDeviceProtocol(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        String normalized = trimmed.toUpperCase(Locale.ROOT)
                .replace('-', '_')
                .replace(' ', '_');
        normalized = switch (normalized) {
            case "MODBUS", "MODBUSTCP", "MODBUS_TCP" -> "MODBUS_TCP";
            case "OPCUA", "OPC_UA" -> "OPC_UA";
            case "SECSGEM", "SECS", "HSMS", "SECS_GEM" -> "SECS_GEM";
            case "TELEMETRY" -> "MQTT";
            default -> normalized;
        };
        if (!normalized.matches("^[A-Z0-9_]{1,32}$")) {
            throw new BizException(400, "设备协议无效: " + raw);
        }
        return normalized;
    }

    private String normalizeDeviceStatus(String raw, String defaultValue) {
        if (raw == null || raw.trim().isEmpty()) {
            return defaultValue;
        }
        String status = raw.trim().toUpperCase(java.util.Locale.ROOT);
        if (!DEVICE_STATUSES.contains(status)) {
            throw new BizException(400, "设备状态无效: " + raw);
        }
        return status;
    }

    private void validateDeviceMetrics(DeviceStatus device) {
        if (device.getTemperature() != null
                && (!Double.isFinite(device.getTemperature()) || device.getTemperature() < -100 || device.getTemperature() > 500)) {
            throw new BizException(400, "设备温度超出合理范围 (-100 ~ 500°C)");
        }
        if (device.getSpeed() != null
                && (!Double.isFinite(device.getSpeed()) || device.getSpeed() < 0 || device.getSpeed() > 100000)) {
            throw new BizException(400, "设备转速超出合理范围 (0 ~ 100000 rpm)");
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
        Map<String, Object> report = new LinkedHashMap<>();

        // 先解析并规范化日期范围：非法格式返回 400，跨度最多 366 天
        LocalDate parsedStart = parseDate(startDate, "startDate");
        LocalDate parsedEnd = parseDate(endDate, "endDate");
        if (parsedStart == null && parsedEnd == null) {
            parsedEnd = LocalDate.now();
            parsedStart = parsedEnd.minusDays(6);
        } else if (parsedStart == null) {
            parsedStart = parsedEnd.minusDays(6);
        } else if (parsedEnd == null) {
            parsedEnd = parsedStart.plusDays(6);
        }
        if (parsedEnd.isBefore(parsedStart)) {
            LocalDate tmp = parsedStart;
            parsedStart = parsedEnd;
            parsedEnd = tmp;
        }
        if (parsedEnd.isAfter(parsedStart.plusDays(366))) {
            parsedEnd = parsedStart.plusDays(366);
        }

        String startStr = parsedStart.format(DateTimeFormatter.ISO_LOCAL_DATE);
        String endStr = parsedEnd.format(DateTimeFormatter.ISO_LOCAL_DATE);
        LocalDateTime startDt = parsedStart.atStartOfDay();
        LocalDateTime endExclusive = parsedEnd.plusDays(1).atStartOfDay();

        // 数量来源于已审核通过的报工记录；OEE 的可用率 / 性能率来源于设备小时 OEE 数据
        List<WorkReportStatRow> reportRows = workReportStatsMapper
                .selectApprovedReportStats(startDt, endExclusive);
        if (reportRows == null) {
            reportRows = List.of();
        }
        List<OeeDailyAverage> oeeRows = workReportStatsMapper.selectDailyOeeAverages(startStr, endStr);
        Map<String, OeeDailyAverage> oeeByDate = new HashMap<>();
        if (oeeRows != null) {
            for (OeeDailyAverage row : oeeRows) {
                if (row != null && row.getStatDate() != null) {
                    oeeByDate.put(row.getStatDate(), row);
                }
            }
        }
        double rangeAvailability = oeeRows == null ? 0.0 : oeeRows.stream()
                .filter(r -> r != null && r.getAvailability() != null)
                .mapToDouble(OeeDailyAverage::getAvailability)
                .average().orElse(0.0);
        double rangePerformance = oeeRows == null ? 0.0 : oeeRows.stream()
                .filter(r -> r != null && r.getPerformance() != null)
                .mapToDouble(OeeDailyAverage::getPerformance)
                .average().orElse(0.0);

        Map<String, List<WorkReportStatRow>> byDate = reportRows.stream()
                .collect(Collectors.groupingBy(r -> r.getStatDate() == null ? "" : r.getStatDate(),
                        LinkedHashMap::new, Collectors.toList()));
        Map<Long, List<WorkReportStatRow>> byWorkstation = reportRows.stream()
                .collect(Collectors.groupingBy(r -> r.getWorkstationId() != null ? r.getWorkstationId() : 0L,
                        TreeMap::new, Collectors.toList()));
        Map<Long, List<WorkReportStatRow>> byWorkOrder = reportRows.stream()
                .collect(Collectors.groupingBy(r -> r.getWorkOrderId() != null ? r.getWorkOrderId() : 0L,
                        TreeMap::new, Collectors.toList()));

        String dim = dimension != null && !dimension.isEmpty() ? dimension : "day";
        List<Map<String, Object>> dailyData = new ArrayList<>();

        if ("workstation".equals(dim)) {
            byWorkstation.forEach((wsId, list) -> {
                ReportTotals totals = sumReports(list);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("key", wsId);
                row.put("date", "工位-" + wsId);
                row.put("workstationId", wsId == 0L ? null : String.valueOf(wsId));
                putMetrics(row, totals, rangeAvailability, rangePerformance);
                dailyData.add(row);
            });
        } else if ("workOrder".equals(dim)) {
            byWorkOrder.forEach((woId, list) -> {
                ReportTotals totals = sumReports(list);
                WorkReportStatRow first = list.get(0);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("key", woId);
                row.put("date", first != null && first.getOrderNo() != null ? first.getOrderNo() : "工单-" + woId);
                row.put("workOrderId", woId == 0L ? null : String.valueOf(woId));
                row.put("orderNo", first == null ? null : first.getOrderNo());
                row.put("productName", first == null ? null : first.getProductName());
                row.put("productModel", first == null ? null : first.getProductModel());
                putMetrics(row, totals, rangeAvailability, rangePerformance);
                dailyData.add(row);
            });
        } else if ("product".equals(dim)) {
            Map<String, List<WorkReportStatRow>> byProduct = reportRows.stream()
                    .collect(Collectors.groupingBy(r -> {
                        String model = r.getProductModel();
                        if (model != null && !model.isBlank()) return model;
                        String name = r.getProductName();
                        return name != null && !name.isBlank() ? name : "未指定产品";
                    }, java.util.TreeMap::new, Collectors.toList()));
            byProduct.forEach((productKey, list) -> {
                ReportTotals totals = sumReports(list);
                WorkReportStatRow first = list.get(0);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("key", productKey);
                row.put("date", productKey);
                row.put("productName", first == null ? null : first.getProductName());
                row.put("productModel", first == null ? null : first.getProductModel());
                putMetrics(row, totals, rangeAvailability, rangePerformance);
                dailyData.add(row);
            });
        } else if ("shift".equals(dim)) {
            List<com.mes.dashboard.dto.ShiftRef> shifts = workReportStatsMapper.selectShifts();
            if (shifts == null) shifts = List.of();
            Map<String, List<WorkReportStatRow>> byShift = new LinkedHashMap<>();
            for (WorkReportStatRow statRow : reportRows) {
                String shiftName = resolveShiftName(shifts, statRow.getReportHour());
                byShift.computeIfAbsent(shiftName, k -> new ArrayList<>()).add(statRow);
            }
            byShift.forEach((shiftName, list) -> {
                ReportTotals totals = sumReports(list);
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("key", shiftName);
                row.put("date", shiftName);
                row.put("shiftName", shiftName);
                putMetrics(row, totals, rangeAvailability, rangePerformance);
                dailyData.add(row);
            });
        } else {
            // 按日聚合，区间内无数据日期补零
            for (LocalDate d = parsedStart; !d.isAfter(parsedEnd); d = d.plusDays(1)) {
                String dateStr = d.format(DateTimeFormatter.ISO_LOCAL_DATE);
                ReportTotals totals = sumReports(byDate.getOrDefault(dateStr, List.of()));
                OeeDailyAverage oee = oeeByDate.get(dateStr);
                double availability = oee != null && oee.getAvailability() != null ? oee.getAvailability() : 0.0;
                double performance = oee != null && oee.getPerformance() != null ? oee.getPerformance() : 0.0;
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("key", dateStr);
                row.put("date", dateStr);
                putMetrics(row, totals, availability, performance);
                dailyData.add(row);
            }
        }

        int totalOutput = dailyData.stream().mapToInt(r -> ((Number) r.get("output")).intValue()).sum();
        int totalQualified = dailyData.stream().mapToInt(r -> ((Number) r.get("qualified")).intValue()).sum();
        int totalDefective = dailyData.stream().mapToInt(r -> ((Number) r.get("defective")).intValue()).sum();
        double avgOee = dailyData.stream().filter(r -> ((Number) r.get("oee")).doubleValue() != 0)
                .mapToDouble(r -> ((Number) r.get("oee")).doubleValue()).average().orElse(0.0);

        report.put("dimension", dim);
        report.put("startDate", startStr);
        report.put("endDate", endStr);
        report.put("totalOutput", totalOutput);
        report.put("totalQualified", totalQualified);
        report.put("totalDefective", totalDefective);
        report.put("qualifyRate", totalOutput > 0 ? round2((double) totalQualified / totalOutput * 100) : 0.0);
        report.put("avgOee", round2(avgOee));
        report.put("avgAvailability", round2(dailyData.stream()
                .filter(r -> ((Number) r.get("availability")).doubleValue() != 0)
                .mapToDouble(r -> ((Number) r.get("availability")).doubleValue()).average().orElse(0.0)));
        report.put("avgPerformance", round2(dailyData.stream()
                .filter(r -> ((Number) r.get("performance")).doubleValue() != 0)
                .mapToDouble(r -> ((Number) r.get("performance")).doubleValue()).average().orElse(0.0)));
        report.put("avgQuality", round2(dailyData.stream()
                .filter(r -> ((Number) r.get("quality")).doubleValue() != 0)
                .mapToDouble(r -> ((Number) r.get("quality")).doubleValue()).average().orElse(0.0)));
        report.put("dailyData", dailyData);
        report.put("totalDays", dailyData.size());
        report.put("dataSource", "WORK_REPORT");

        return report;
    }

    private String resolveShiftName(List<com.mes.dashboard.dto.ShiftRef> shifts, Integer hour) {
        if (hour == null || shifts == null || shifts.isEmpty()) {
            return "未分班次";
        }
        int h = hour;
        for (com.mes.dashboard.dto.ShiftRef shift : shifts) {
            if (shift.getStartTime() == null || shift.getEndTime() == null) {
                continue;
            }
            int start = shift.getStartTime().getHour();
            int end = shift.getEndTime().getHour();
            boolean match;
            if (start == end) {
                match = true;
            } else if (start < end) {
                match = h >= start && h < end;
            } else {
                match = h >= start || h < end;
            }
            if (match) {
                return shift.getShiftName() != null && !shift.getShiftName().isBlank()
                        ? shift.getShiftName() : shift.getShiftCode();
            }
        }
        return "未分班次";
    }

    private ReportTotals sumReports(List<WorkReportStatRow> rows) {
        ReportTotals totals = new ReportTotals();
        if (rows == null) {
            return totals;
        }
        for (WorkReportStatRow row : rows) {
            if (row == null) {
                continue;
            }
            totals.output += row.getOutputQuantity() == null ? 0L : row.getOutputQuantity();
            totals.qualified += row.getQualifiedQuantity() == null ? 0L : row.getQualifiedQuantity();
            totals.defective += row.getDefectiveQuantity() == null ? 0L : row.getDefectiveQuantity();
        }
        return totals;
    }

    private void putMetrics(Map<String, Object> row, ReportTotals totals,
                            double availabilityRate, double performanceRate) {
        double availability = clampRate(availabilityRate) * 100;
        double performance = clampRate(performanceRate) * 100;
        double quality = totals.output > 0 ? clampRate((double) totals.qualified / totals.output) * 100 : 0.0;
        double oee = availability > 0 && performance > 0 && quality > 0
                ? availability * performance * quality / 10000.0 : 0.0;
        row.put("output", (int) totals.output);
        row.put("qualified", (int) totals.qualified);
        row.put("defective", (int) totals.defective);
        row.put("oee", round2(oee));
        row.put("availability", round2(availability));
        row.put("performance", round2(performance));
        row.put("quality", round2(quality));
    }

    private double clampRate(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    private static final class ReportTotals {
        private long output;
        private long qualified;
        private long defective;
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
