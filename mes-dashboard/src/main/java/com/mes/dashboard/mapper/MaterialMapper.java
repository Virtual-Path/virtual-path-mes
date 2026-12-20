package com.mes.dashboard.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mes.common.entity.Material;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface MaterialMapper extends BaseMapper<Material> {

    @Select("SELECT COUNT(*) FROM bom_item WHERE material_id = #{id} AND deleted = 0")
    long countActiveBomItems(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM bom WHERE product_id = #{id} AND deleted = 0")
    long countActiveBomsAsProduct(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM inventory WHERE material_id = #{id}")
    long countInventoryRows(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM inventory_transaction WHERE material_id = #{id}")
    long countInventoryTransactions(@Param("id") Long id);
}
