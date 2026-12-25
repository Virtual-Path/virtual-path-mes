package com.mes.dashboard.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.mes.common.entity.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * PLC / telemetry point → 3D twin model property binding ({@code twin_point_binding}).
 *
 * <p>{@code mapping} holds the raw JSON text of the mapping spec
 * ({@code scale / offset / enumMap / bitIndex / min / max / enumDefault}) as stored in the
 * MySQL JSON column; the service layer converts it to a map for API responses.</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("twin_point_binding")
public class TwinPointBinding extends BaseEntity {

    /** Device code (dash_device_status.device_code) or "*" for any device. */
    private String deviceId;

    /** Telemetry point key, e.g. holding:40001 / db:1:0 / mqtt:speed / temperature. */
    private String pointKey;

    /** 3D twin model instance id (scenario station id). */
    private String modelInstanceId;

    /** Target model property, e.g. state / runState / speed / temperature / utilization. */
    private String property;

    /** Value type: number / boolean / string / enum. */
    private String valueType;

    /** Mapping spec JSON text (scale, offset, enumMap, bitIndex, min, max, enumDefault). */
    private String mapping;

    /** 1 enabled / 0 disabled. */
    private Integer enabled;

    /** Free-form remark. */
    private String remark;
}
