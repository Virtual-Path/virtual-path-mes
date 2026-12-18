package com.mes.quality.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * 质检关联工单选项查询（质量模块只读访问工单表，避免质检角色依赖工单查看权限）
 */
@Mapper
public interface QualityWorkOrderMapper {

    @Select("SELECT CAST(id AS CHAR) AS id, order_no AS orderNo, product_name AS productName, " +
            "product_model AS productModel, status " +
            "FROM wo_work_order WHERE deleted = 0 ORDER BY create_time DESC LIMIT 200")
    List<Map<String, Object>> selectWorkOrderOptions();
}
