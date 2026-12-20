package com.mes.common.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;

/**
 * BOM header mapped to {@code bom}.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("bom")
public class Bom extends BaseEntity {

    private String bomCode;

    private String bomName;

    private Long productId;

    private BigDecimal productQuantity;

    private String version;

    /** Status: DRAFT / VALIDATED / PUBLISHED / RELEASED */
    private String status;

    private String description;

    private Long createBy;

    private Long updateBy;
}
