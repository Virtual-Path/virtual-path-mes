package com.mes.workorder.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mes.common.exception.BizException;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import com.mes.workorder.dto.CreateWorkOrderDTO;
import com.mes.workorder.dto.MaintenanceProposalDTO;
import com.mes.workorder.entity.MaintenanceProposal;
import com.mes.workorder.entity.WorkOrder;
import com.mes.workorder.mapper.MaintenanceProposalMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Predictive maintenance proposal workflow: proposal -> approve/reject -> work order.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MaintenanceProposalService {

    private final MaintenanceProposalMapper proposalMapper;
    private final WorkOrderService workOrderService;
    private final AuditService auditService;

    public List<MaintenanceProposal> list(String status) {
        LambdaQueryWrapper<MaintenanceProposal> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(MaintenanceProposal::getDeleted, 0);
        if (StringUtils.hasText(status)) {
            wrapper.eq(MaintenanceProposal::getStatus, status.trim().toUpperCase());
        }
        wrapper.orderByDesc(MaintenanceProposal::getCreateTime).orderByDesc(MaintenanceProposal::getId);
        return proposalMapper.selectList(wrapper);
    }

    @Transactional(rollbackFor = Exception.class)
    public MaintenanceProposal create(MaintenanceProposalDTO dto) {
        if (dto == null || !StringUtils.hasText(dto.getDeviceCode())) {
            throw new BizException(400, "设备编码不能为空");
        }
        String severity = StringUtils.hasText(dto.getSeverity()) ? dto.getSeverity().trim().toUpperCase() : "MEDIUM";
        if (!List.of("LOW", "MEDIUM", "HIGH").contains(severity)) {
            throw new BizException(400, "严重级别只支持 LOW/MEDIUM/HIGH");
        }
        MaintenanceProposal proposal = new MaintenanceProposal();
        proposal.setDeviceCode(dto.getDeviceCode().trim());
        proposal.setDeviceName(trimToNull(dto.getDeviceName()));
        proposal.setTitle(dto.getTitle() == null ? "" : dto.getTitle().trim());
        proposal.setDescription(trimToNull(dto.getDescription()));
        proposal.setSeverity(severity);
        proposal.setSuggestedAction(trimToNull(dto.getSuggestedAction()));
        proposal.setStatus("PENDING");
        proposal.setCreateBy(UserContext.getUserId());
        proposal.setDeleted(0);
        proposalMapper.insert(proposal);
        auditService.record("maintenance.proposal.create", "maintenance_proposal", String.valueOf(proposal.getId()),
                "SUCCESS", Map.of("deviceCode", proposal.getDeviceCode(), "severity", severity));
        return proposal;
    }

    @Transactional(rollbackFor = Exception.class)
    public MaintenanceProposal approve(Long id, String remark) {
        MaintenanceProposal proposal = requirePending(id);
        CreateWorkOrderDTO wo = new CreateWorkOrderDTO();
        String deviceLabel = StringUtils.hasText(proposal.getDeviceName())
                ? proposal.getDeviceName() : proposal.getDeviceCode();
        wo.setProductName(limit("设备维护 - " + deviceLabel, 100));
        wo.setProductModel(limit(proposal.getDeviceCode(), 100));
        wo.setPlanQuantity(1);
        wo.setPriority("HIGH".equalsIgnoreCase(proposal.getSeverity()) ? "HIGH" : "MEDIUM");
        String remarkText = "预测性维护建议: " + proposal.getTitle();
        if (StringUtils.hasText(proposal.getDescription())) {
            remarkText += "\n" + proposal.getDescription();
        }
        if (StringUtils.hasText(proposal.getSuggestedAction())) {
            remarkText += "\n建议措施: " + proposal.getSuggestedAction();
        }
        wo.setRemark(limit(remarkText, 500));
        WorkOrder created = workOrderService.create(wo);

        proposal.setStatus("APPROVED");
        proposal.setWorkOrderId(created.getId());
        proposal.setDecidedBy(UserContext.getUserId());
        proposal.setDecidedAt(LocalDateTime.now());
        proposal.setDecisionRemark(trimToNull(remark));
        proposalMapper.updateById(proposal);
        auditService.record("maintenance.proposal.approve", "maintenance_proposal", String.valueOf(id),
                "SUCCESS", Map.of("workOrderId", String.valueOf(created.getId()),
                        "deviceCode", proposal.getDeviceCode() == null ? "" : proposal.getDeviceCode()));
        return proposal;
    }

    @Transactional(rollbackFor = Exception.class)
    public MaintenanceProposal reject(Long id, String remark) {
        MaintenanceProposal proposal = requirePending(id);
        proposal.setStatus("REJECTED");
        proposal.setDecidedBy(UserContext.getUserId());
        proposal.setDecidedAt(LocalDateTime.now());
        proposal.setDecisionRemark(trimToNull(remark));
        proposalMapper.updateById(proposal);
        auditService.record("maintenance.proposal.reject", "maintenance_proposal", String.valueOf(id),
                "SUCCESS", Map.of("deviceCode", proposal.getDeviceCode() == null ? "" : proposal.getDeviceCode()));
        return proposal;
    }

    private MaintenanceProposal requirePending(Long id) {
        if (id == null) {
            throw new BizException(400, "建议 ID 不能为空");
        }
        MaintenanceProposal proposal = proposalMapper.selectById(id);
        if (proposal == null || (proposal.getDeleted() != null && proposal.getDeleted() != 0)) {
            throw new BizException(404, "维护建议不存在");
        }
        if (!"PENDING".equals(proposal.getStatus())) {
            throw new BizException(400, "该维护建议已处理");
        }
        return proposal;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String limit(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
