package com.mes.dashboard.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mes.dashboard.entity.Inventory;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface InventoryMapper extends BaseMapper<Inventory> {
}
