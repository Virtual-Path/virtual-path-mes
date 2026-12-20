package com.mes.dashboard.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mes.common.entity.ProductionLine;
import com.mes.common.entity.Workstation;
import com.mes.common.exception.BizException;
import com.mes.common.mapper.ProductionLineMapper;
import com.mes.common.mapper.WorkstationMapper;
import com.mes.dashboard.service.WorkstationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkstationServiceImpl implements WorkstationService {

    private static final Set<String> ALLOWED_STATUSES = Set.of("IDLE", "RUNNING", "STOPPED");

    private final WorkstationMapper workstationMapper;
    private final ProductionLineMapper productionLineMapper;

    @Override
    public Workstation createWorkstation(Workstation station) {
        normalizeAndValidate(station);
        ensureUniqueCode(station.getWorkstationCode(), null);
        station.setId(null);
        station.setCreateTime(null);
        station.setUpdateTime(null);
        station.setDeleted(0);
        workstationMapper.insert(station);
        log.info("Workstation created: {}", station.getWorkstationCode());
        return station;
    }

    @Override
    public Workstation updateWorkstation(Workstation station) {
        if (station == null || station.getId() == null) {
            throw new BizException(400, "工位ID不能为空");
        }
        Workstation existing = workstationMapper.selectById(station.getId());
        if (existing == null) {
            throw new BizException(404, "工位不存在");
        }
        normalizeAndValidate(station);
        ensureUniqueCode(station.getWorkstationCode(), station.getId());
        station.setDeleted(null);
        station.setCreateTime(null);
        station.setUpdateTime(null);
        workstationMapper.updateById(station);
        log.info("Workstation updated: {}", station.getId());
        return station;
    }

    @Override
    public void deleteWorkstation(Long id) {
        if (id == null) {
            throw new BizException(400, "工位ID不能为空");
        }
        Workstation existing = workstationMapper.selectById(id);
        if (existing == null) {
            throw new BizException(404, "工位不存在");
        }
        if (workstationMapper.countActiveWorkOrders(id) > 0
                || workstationMapper.countActiveDevices(id) > 0
                || workstationMapper.countActiveSchedules(id) > 0) {
            throw new BizException(400, "该工位已关联工单、设备或排产计划，无法删除");
        }
        workstationMapper.deleteById(id);
        log.info("Workstation deleted: {}", id);
    }

    @Override
    public Workstation getWorkstation(Long id) {
        return workstationMapper.selectById(id);
    }

    @Override
    public List<Workstation> listWorkstations() {
        return workstationMapper.selectList(
            new LambdaQueryWrapper<Workstation>()
                .eq(Workstation::getDeleted, 0)
                .orderByAsc(Workstation::getCreateTime)
                .orderByAsc(Workstation::getId)
        );
    }

    private void normalizeAndValidate(Workstation station) {
        if (station == null) {
            throw new BizException(400, "工位信息不能为空");
        }
        String code = trimToNull(station.getWorkstationCode());
        if (code == null) {
            throw new BizException(400, "工位编码不能为空");
        }
        if (code.length() > 50) {
            throw new BizException(400, "工位编码长度不能超过50个字符");
        }
        String name = trimToNull(station.getWorkstationName());
        if (name == null) {
            throw new BizException(400, "工位名称不能为空");
        }
        if (name.length() > 100) {
            throw new BizException(400, "工位名称长度不能超过100个字符");
        }
        if (station.getProductionLineId() == null) {
            throw new BizException(400, "所属生产线不能为空");
        }
        ProductionLine line = productionLineMapper.selectById(station.getProductionLineId());
        if (line == null || (line.getDeleted() != null && line.getDeleted() != 0)) {
            throw new BizException(400, "所属生产线不存在");
        }
        String status = trimToNull(station.getStatus());
        if (status == null) {
            status = "IDLE";
        }
        status = status.toUpperCase();
        if (!ALLOWED_STATUSES.contains(status)) {
            throw new BizException(400, "工位状态无效: " + status);
        }
        if (station.getCapacityPerHour() == null) {
            station.setCapacityPerHour(100);
        } else if (station.getCapacityPerHour() < 0) {
            throw new BizException(400, "每小时产能不能小于0");
        }
        if (station.getIsBottleneck() == null) {
            station.setIsBottleneck(0);
        } else if (station.getIsBottleneck() != 0 && station.getIsBottleneck() != 1) {
            throw new BizException(400, "是否瓶颈设备参数无效");
        }
        station.setWorkstationCode(code);
        station.setWorkstationName(name);
        station.setStatus(status);
    }

    private void ensureUniqueCode(String code, Long excludeId) {
        Long count = workstationMapper.selectCount(
            new LambdaQueryWrapper<Workstation>()
                .eq(Workstation::getWorkstationCode, code)
                .eq(Workstation::getDeleted, 0)
                .ne(excludeId != null, Workstation::getId, excludeId)
        );
        if (count != null && count > 0) {
            throw new BizException(400, "工位编码已存在: " + code);
        }
    }

    private String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
