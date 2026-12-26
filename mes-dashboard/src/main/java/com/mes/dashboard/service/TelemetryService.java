package com.mes.dashboard.service;

import com.mes.dashboard.entity.DeviceStatus;

import java.util.List;
import java.util.Map;

/**
 * 设备遥测时序服务（InfluxDB）
 */
public interface TelemetryService {

    /**
     * 写入设备遥测点
     */
    void writeTelemetry(DeviceStatus device);

    /**
     * 写入设备遥测点（Kafka 消费者场景，字段可能分散在 map 中）
     */
    void writeTelemetry(String deviceCode, String status, double temperature, double speed, double pressure, double power);

    /**
     * 写入工位实测节拍点（InfluxDB measurement {@code station_cycle_time}，tag {@code station_id}，
     * field {@code cycle_time}，单位秒）。非法/非正值、未配置 InfluxDB 或关闭开关时静默跳过。
     *
     * @param stationId        工位 ID（tag 值）
     * @param cycleTimeSeconds 实测节拍（秒，必须为正的有限数）
     */
    void writeStationCycleTime(String stationId, double cycleTimeSeconds);

    /**
     * 查询设备历史遥测（按 interval 降采样聚合）
     * @param deviceCode 设备编码
     * @param hours 回溯小时数
     * @param interval 聚合间隔（秒），如 60
     * @return {times:[], temperature:[], speed:[], pressure:[], power:[]}
     */
    Map<String, Object> getDeviceHistory(String deviceCode, int hours, int interval);

    /**
     * 设备是否可用（InfluxDB 已配置）
     */
    boolean isEnabled();
}
