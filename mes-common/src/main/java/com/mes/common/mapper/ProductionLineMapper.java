package com.mes.common.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mes.common.entity.ProductionLine;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * Production line mapper.
 */
@Mapper
public interface ProductionLineMapper extends BaseMapper<ProductionLine> {

    @Select("SELECT COUNT(*) FROM mes_workstation WHERE production_line_id = #{id} AND deleted = 0")
    long countActiveWorkstations(@Param("id") Long id);
}
