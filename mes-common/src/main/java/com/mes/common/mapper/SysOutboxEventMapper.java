package com.mes.common.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mes.common.entity.SysOutboxEvent;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface SysOutboxEventMapper extends BaseMapper<SysOutboxEvent> {
}
