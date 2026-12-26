package com.mes.dashboard.consumer;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.dashboard.entity.AlarmEvent;
import com.mes.dashboard.entity.DeviceStatus;
import com.mes.dashboard.mapper.AlarmMapper;
import com.mes.dashboard.mapper.DeviceStatusMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class KafkaDeviceDataConsumer {

    private final DeviceStatusMapper deviceStatusMapper;
    private final AlarmMapper alarmMapper;
    private final com.mes.dashboard.service.TelemetryService telemetryService;
    /** M5: 点位绑定运行时分发（无绑定时零开销，异常不影响遥测主链路） */
    private final com.mes.dashboard.service.TwinPointDispatcher twinPointDispatcher;
    /** Spring 托管的 ObjectMapper；手写 new ObjectMapper() 会丢掉 JavaTimeModule 等全部定制 */
    private final ObjectMapper objectMapper;

    /**
     * 启动兜底扫描：设备已在 ALARM 状态但无活跃告警时补建告警。
     * 覆盖"服务重启后 Kafka 已消费的状态变化事件不再重放"的场景。
     *
     * <p>改用 {@link ApplicationReadyEvent} 而非 {@code @PostConstruct}：
     * {@code @PostConstruct} 在 Bean 初始化阶段执行，此时事务代理 / 数据源可能还没完全就绪，
     * 一旦 SQL 失败会被 {@code catch} 吞掉，服务照常启动但兜底功能被静默关闭。</p>
     */
    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(initialDelay = 60_000L, fixedDelay = 300_000L)
    public void reconcileAlarmsOnStartup() {
        try {
            List<DeviceStatus> alarmDevices = deviceStatusMapper.selectList(
                    new LambdaQueryWrapper<DeviceStatus>()
                            .eq(DeviceStatus::getStatus, "ALARM")
                            .eq(DeviceStatus::getDeleted, 0));
            int created = 0;
            for (DeviceStatus d : alarmDevices) {
                Long activeCount = alarmMapper.selectCount(new LambdaQueryWrapper<AlarmEvent>()
                        .eq(AlarmEvent::getDeviceCode, d.getDeviceCode())
                        .eq(AlarmEvent::getStatus, "ACTIVE"));
                if (activeCount != null && activeCount > 0) {
                    continue;
                }
                createAlarmForDevice(d);
                created++;
            }
            if (created > 0) {
                log.info("告警兜底扫描: 为 {} 台 ALARM 设备补建告警", created);
            }
        } catch (Exception e) {
            log.warn("告警兜底扫描失败（不影响服务可用性）: {}", e.getMessage());
        }
    }

    /**
     * 消费设备数据。
     *
     * <p><b>不再吞异常</b>：原先 catch 之后正常返回，Spring Kafka 会认为处理成功并提交 offset，
     * 消息永久丢失。异常一律向外抛，由 {@code KafkaErrorHandlerConfig} 里的
     * DefaultErrorHandler 负责重试，仍失败则投递到 {@code mes-device-data.DLT}。</p>
     */
    @KafkaListener(topics = "mes-device-data", groupId = "mes-dashboard-consumer")
    public void consumeDeviceData(String message) {
        Map<String, Object> data;
        try {
            data = objectMapper.readValue(message, Map.class);
        } catch (Exception e) {
            // 消息本身非法（重试也不会变好），直接判死并进死信，避免阻塞分区
            throw new ListenerExecutionFailedException("设备数据消息不是合法JSON", e);
        }

        String deviceId = (String) data.get("deviceId");
        if (deviceId == null) {
            deviceId = (String) data.get("deviceCode");
        }
        if (deviceId == null) {
            // 业务上无法处理，但也不值得重试
            throw new ListenerExecutionFailedException("设备数据消息缺少 deviceId/deviceCode");
        }

        DeviceStatus device = findOrCreateDevice(deviceId);
        String oldStatus = device.getStatus();

        updateDeviceStatus(device, data);

        deviceStatusMapper.updateById(device);

        // 状态变化 → 自动产生/解决告警（报警中心真实数据源）
        handleAlarmTransition(device, oldStatus);

        // 遥测写入 InfluxDB（历史趋势数据源）
        telemetryService.writeTelemetry(device);

        // 实测节拍：遥测记录携带 cycleTime / cycle_time（秒）时同步写入 station_cycle_time，
        // 供节拍校准读取；异常/非法值跳过，任何失败都不影响遥测主链路。
        try {
            Double cycleTime = extractCycleTime(data);
            if (cycleTime != null) {
                telemetryService.writeStationCycleTime(extractStationId(data, deviceId), cycleTime);
            }
        } catch (Exception e) {
            log.debug("Station cycle-time handling failed for device {}: {}", deviceId, e.getMessage());
        }

        // M5: 点位绑定分发 → WebSocket twin.point.update（整厂 3D 孪生实时状态）
        try {
            twinPointDispatcher.dispatch(deviceId, data);
        } catch (Exception e) {
            log.warn("Twin point dispatch failed for device {}: {}", deviceId, e.getMessage());
        }

        log.debug("Updated device {} status", deviceId);
    }

    /**
     * 设备状态变化驱动告警生命周期：
     * - 进入 ALARM：无该设备活跃告警时自动创建（按温度推断级别）
     * - 离开 ALARM：自动解决该设备全部活跃告警（SYSTEM 自动关闭）
     */
    private void handleAlarmTransition(DeviceStatus device, String oldStatus) {
        String newStatus = device.getStatus();
        if (newStatus == null) return;
        boolean wasAlarm = "ALARM".equalsIgnoreCase(oldStatus);
        boolean isAlarm = "ALARM".equalsIgnoreCase(newStatus);

        if (isAlarm && !wasAlarm) {
            Long activeCount = alarmMapper.selectCount(new LambdaQueryWrapper<AlarmEvent>()
                    .eq(AlarmEvent::getDeviceCode, device.getDeviceCode())
                    .eq(AlarmEvent::getStatus, "ACTIVE"));
            if (activeCount != null && activeCount > 0) {
                return; // 已有活跃告警，不重复
            }
            createAlarmForDevice(device);
        } else if (!isAlarm && wasAlarm) {
            List<AlarmEvent> actives = alarmMapper.selectList(new LambdaQueryWrapper<AlarmEvent>()
                    .eq(AlarmEvent::getDeviceCode, device.getDeviceCode())
                    .eq(AlarmEvent::getStatus, "ACTIVE"));
            for (AlarmEvent a : actives) {
                a.setStatus("RESOLVED");
                a.setResolveTime(LocalDateTime.now());
                a.setResolveUser("SYSTEM");
                a.setRemarks("设备状态恢复正常，自动解决");
                alarmMapper.updateById(a);
                log.info("自动解决告警: {} ({} 状态恢复)", a.getAlarmCode(), device.getDeviceCode());
            }
        }
    }

    /** 按温度推断告警级别：>85 严重 / >70 警告 / 其余提示 */
    private String resolveLevel(double temperature) {
        if (temperature > 85) return "CRITICAL";
        if (temperature > 70) return "WARNING";
        return "INFO";
    }

    /** 为设备创建活跃告警（调用方负责去重判断） */
    private void createAlarmForDevice(DeviceStatus device) {
        double temp = device.getTemperature() == null ? 0 : device.getTemperature();
        AlarmEvent alarm = new AlarmEvent();
        alarm.setAlarmCode("ALM-" + device.getDeviceCode() + "-" + System.currentTimeMillis());
        alarm.setLevel(resolveLevel(temp));
        alarm.setAlarmType("DEVICE_STATUS");
        alarm.setDeviceCode(device.getDeviceCode());
        alarm.setDeviceName(device.getDeviceName());
        alarm.setStatus("ACTIVE");
        alarm.setDeleted(0);
        alarm.setOccurrenceTime(LocalDateTime.now());
        alarm.setMessage(buildAlarmMessage(device, temp));
        alarmMapper.insert(alarm);
        log.info("自动创建告警: {} ({}), level={}, temp={}°C",
                alarm.getAlarmCode(), device.getDeviceCode(), alarm.getLevel(), temp);
    }

    private String buildAlarmMessage(DeviceStatus device, double temp) {
        String name = device.getDeviceName() != null ? device.getDeviceName() : device.getDeviceCode();
        if (temp > 85) {
            return String.format("%s 温度过高 (%.1f°C)，存在严重过热风险", name, temp);
        }
        if (temp > 70) {
            return String.format("%s 温度偏高 (%.1f°C)，请关注散热状态", name, temp);
        }
        return String.format("%s 状态异常 (%.1f°C)，已进入告警", name, temp);
    }

    private DeviceStatus findOrCreateDevice(String deviceId) {
        LambdaQueryWrapper<DeviceStatus> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeviceStatus::getDeviceCode, deviceId).last("LIMIT 1");
        DeviceStatus existing = deviceStatusMapper.selectOne(wrapper);

        if (existing != null) {
            return existing;
        }

        DeviceStatus newDevice = new DeviceStatus();
        newDevice.setDeviceCode(deviceId);
        newDevice.setDeviceName("设备-" + deviceId);
        newDevice.setDeviceType("Sensor");
        newDevice.setStatus("ONLINE");
        newDevice.setTemperature(30.0);
        newDevice.setSpeed(0.0);
        newDevice.setLastHeartbeat(LocalDateTime.now());

        try {
            deviceStatusMapper.insert(newDevice);
            log.info("Created new device: {}", deviceId);
            return newDevice;
        } catch (DuplicateKeyException e) {
            // 并发首条消息同时到达：唯一约束冲突，重查其他线程已创建的设备，避免丢消息
            DeviceStatus created = deviceStatusMapper.selectOne(
                    new LambdaQueryWrapper<DeviceStatus>()
                            .eq(DeviceStatus::getDeviceCode, deviceId)
                            .last("LIMIT 1"));
            if (created != null) {
                return created;
            }
            throw e;
        }
    }

    private void updateDeviceStatus(DeviceStatus device, Map<String, Object> data) {
        device.setLastHeartbeat(LocalDateTime.now());

        // 兼容三种消息结构：
        // 1) .NET 网关转发: { deviceId, timestamp, dataType, status, data: { temperature, speed } }
        // 2) 原始协议:     { deviceId, params: { temperature, speed } }
        // 3) 平铺结构:     { deviceCode, temperature, speed }
        Map<String, Object> params = null;
        Object rawParams = data.get("params");
        if (rawParams instanceof Map) {
            params = (Map<String, Object>) rawParams;
        } else {
            rawParams = data.get("data");
            if (rawParams instanceof Map) {
                params = (Map<String, Object>) rawParams;
            }
        }

        if (params != null) {
            if (params.containsKey("temperature")) {
                Object temp = params.get("temperature");
                if (temp instanceof Number) {
                    device.setTemperature(((Number) temp).doubleValue());
                }
            }
            if (params.containsKey("speed")) {
                Object speed = params.get("speed");
                if (speed instanceof Number) {
                    device.setSpeed(((Number) speed).doubleValue());
                }
            }
        } else {
            // 平铺结构兜底
            Object temp = data.get("temperature");
            if (temp instanceof Number) {
                device.setTemperature(((Number) temp).doubleValue());
            }
            Object speed = data.get("speed");
            if (speed instanceof Number) {
                device.setSpeed(((Number) speed).doubleValue());
            }
        }

        Object status = data.get("status");
        if (status != null) {
            device.setStatus((String) status);
        }

        Object dataType = data.get("dataType");
        if (dataType instanceof String dataTypeText && !dataTypeText.isBlank()) {
            device.setProtocol(mapProtocol(dataTypeText));
        }

        Object workstationId = data.get("workstationId");
        if (workstationId instanceof Number) {
            device.setWorkstationId(((Number) workstationId).longValue());
        }

        Object productionLineId = data.get("productionLineId");
        if (productionLineId instanceof Number) {
            device.setProductionLineId(((Number) productionLineId).longValue());
        }
    }

    private static final String[] CYCLE_TIME_KEYS = {"cycleTime", "cycle_time"};
    private static final String[] STATION_ID_KEYS = {"stationId", "station_id"};
    private static final String[] NESTED_CONTAINERS = {"data", "params"};

    /**
     * 从遥测消息中提取工位实测节拍（秒）：查找 {@code cycleTime} / {@code cycle_time}
     * （顶层优先，其次 {@code data} / {@code params} 子对象）。未携带节拍时返回 null；
     * 携带但非法（非数字、NaN/Infinity）或非正值时返回 null 并记录 debug 日志。
     */
    static Double extractCycleTime(Map<String, Object> data) {
        if (data == null) {
            return null;
        }
        boolean present = false;
        Object raw = null;
        String key = null;
        for (String candidate : CYCLE_TIME_KEYS) {
            if (data.containsKey(candidate)) {
                present = true;
                raw = data.get(candidate);
                key = candidate;
                break;
            }
        }
        if (!present) {
            for (String container : NESTED_CONTAINERS) {
                Object nested = data.get(container);
                if (!(nested instanceof Map<?, ?> nestedMap)) {
                    continue;
                }
                for (String candidate : CYCLE_TIME_KEYS) {
                    if (nestedMap.containsKey(candidate)) {
                        present = true;
                        raw = nestedMap.get(candidate);
                        key = candidate;
                        break;
                    }
                }
                if (present) {
                    break;
                }
            }
        }
        if (!present) {
            return null;
        }
        Double value = toPositiveFinite(raw);
        if (value == null) {
            log.debug("Ignoring invalid cycle time for key {}: {}", key, raw);
        }
        return value;
    }

    private static Double toPositiveFinite(Object raw) {
        double value;
        if (raw instanceof Number number) {
            value = number.doubleValue();
        } else if (raw instanceof String text && !text.isBlank()) {
            try {
                value = Double.parseDouble(text.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        } else {
            return null;
        }
        if (!Double.isFinite(value) || value <= 0d) {
            return null;
        }
        return value;
    }

    /**
     * 工位 ID：顶层 {@code stationId} / {@code station_id} → {@code data} / {@code params}
     * 子对象的 {@code stationId} / {@code station_id} → 设备 ID（{@code deviceId}）兜底。
     */
    static String extractStationId(Map<String, Object> data, String fallbackDeviceId) {
        if (data != null) {
            String direct = firstText(data, STATION_ID_KEYS);
            if (direct != null) {
                return direct;
            }
            for (String container : NESTED_CONTAINERS) {
                Object nested = data.get(container);
                if (nested instanceof Map<?, ?> nestedMap) {
                    String found = firstText(nestedMap, STATION_ID_KEYS);
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return fallbackDeviceId;
    }

    private static String firstText(Map<?, ?> map, String[] keys) {
        for (String key : keys) {
            Object value = map.get(key);
            if (value instanceof String text && !text.isBlank()) {
                return text.trim();
            }
            if (value instanceof Number number) {
                return String.valueOf(number);
            }
        }
        return null;
    }

    /**
     * 转义行协议 tag 值：{@code \ , = space} 在行协议中有语法含义，必须转义；反斜杠最先转义。
     */
    private static String escapeTag(String value) {
        return value.replace("\\", "\\\\")
                .replace(",", "\\,")
                .replace(" ", "\\ ")
                .replace("=", "\\=");
    }

    private String mapProtocol(String dataType) {
        String normalized = dataType.trim().toLowerCase(java.util.Locale.ROOT)
                .replace('_', '-')
                .replace(' ', '-');
        return switch (normalized) {
            case "modbus-tcp", "modbus" -> "MODBUS_TCP";
            case "opc-ua", "opcua" -> "OPC_UA";
            case "secs-gem", "secs", "hsms", "secsgem" -> "SECS_GEM";
            case "http", "simulate", "simulator" -> "HTTP";
            case "mqtt", "telemetry", "" -> "MQTT";
            default -> null;
        };
    }
}