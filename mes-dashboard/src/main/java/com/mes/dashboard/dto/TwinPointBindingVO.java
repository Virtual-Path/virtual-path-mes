package com.mes.dashboard.dto;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 点位绑定响应对象（id 以字符串返回，避免前端 JS 精度丢失）。
 */
@Data
public class TwinPointBindingVO {

    private String id;
    private String deviceId;
    private String pointKey;
    private String modelInstanceId;
    private String property;
    private String valueType;
    private Map<String, Object> mapping = new LinkedHashMap<>();
    private boolean enabled;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
