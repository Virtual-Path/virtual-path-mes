package com.mes.dashboard.dto;

import com.mes.dashboard.entity.ProductionStats;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 生产总览（GET /dashboard/overview 与 WebSocket 广播共用）。
 *
 * <p>存在的意义：原来的实现把总览塞进 {@code Map<String,Object>} 再整体 JSON 化缓存。
 * 缓存未命中时 map 里装的是 {@code Long} 与 {@code List<ProductionStats>}，
 * 命中时 {@code parseMap} 反序列化得到的是 {@code Integer} 与 {@code List<LinkedHashMap>}——
 * 同一个接口的 JSON 载荷会随缓存状态在两种类型之间来回切换。
 * 改成固定的 DTO 后，序列化结果由类结构唯一决定，与缓存状态无关。</p>
 */
@Data
public class OverviewVO {

    /** 在线设备数 */
    private long onlineDevices;

    /** 告警设备数 */
    private long alarmCount;

    /** 今日生产统计 */
    private List<ProductionStats> todayStats = new ArrayList<>();

    /** 生成时间戳（毫秒） */
    private long timestamp;
}