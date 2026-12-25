package com.mes.dashboard.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 点位映射试算结果。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class TwinBindingTestResponse {

    private Object rawValue;
    private Object value;
    private String valueType;
    /** 按已保存绑定试算时回填绑定 ID。 */
    private Long bindingId;
}
