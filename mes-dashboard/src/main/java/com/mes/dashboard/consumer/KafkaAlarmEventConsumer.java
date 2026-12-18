package com.mes.dashboard.consumer;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.dashboard.entity.AlarmEvent;
import com.mes.dashboard.entity.DeviceStatus;
import com.mes.dashboard.mapper.AlarmMapper;
import com.mes.dashboard.mapper.DeviceStatusMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;

/**
 * Kafka 告警事件消费者
 * 消费 .NET 设备网关转发的 mes-alarm-event（设备状态变更消息）
 * ALARM 状态时写入 dash_alarm_event 并同步设备状态
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KafkaAlarmEventConsumer {

    private final AlarmMapper alarmMapper;
    private final DeviceStatusMapper deviceStatusMapper;
    /** Spring 托管的 ObjectMapper；手写 new ObjectMapper() 会丢掉 JavaTimeModule 等全部定制 */
    private final ObjectMapper objectMapper;

    /**
     * 消费告警事件。
     *
     * <p><b>不再吞异常</b>：原实现 catch 之后正常返回，Spring Kafka 认为处理成功 → 提交 offset →
     * 消息永久丢失。异常一律外抛，由 {@code KafkaErrorHandlerConfig} 的 DefaultErrorHandler
     * 重试，失败则进 {@code mes-alarm-event.DLT} 死信队列。</p>
     */
    @KafkaListener(topics = "mes-alarm-event", groupId = "mes-dashboard-consumer")
    public void consumeAlarmEvent(String message) {
        Map<String, Object> data;
        try {
            data = objectMapper.readValue(message, Map.class);
        } catch (Exception e) {
            throw new ListenerExecutionFailedException("告警事件消息不是合法JSON", e);
        }

        String deviceId = (String) data.get("deviceId");
        if (deviceId == null) {
            deviceId = (String) data.get("deviceCode");
        }
        if (deviceId == null) {
            throw new ListenerExecutionFailedException("告警消息缺少 deviceId/deviceCode");
        }

        String status = (String) data.get("status");
        if (status == null) {
            throw new ListenerExecutionFailedException("告警消息缺少 status: device=" + deviceId);
        }

        // 同步设备状态
        updateDeviceStatus(deviceId, status);

        // 仅 ALARM 状态产生告警记录；离开 ALARM 时自动关闭旧告警，
        // 这样同一设备再次告警时不会被下面的幂等守卫误判成重复。
        if (!"ALARM".equalsIgnoreCase(status)) {
            resolveActiveAlarms(deviceId, "设备状态恢复为 " + status + "，自动解决");
            return;
        }

        DeviceStatus device = findDevice(deviceId);
        String level = resolveLevel(data);

        // 幂等守卫：(device_code, alarm_code) 上已有 ACTIVE 告警 → 说明同一次告警已记录过，
        // 跳过。Kafka 重投 / 设备重复上报 ALARM 都不会再插一条重复的 dash_alarm_event。
        String alarmCode = "ALM-" + deviceId + "-" + level;
        if (hasActiveAlarm(deviceId, alarmCode)) {
            log.info("告警已存在，跳过重复写入: device={}, alarmCode={}", deviceId, alarmCode);
            return;
        }

        AlarmEvent alarm = new AlarmEvent();
        alarm.setAlarmCode(alarmCode);
        alarm.setMessage(buildAlarmMessage(deviceId, device, data));
        alarm.setLevel(level);
        alarm.setAlarmType("DEVICE_STATUS");
        alarm.setDeviceCode(deviceId);
        alarm.setDeviceName(device != null ? device.getDeviceName() : null);
        alarm.setStatus("ACTIVE");
        alarm.setDeleted(0);
        alarm.setOccurrenceTime(resolveOccurrenceTime(data));

        alarmMapper.insert(alarm);
        log.info("Alarm recorded for device {}: {}", deviceId, alarm.getMessage());
    }

    /** (device_code, alarm_code) 上是否已有活跃告警 */
    private boolean hasActiveAlarm(String deviceCode, String alarmCode) {
        Long count = alarmMapper.selectCount(new LambdaQueryWrapper<AlarmEvent>()
                .eq(AlarmEvent::getDeviceCode, deviceCode)
                .eq(AlarmEvent::getAlarmCode, alarmCode)
                .eq(AlarmEvent::getStatus, "ACTIVE"));
        return count != null && count > 0;
    }

    /** 自动解决该设备全部活跃告警 */
    private void resolveActiveAlarms(String deviceId, String remarks) {
        List<AlarmEvent> actives = alarmMapper.selectList(new LambdaQueryWrapper<AlarmEvent>()
                .eq(AlarmEvent::getDeviceCode, deviceId)
                .eq(AlarmEvent::getStatus, "ACTIVE"));
        for (AlarmEvent a : actives) {
            a.setStatus("RESOLVED");
            a.setResolveTime(LocalDateTime.now());
            a.setResolveUser("SYSTEM");
            a.setRemarks(remarks);
            alarmMapper.updateById(a);
            log.info("自动解决告警: {} ({})", a.getAlarmCode(), deviceId);
        }
    }

    private void updateDeviceStatus(String deviceId, String status) {
        try {
            DeviceStatus device = findDevice(deviceId);
            if (device == null) {
                log.warn("Device {} not found for alarm update", deviceId);
                return;
            }
            device.setStatus(status);
            device.setLastHeartbeat(LocalDateTime.now());
            deviceStatusMapper.updateById(device);
        } catch (Exception e) {
            // 设备状态同步失败不阻断告警落库，但必须让调用方看到：抛出去交给重试/DLQ
            throw new IllegalStateException("同步设备状态失败: " + deviceId, e);
        }
    }

    private DeviceStatus findDevice(String deviceId) {
        LambdaQueryWrapper<DeviceStatus> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeviceStatus::getDeviceCode, deviceId).last("LIMIT 1");
        return deviceStatusMapper.selectOne(wrapper);
    }

    private String buildAlarmMessage(String deviceId, DeviceStatus device, Map<String, Object> data) {
        Object message = data.get("message");
        if (message != null && !String.valueOf(message).isBlank()) {
            return String.valueOf(message);
        }
        String name = device != null ? device.getDeviceName() : deviceId;
        return String.format("设备 %s(%s) 状态变更为 ALARM", name, deviceId);
    }

    private String resolveLevel(Map<String, Object> data) {
        Object level = data.get("level");
        if (level != null) {
            String lv = String.valueOf(level).toUpperCase();
            if ("CRITICAL".equals(lv) || "WARNING".equals(lv) || "INFO".equals(lv)) {
                return lv;
            }
        }
        return "WARNING";
    }

    private LocalDateTime resolveOccurrenceTime(Map<String, Object> data) {
        Object time = data.get("heartbeatTime");
        if (time == null) {
            time = data.get("timestamp");
        }
        if (time instanceof Number n) {
            try {
                return LocalDateTime.ofInstant(
                        java.time.Instant.ofEpochMilli(n.longValue()),
                        java.time.ZoneId.systemDefault());
            } catch (Exception ignored) {
            }
        }
        if (time != null) {
            try {
                return OffsetDateTime.parse(String.valueOf(time)).toLocalDateTime();
            } catch (DateTimeParseException ignored) {
            }
            try {
                return LocalDateTime.parse(String.valueOf(time));
            } catch (DateTimeParseException ignored) {
            }
        }
        return LocalDateTime.now();
    }
}