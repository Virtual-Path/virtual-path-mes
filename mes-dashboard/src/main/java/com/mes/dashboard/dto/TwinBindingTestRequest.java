package com.mes.dashboard.dto;

import lombok.Data;

/**
 * 点位映射试算（dry-run）请求。
 *
 * <p>两种用法：</p>
 * <ul>
 *   <li>{@code { rawValue, valueType, mapping }}：未保存的映射配置直接试算；</li>
 *   <li>{@code { id, rawValue }}：按已保存的绑定试算（可用 {@code valueType}/{@code mapping} 临时覆盖）。</li>
 * </ul>
 */
@Data
public class TwinBindingTestRequest {

    /** 已保存的绑定 ID（可选）。 */
    private Long id;

    /** 样例原始值（必填，可为数字/字符串/布尔）。 */
    private Object rawValue;

    /** 值类型覆盖（可选）。 */
    private String valueType;

    /** 映射配置覆盖（可选，JSON 对象或 JSON 字符串）。 */
    private Object mapping;
}
