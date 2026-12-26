package com.mes.dashboard.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.mes.dashboard.entity.MaintenanceProposal;
import org.apache.ibatis.annotations.Mapper;

/**
 * Mapper for the shared {@code ai_maintenance_proposal} table (insert/query from exception grading).
 */
@Mapper
public interface MaintenanceProposalMapper extends BaseMapper<MaintenanceProposal> {
}
