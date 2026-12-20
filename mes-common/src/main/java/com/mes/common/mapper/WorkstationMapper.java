package com.mes.common.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mes.common.entity.Workstation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * Workstation mapper.
 */
@Mapper
public interface WorkstationMapper extends BaseMapper<Workstation> {

    /**
     * Lock the workstation row to serialize scheduling writes for the same workstation.
     */
    @Select("SELECT * FROM mes_workstation WHERE id = #{id} FOR UPDATE")
    Workstation selectByIdForUpdate(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM wo_work_order WHERE workstation_id = #{id} AND deleted = 0")
    long countActiveWorkOrders(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM dash_device_status WHERE workstation_id = #{id} AND deleted = 0")
    long countActiveDevices(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM wo_schedule WHERE workstation_id = #{id} AND deleted = 0")
    long countActiveSchedules(@Param("id") Long id);
}
