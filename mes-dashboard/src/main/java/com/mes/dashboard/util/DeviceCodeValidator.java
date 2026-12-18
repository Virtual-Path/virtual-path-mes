package com.mes.dashboard.util;

import com.mes.common.exception.BizException;

import java.util.regex.Pattern;

/**
 * 设备编码（deviceCode）校验工具。
 *
 * <p>deviceCode 会被拼接进 InfluxDB 的 Flux 查询字符串与行协议写入串中
 * （见 {@code TelemetryServiceImpl}）。即使查询串做了转义，也不应该把不可控的
 * 用户输入直接拼进查询语句：在边界处先做白名单校验，从根上消除注入面。</p>
 *
 * <p>白名单：字母 / 数字 / 下划线 / 连字符，长度 1~64。
 * 与 {@code dash_device_status.device_code VARCHAR(50)} / {@code dash_alarm_event.device_code VARCHAR(64)}
 * 的库内取值保持一致。</p>
 */
public final class DeviceCodeValidator {

    public static final Pattern PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private DeviceCodeValidator() {
    }

    public static boolean isValid(String deviceCode) {
        return deviceCode != null && PATTERN.matcher(deviceCode).matches();
    }

    /**
     * 校验并返回原值，非法时抛 400 业务异常（由 GlobalExceptionHandler 转成 HTTP 400）。
     */
    public static String requireValid(String deviceCode) {
        if (!isValid(deviceCode)) {
            throw new BizException(400, "设备编码非法，仅允许字母、数字、下划线与连字符，长度 1~64");
        }
        return deviceCode;
    }
}