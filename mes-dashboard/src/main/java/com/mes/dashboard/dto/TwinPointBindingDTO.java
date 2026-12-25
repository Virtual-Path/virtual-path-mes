package com.mes.dashboard.dto;

import lombok.Data;

/**
 * 点位绑定创建/更新请求。
 *
 * <p>{@code mapping} 可以是 JSON 对象（Map）或 JSON 字符串；为 null 时视为空映射（不转换）。</p>
 */
@Data
public class TwinPointBindingDTO {

    /** 设备编码，或 "*" 表示匹配任意设备。 */
    private String deviceId;

    /** 点位键，例如 holding:40001 / db:1:0 / mqtt:speed / temperature。 */
    private String pointKey;

    /** 模型实例 ID（整厂孪生中的工位/设备 ID，对应 scenario station id）。 */
    private String modelInstanceId;

    /** 目标属性：state / runState / speed / temperature / utilization ... */
    private String property;

    /** 值类型：number / boolean / string / enum；缺省 number。 */
    private String valueType;

    /** 映射配置：scale, offset, enumMap, enumDefault, bitIndex, min, max, trueValue, falseValue。 */
    private Object mapping;

    /** 是否启用；缺省 true。 */
    private Boolean enabled;

    /** 备注。 */
    private String remark;
}
