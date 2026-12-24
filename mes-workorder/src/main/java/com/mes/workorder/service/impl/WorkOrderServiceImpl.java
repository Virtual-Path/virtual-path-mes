package com.mes.workorder.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.mes.common.entity.Bom;
import com.mes.common.entity.BomItem;
import com.mes.common.entity.Material;
import com.mes.common.exception.BizException;
import com.mes.common.exception.ErrorCode;
import com.mes.common.result.PageResult;
import com.mes.common.result.Result;
import com.mes.common.security.UserContext;
import com.mes.workorder.dto.CreateWorkOrderDTO;
import com.mes.workorder.dto.MaterialMovementDTO;
import com.mes.workorder.dto.SubmitReportDTO;
import com.mes.workorder.dto.UpdateWorkOrderDTO;
import com.mes.workorder.entity.InventoryRecord;
import com.mes.workorder.entity.InventoryTransactionRecord;
import com.mes.workorder.entity.WorkOrder;
import com.mes.workorder.entity.WorkOrderMaterialIssue;
import com.mes.workorder.entity.WorkReport;
import com.mes.workorder.enums.WorkOrderStatusEnum;
import com.mes.workorder.mapper.BomDataMapper;
import com.mes.workorder.mapper.BomItemDataMapper;
import com.mes.workorder.mapper.InventoryRecordMapper;
import com.mes.workorder.mapper.InventoryTransactionRecordMapper;
import com.mes.workorder.mapper.MaterialDataMapper;
import com.mes.workorder.mapper.WorkOrderMaterialIssueMapper;
import com.mes.workorder.mapper.WorkReportMapper;
import com.mes.workorder.service.WorkOrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.mes.workorder.mapper.WorkOrderMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkOrderServiceImpl extends ServiceImpl<WorkOrderMapper, WorkOrder> implements WorkOrderService {

    private final WorkReportMapper workReportMapper;
    private final WorkOrderMapper workOrderMapper;
    private final org.springframework.data.redis.core.StringRedisTemplate stringRedisTemplate;
    private final MaterialDataMapper materialDataMapper;
    private final BomDataMapper bomDataMapper;
    private final BomItemDataMapper bomItemDataMapper;
    private final InventoryRecordMapper inventoryRecordMapper;
    private final InventoryTransactionRecordMapper inventoryTransactionRecordMapper;
    private final WorkOrderMaterialIssueMapper workOrderMaterialIssueMapper;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.mes.common.service.OutboxService outboxService;

    private static final String ORDER_SEQ_KEY = "wo:seq";
    private static final java.time.format.DateTimeFormatter SEQ_FORMAT =
            java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkOrder create(CreateWorkOrderDTO dto) {
        WorkOrder workOrder = new WorkOrder();
        workOrder.setDeleted(0);
        String manualOrderNo = dto.getOrderNo() == null ? null : dto.getOrderNo().trim();
        if (manualOrderNo != null && !manualOrderNo.isEmpty()) {
            Long exists = workOrderMapper.selectCount(new LambdaQueryWrapper<WorkOrder>()
                    .eq(WorkOrder::getOrderNo, manualOrderNo)
                    .eq(WorkOrder::getDeleted, 0));
            if (exists != null && exists > 0) {
                throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "工单号 " + manualOrderNo + " 已存在");
            }
            workOrder.setOrderNo(manualOrderNo);
        } else {
            workOrder.setOrderNo(generateOrderNo());
        }
        ResolvedProductBom resolved = resolveProductBom(
                dto.getProductId(), dto.getBomId(), dto.getProductName(), dto.getProductModel());
        workOrder.setProductName(resolved.productName());
        workOrder.setProductModel(resolved.productModel());
        workOrder.setProductId(resolved.productId());
        workOrder.setBomId(resolved.bomId());
        workOrder.setFinishedStockPosted(0);
        workOrder.setPlanQuantity(dto.getPlanQuantity());
        workOrder.setCompletedQuantity(0);
        workOrder.setStatus(WorkOrderStatusEnum.CREATED.getCode());
        workOrder.setWorkstationId(dto.getWorkstationId());
        workOrder.setProcessTemplateId(dto.getProcessTemplateId());
        workOrder.setPriority(dto.getPriority() != null ? dto.getPriority() : "MEDIUM");
        workOrder.setPlannedStartTime(dto.getPlannedStartTime());
        workOrder.setPlannedEndTime(dto.getPlannedEndTime());
        workOrder.setRemark(dto.getRemark());
        workOrder.setCreateBy(getCurrentUserId());
        this.save(workOrder);
        publishWorkOrderEvent("workorder.created", workOrder);
        return workOrder;
    }

    private void publishWorkOrderEvent(String eventType, WorkOrder wo) {
        if (outboxService == null || wo == null) {
            return;
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("workOrderId", wo.getId() == null ? null : String.valueOf(wo.getId()));
            payload.put("orderNo", wo.getOrderNo());
            payload.put("status", wo.getStatus());
            payload.put("productName", wo.getProductName());
            payload.put("productModel", wo.getProductModel());
            payload.put("planQuantity", wo.getPlanQuantity());
            payload.put("completedQuantity", wo.getCompletedQuantity());
            payload.put("priority", wo.getPriority());
            if (outboxService != null) {
                outboxService.publish("mes-workorder", eventType, "workorder",
                        wo.getId() == null ? null : String.valueOf(wo.getId()), payload, null);
            }
        } catch (Exception e) {
            log.warn("Failed to publish {} event for work order {}: {}", eventType, wo.getOrderNo(), e.getMessage());
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void issue(Long id) {
        WorkOrder wo = getByIdOrThrow(id);
        transitionStatus(wo, WorkOrderStatusEnum.ISSUED);
        wo.setIssueBy(getCurrentUserId());
        
        var updateWrapper = new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<WorkOrder>()
                .set("status", wo.getStatus())
                .set("issue_by", wo.getIssueBy())
                .set("update_time", LocalDateTime.now())
                .eq("id", id);
        workOrderMapper.update(null, updateWrapper);
        wo.setStatus(WorkOrderStatusEnum.ISSUED.getCode());
        publishWorkOrderEvent("workorder.issued", wo);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void startProduction(Long id) {
        WorkOrder wo = getByIdOrThrow(id);
        transitionStatus(wo, WorkOrderStatusEnum.IN_PRODUCTION);
        
        var updateWrapper = new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<WorkOrder>()
                .set("status", wo.getStatus())
                .set("actual_start_time", LocalDateTime.now())
                .set("update_time", LocalDateTime.now())
                .eq("id", id);
        workOrderMapper.update(null, updateWrapper);
        wo.setStatus(WorkOrderStatusEnum.IN_PRODUCTION.getCode());
        publishWorkOrderEvent("workorder.started", wo);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void complete(Long id) {
        WorkOrder wo = getByIdOrThrow(id);
        if (!WorkOrderStatusEnum.IN_PRODUCTION.getCode().equals(wo.getStatus()) 
            && !WorkOrderStatusEnum.PENDING_QC.getCode().equals(wo.getStatus())) {
            throw new BizException(ErrorCode.WORKORDER_STATUS_ERROR.getCode(), "只有生产中或待质检状态的工单可以完成");
        }
        transitionStatus(wo, WorkOrderStatusEnum.COMPLETED);
        wo.setActualEndTime(LocalDateTime.now());
        updateById(wo);
        postFinishedGoods(wo);
        log.info("工单完成: id={}, orderNo={}", id, wo.getOrderNo());
        publishWorkOrderEvent("workorder.completed", wo);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void close(Long id) {
        WorkOrder wo = getByIdOrThrow(id);
        transitionStatus(wo, WorkOrderStatusEnum.CLOSED);
        updateById(wo);
        log.info("工单关闭: id={}, orderNo={}", id, wo.getOrderNo());
        publishWorkOrderEvent("workorder.closed", wo);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(Long id, UpdateWorkOrderDTO dto) {
        WorkOrder wo = getByIdOrThrow(id);
        boolean editing = dto.getProductName() != null || dto.getProductModel() != null
                || dto.getProductId() != null || dto.getBomId() != null
                || dto.getPlanQuantity() != null || dto.getWorkstationId() != null
                || dto.getProcessTemplateId() != null || dto.getPlannedStartTime() != null
                || dto.getPlannedEndTime() != null;
        if (editing && !WorkOrderStatusEnum.CREATED.getCode().equals(wo.getStatus())) {
            throw new BizException(ErrorCode.WORKORDER_STATUS_ERROR.getCode(), "仅已创建的工单可以编辑业务信息");
        }
        WorkOrderStatusEnum targetStatus = null;
        if (dto.getStatus() != null) {
            targetStatus = WorkOrderStatusEnum.valueOf(dto.getStatus());
            transitionStatus(wo, targetStatus);
        }
        if (dto.getPriority() != null) {
            wo.setPriority(dto.getPriority());
        }
        if (dto.getRemark() != null) {
            wo.setRemark(dto.getRemark());
        }
        if (dto.getProductId() != null || dto.getBomId() != null) {
            ResolvedProductBom resolved = resolveProductBom(
                    dto.getProductId(), dto.getBomId(), dto.getProductName(), dto.getProductModel());
            wo.setProductId(resolved.productId());
            wo.setBomId(resolved.bomId());
            wo.setProductName(resolved.productName());
            wo.setProductModel(resolved.productModel());
        } else {
            if (dto.getProductName() != null) {
                String name = trimToNull(dto.getProductName());
                if (name == null) {
                    throw new BizException(400, "产品名称不能为空");
                }
                if (name.length() > 100) {
                    throw new BizException(400, "产品名称长度不能超过100个字符");
                }
                wo.setProductName(name);
            }
            if (dto.getProductModel() != null) {
                String model = trimToNull(dto.getProductModel());
                if (model != null && model.length() > 100) {
                    throw new BizException(400, "产品型号长度不能超过100个字符");
                }
                wo.setProductModel(model);
            }
        }
        if (dto.getPlanQuantity() != null) {
            wo.setPlanQuantity(dto.getPlanQuantity());
        }
        if (dto.getWorkstationId() != null) {
            wo.setWorkstationId(dto.getWorkstationId());
        }
        if (dto.getProcessTemplateId() != null) {
            wo.setProcessTemplateId(dto.getProcessTemplateId());
        }
        if (dto.getPlannedStartTime() != null) {
            wo.setPlannedStartTime(dto.getPlannedStartTime());
        }
        if (dto.getPlannedEndTime() != null) {
            wo.setPlannedEndTime(dto.getPlannedEndTime());
        }
        boolean completedNow = targetStatus == WorkOrderStatusEnum.COMPLETED;
        if (completedNow) {
            wo.setActualEndTime(LocalDateTime.now());
        }
        updateById(wo);
        if (completedNow) {
            postFinishedGoods(wo);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkReport submitReport(SubmitReportDTO dto) {
        WorkOrder wo = getByIdOrThrow(dto.getWorkOrderId());
        if (!WorkOrderStatusEnum.IN_PRODUCTION.getCode().equals(wo.getStatus())) {
            throw new BizException(ErrorCode.WORKORDER_STATUS_ERROR.getCode(), "当前工单不在生产中，无法报工");
        }
        WorkReport report = new WorkReport();
        report.setWorkOrderId(dto.getWorkOrderId());
        report.setDeviceId(dto.getDeviceId());
        report.setOperatorId(getCurrentUserId());
        report.setReportQuantity(dto.getReportQuantity());
        report.setQualifiedQuantity(dto.getQualifiedQuantity() != null ? dto.getQualifiedQuantity() : dto.getReportQuantity());
        report.setDefectiveQuantity(dto.getDefectiveQuantity() != null ? dto.getDefectiveQuantity() : 0);
        report.setReportTime(LocalDateTime.now());
        report.setSnStart(dto.getSnStart());
        report.setSnEnd(dto.getSnEnd());
        report.setRemark(dto.getRemark());
        boolean auditRequired = Boolean.TRUE.equals(dto.getAuditRequired());
        report.setAuditStatus(auditRequired ? "PENDING" : "APPROVED");
        if (!auditRequired) {
            report.setAuditTime(LocalDateTime.now());
        }
        workReportMapper.insert(report);

        if (!auditRequired) {
            applyReportTotals(wo, dto.getReportQuantity());
        }
        if (outboxService != null) {
            try {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("reportId", String.valueOf(report.getId()));
                payload.put("workOrderId", String.valueOf(wo.getId()));
                payload.put("orderNo", wo.getOrderNo());
                payload.put("reportQuantity", report.getReportQuantity());
                payload.put("qualifiedQuantity", report.getQualifiedQuantity());
                payload.put("defectiveQuantity", report.getDefectiveQuantity());
                payload.put("auditStatus", report.getAuditStatus());
                outboxService.publish("mes-workorder", "workorder.report_submitted", "workreport",
                        String.valueOf(report.getId()), payload, null);
            } catch (Exception e) {
                log.warn("Failed to publish workorder.report_submitted: {}", e.getMessage());
            }
        }
        return report;
    }

    /** 将报工数量计入工单完成量，达到计划量时自动进入待质检状态 */
    private void applyReportTotals(WorkOrder wo, int reportQuantity) {
        // 原子更新已完成数量，避免并发报工时的读改写竞态（{0} 占位符参数化，杜绝拼接注入）
        var incrementWrapper = new com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper<WorkOrder>()
                .setSql("completed_quantity = completed_quantity + {0}", reportQuantity)
                .eq("id", wo.getId())
                .eq("deleted", 0);
        workOrderMapper.update(null, incrementWrapper);

        // 重新读取最新进度，判断是否达到计划量
        WorkOrder latest = getByIdOrThrow(wo.getId());
        if (latest.getCompletedQuantity() >= latest.getPlanQuantity()
                && WorkOrderStatusEnum.IN_PRODUCTION.getCode().equals(latest.getStatus())) {
            transitionStatus(latest, WorkOrderStatusEnum.PENDING_QC);
            updateById(latest);
        }
    }

    @Override
    public List<Map<String, Object>> listPendingReports() {
        LambdaQueryWrapper<WorkReport> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WorkReport::getAuditStatus, "PENDING")
                .orderByDesc(WorkReport::getReportTime);
        List<WorkReport> reports = workReportMapper.selectList(wrapper);
        List<Map<String, Object>> result = new ArrayList<>();
        for (WorkReport r : reports) {
            Map<String, Object> item = new HashMap<>();
            item.put("id", String.valueOf(r.getId()));
            item.put("workOrderId", r.getWorkOrderId() == null ? null : String.valueOf(r.getWorkOrderId()));
            item.put("reportQuantity", r.getReportQuantity());
            item.put("qualifiedQuantity", r.getQualifiedQuantity());
            item.put("defectiveQuantity", r.getDefectiveQuantity());
            item.put("reportTime", r.getReportTime());
            item.put("remark", r.getRemark());
            item.put("auditStatus", r.getAuditStatus());
            WorkOrder wo = r.getWorkOrderId() == null ? null : this.getById(r.getWorkOrderId());
            if (wo != null) {
                item.put("orderNo", wo.getOrderNo());
                item.put("productName", wo.getProductName());
                item.put("planQuantity", wo.getPlanQuantity());
                item.put("completedQuantity", wo.getCompletedQuantity());
                item.put("orderStatus", wo.getStatus());
            }
            result.add(item);
        }
        return result;
    }

    @Override
    public List<WorkReport> listReports(Long workOrderId) {
        getByIdOrThrow(workOrderId);
        LambdaQueryWrapper<WorkReport> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WorkReport::getWorkOrderId, workOrderId)
                .orderByDesc(WorkReport::getReportTime);
        return workReportMapper.selectList(wrapper);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkReport approveReport(Long reportId) {
        WorkReport report = workReportMapper.selectById(reportId);
        if (report == null) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "报工记录不存在");
        }
        if (!"PENDING".equals(report.getAuditStatus())) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "该报工记录已审核，请勿重复操作");
        }
        WorkOrder wo = getByIdOrThrow(report.getWorkOrderId());
        if (!WorkOrderStatusEnum.IN_PRODUCTION.getCode().equals(wo.getStatus())
                && !WorkOrderStatusEnum.PENDING_QC.getCode().equals(wo.getStatus())) {
            throw new BizException(ErrorCode.WORKORDER_STATUS_ERROR.getCode(), "当前工单状态不允许审核通过报工");
        }
        report.setAuditStatus("APPROVED");
        report.setAuditBy(getCurrentUserId());
        report.setAuditTime(LocalDateTime.now());
        report.setUpdateTime(LocalDateTime.now());
        workReportMapper.updateById(report);
        applyReportTotals(wo, report.getReportQuantity());
        log.info("报工审核通过: reportId={}, workOrderId={}, qty={}", reportId, report.getWorkOrderId(), report.getReportQuantity());
        return report;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public WorkReport rejectReport(Long reportId, String remark) {
        WorkReport report = workReportMapper.selectById(reportId);
        if (report == null) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "报工记录不存在");
        }
        if (!"PENDING".equals(report.getAuditStatus())) {
            throw new BizException(ErrorCode.PARAM_ERROR.getCode(), "该报工记录已审核，请勿重复操作");
        }
        report.setAuditStatus("REJECTED");
        report.setAuditRemark(remark == null ? null : remark.trim());
        report.setAuditBy(getCurrentUserId());
        report.setAuditTime(LocalDateTime.now());
        report.setUpdateTime(LocalDateTime.now());
        workReportMapper.updateById(report);
        log.info("报工审核驳回: reportId={}, remark={}", reportId, remark);
        return report;
    }

    @Override
    public PageResult<WorkOrder> queryPage(int current, int size, String status, String keyword) {
        LambdaQueryWrapper<WorkOrder> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(WorkOrder::getDeleted, 0);
        if (status != null && !status.isEmpty()) {
            wrapper.eq(WorkOrder::getStatus, status);
        }
        if (keyword != null && !keyword.isEmpty()) {
            wrapper.and(w -> w.like(WorkOrder::getOrderNo, keyword)
                    .or().like(WorkOrder::getProductName, keyword));
        }
        wrapper.orderByDesc(WorkOrder::getCreateTime);
        Page<WorkOrder> page = this.page(Page.of(current, size), wrapper);
        return PageResult.of(page.getTotal(), page.getRecords(), current, size);
    }

    private WorkOrder getByIdOrThrow(Long id) {
        WorkOrder wo = this.getById(id);
        if (wo == null) {
            throw new BizException(ErrorCode.WORKORDER_NOT_FOUND);
        }
        return wo;
    }

    private void transitionStatus(WorkOrder wo, WorkOrderStatusEnum target) {
        WorkOrderStatusEnum current = WorkOrderStatusEnum.valueOf(wo.getStatus());
        if (!current.canTransitionTo(target)) {
            throw new BizException(ErrorCode.WORKORDER_STATUS_ERROR.getCode(),
                    "不允许从" + current.getDesc() + "转换到" + target.getDesc());
        }
        wo.setStatus(target.getCode());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Result<Void> delete(Long id) {
        log.info("删除工单, id={}", id);
        WorkOrder order = getById(id);
        if (order == null) {
            log.warn("工单不存在, id={}", id);
            return Result.error("工单不存在");
        }

        String status = order.getStatus();
        log.info("工单状态: {}, orderNo: {}", status, order.getOrderNo());
        if (!WorkOrderStatusEnum.CREATED.getCode().equals(status) 
            && !WorkOrderStatusEnum.CLOSED.getCode().equals(status)) {
            log.warn("状态不正确无法删除, status={}", status);
            return Result.error("只有草稿或已关闭的工单可删除");
        }

        baseMapper.deleteById(id);
        log.info("删除成功, id={}", id);

        return Result.ok();
    }

    // ==================== BOM 关联、领料 / 退料与完工入库 ====================

    @Override
    public Map<String, Object> getMaterialRequirements(Long workOrderId) {
        WorkOrder wo = getByIdOrThrow(workOrderId);
        MaterialPlan plan = buildMaterialPlan(wo);
        return buildRequirementView(plan);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> issueMaterial(Long workOrderId, MaterialMovementDTO dto) {
        WorkOrder wo = getByIdOrThrow(workOrderId);
        if (!WorkOrderStatusEnum.ISSUED.getCode().equals(wo.getStatus())
                && !WorkOrderStatusEnum.IN_PRODUCTION.getCode().equals(wo.getStatus())) {
            throw new BizException(400, "只有已下发或生产中的工单可以领料");
        }
        BigDecimal quantity = validateMovement(dto);
        MaterialPlan plan = buildMaterialPlan(wo);
        if (plan.bom == null) {
            throw new BizException(400, "工单未关联 BOM，无法领料");
        }
        MaterialPlanLine line = plan.lines.stream()
                .filter(item -> item.inBom && item.materialId.equals(dto.getMaterialId()))
                .findFirst()
                .orElseThrow(() -> new BizException(400, "物料不在该工单的 BOM 需求中"));
        if (line.requiredQuantity.signum() <= 0) {
            throw new BizException(400, "该物料在工单 BOM 中没有需求");
        }
        if (line.remainingQuantity.signum() <= 0) {
            throw new BizException(400, "该物料已达到领料需求，无需继续领料");
        }
        if (quantity.compareTo(line.remainingQuantity) > 0) {
            throw new BizException(400, "领料数量超过剩余需求: " + formatQty(line.remainingQuantity) + " " + safeUnit(line.unit));
        }

        List<InventoryRecord> stocks = findStocks(dto.getMaterialId(), dto);
        BigDecimal totalAvailable = stocks.stream().map(this::availableOf).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (quantity.compareTo(totalAvailable) > 0) {
            throw new BizException(400, "可用库存不足，当前可用 " + formatQty(totalAvailable) + " " + safeUnit(line.unit)
                    + "，本次领料 " + formatQty(quantity));
        }

        BigDecimal remainingToTake = quantity;
        LocalDateTime now = LocalDateTime.now();
        String remark = hasText(dto.getRemark()) ? dto.getRemark().trim() : "工单领料 " + wo.getOrderNo();
        for (InventoryRecord stock : stocks) {
            if (remainingToTake.signum() <= 0) {
                break;
            }
            BigDecimal available = availableOf(stock);
            if (available.signum() <= 0) {
                continue;
            }
            BigDecimal take = available.min(remainingToTake);
            int updated = inventoryRecordMapper.update(null, new LambdaUpdateWrapper<InventoryRecord>()
                    .setSql("quantity = quantity - {0}", take)
                    .set(InventoryRecord::getLastTransactionTime, now)
                    .eq(InventoryRecord::getId, stock.getId())
                    .ge(InventoryRecord::getAvailableQuantity, take));
            if (updated == 0) {
                throw new BizException(400, "库存可用量不足或已被其他操作修改，请重试");
            }
            InventoryRecord latest = inventoryRecordMapper.selectById(stock.getId());
            BigDecimal balanceAfter = latest != null && latest.getQuantity() != null
                    ? latest.getQuantity()
                    : nz(stock.getQuantity()).subtract(take);
            insertInventoryTransaction(stock.getMaterialId(), "ISSUE", take.negate(), balanceAfter,
                    stock.getBatchNo(), wo, remark);
            remainingToTake = remainingToTake.subtract(take);
        }
        if (remainingToTake.signum() > 0) {
            throw new BizException(400, "库存可用量不足，领料失败");
        }
        upsertMaterialIssue(wo, line, quantity, false);
        log.info("工单领料: orderNo={}, materialId={}, quantity={}", wo.getOrderNo(), dto.getMaterialId(), quantity);
        return buildRequirementView(buildMaterialPlan(wo));
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> returnMaterial(Long workOrderId, MaterialMovementDTO dto) {
        WorkOrder wo = getByIdOrThrow(workOrderId);
        if (!WorkOrderStatusEnum.ISSUED.getCode().equals(wo.getStatus())
                && !WorkOrderStatusEnum.IN_PRODUCTION.getCode().equals(wo.getStatus())
                && !WorkOrderStatusEnum.PENDING_QC.getCode().equals(wo.getStatus())) {
            throw new BizException(400, "只有已下发、生产中或待质检的工单可以退料");
        }
        BigDecimal quantity = validateMovement(dto);
        MaterialPlan plan = buildMaterialPlan(wo);
        MaterialPlanLine line = plan.lines.stream()
                .filter(item -> item.materialId.equals(dto.getMaterialId()))
                .findFirst()
                .orElseThrow(() -> new BizException(400, "该物料没有领料记录，无法退料"));
        if (quantity.compareTo(line.netIssuedQuantity) > 0) {
            throw new BizException(400, "退料数量不能超过净领料数量: " + formatQty(line.netIssuedQuantity) + " " + safeUnit(line.unit));
        }

        List<InventoryRecord> stocks = findStocks(dto.getMaterialId(), dto);
        LocalDateTime now = LocalDateTime.now();
        String remark = hasText(dto.getRemark()) ? dto.getRemark().trim() : "工单退料 " + wo.getOrderNo();
        InventoryRecord target;
        BigDecimal balanceAfter;
        if (!stocks.isEmpty()) {
            target = stocks.get(0);
            int updated = inventoryRecordMapper.update(null, new LambdaUpdateWrapper<InventoryRecord>()
                    .setSql("quantity = quantity + {0}", quantity)
                    .set(InventoryRecord::getLastTransactionTime, now)
                    .eq(InventoryRecord::getId, target.getId()));
            if (updated == 0) {
                throw new BizException(400, "退料入库失败，请重试");
            }
            InventoryRecord latest = inventoryRecordMapper.selectById(target.getId());
            balanceAfter = latest != null && latest.getQuantity() != null
                    ? latest.getQuantity()
                    : nz(target.getQuantity()).add(quantity);
            target = latest != null ? latest : target;
        } else {
            String warehouse = hasText(dto.getWarehouse()) ? dto.getWarehouse().trim() : "主仓库";
            String batchNo = hasText(dto.getBatchNo()) ? dto.getBatchNo().trim() : "DEFAULT";
            InventoryRecord created = new InventoryRecord();
            created.setMaterialId(dto.getMaterialId());
            created.setWarehouse(warehouse);
            created.setBatchNo(batchNo);
            created.setQuantity(quantity);
            created.setLockedQuantity(BigDecimal.ZERO);
            created.setLastTransactionTime(now);
            created.setUpdateTime(now);
            inventoryRecordMapper.insert(created);
            target = created;
            balanceAfter = quantity;
        }
        insertInventoryTransaction(dto.getMaterialId(), "RETURN", quantity, balanceAfter,
                target.getBatchNo(), wo, remark);
        upsertMaterialIssue(wo, line, quantity, true);
        log.info("工单退料: orderNo={}, materialId={}, quantity={}", wo.getOrderNo(), dto.getMaterialId(), quantity);
        return buildRequirementView(buildMaterialPlan(wo));
    }

    private BigDecimal validateMovement(MaterialMovementDTO dto) {
        if (dto == null || dto.getMaterialId() == null) {
            throw new BizException(400, "物料ID不能为空");
        }
        if (dto.getQuantity() == null || dto.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
            throw new BizException(400, "数量必须大于0");
        }
        if (dto.getQuantity().stripTrailingZeros().scale() > 4) {
            throw new BizException(400, "数量最多支持4位小数");
        }
        return dto.getQuantity();
    }

    private ResolvedProductBom resolveProductBom(Long productId, Long bomId, String productName, String productModel) {
        Material product = null;
        Bom bom = null;
        if (bomId != null) {
            bom = bomDataMapper.selectById(bomId);
            if (bom == null || (bom.getDeleted() != null && bom.getDeleted() != 0)) {
                throw new BizException(400, "BOM不存在: id=" + bomId);
            }
            if (productId == null) {
                productId = bom.getProductId();
            } else if (!productId.equals(bom.getProductId())) {
                throw new BizException(400, "所选 BOM 与产品物料不匹配");
            }
        }
        if (productId != null) {
            product = materialDataMapper.selectById(productId);
            if (product == null || (product.getDeleted() != null && product.getDeleted() != 0)) {
                throw new BizException(400, "产品物料不存在: id=" + productId);
            }
            if (bomId == null) {
                List<Bom> candidates = bomDataMapper.selectList(new LambdaQueryWrapper<Bom>()
                        .eq(Bom::getProductId, productId)
                        .eq(Bom::getDeleted, 0)
                        .orderByDesc(Bom::getUpdateTime)
                        .orderByDesc(Bom::getId));
                if (candidates != null && !candidates.isEmpty()) {
                    bom = pickPreferredBom(candidates);
                    bomId = bom.getId();
                }
            }
        }
        String name = trimToNull(productName);
        if (name == null && product != null) {
            name = trimToNull(product.getMaterialName());
        }
        String model = trimToNull(productModel);
        if (model == null && product != null) {
            model = trimToNull(product.getSpec());
        }
        if (name == null) {
            throw new BizException(400, "产品名称不能为空");
        }
        if (name.length() > 100) {
            throw new BizException(400, "产品名称长度不能超过100个字符");
        }
        if (model != null && model.length() > 100) {
            throw new BizException(400, "产品型号长度不能超过100个字符");
        }
        return new ResolvedProductBom(productId, bomId, name, model);
    }

    private Bom pickPreferredBom(List<Bom> candidates) {
        Bom best = candidates.get(0);
        int bestScore = bomStatusScore(best.getStatus());
        for (Bom candidate : candidates) {
            int score = bomStatusScore(candidate.getStatus());
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    private int bomStatusScore(String status) {
        if (status == null) {
            return 0;
        }
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "PUBLISHED" -> 4;
            case "RELEASED" -> 3;
            case "VALIDATED" -> 2;
            case "DRAFT" -> 1;
            default -> 0;
        };
    }

    private MaterialPlan buildMaterialPlan(WorkOrder wo) {
        MaterialPlan plan = new MaterialPlan();
        plan.workOrder = wo;
        if (wo.getBomId() != null) {
            Bom bom = bomDataMapper.selectById(wo.getBomId());
            if (bom != null && (bom.getDeleted() == null || bom.getDeleted() == 0)) {
                plan.bom = bom;
            }
        }
        List<BomItem> bomItems = List.of();
        if (plan.bom != null && plan.bom.getId() != null) {
            bomItems = bomItemDataMapper.selectList(new LambdaQueryWrapper<BomItem>()
                    .eq(BomItem::getBomId, plan.bom.getId())
                    .eq(BomItem::getDeleted, 0)
                    .orderByAsc(BomItem::getSequence)
                    .orderByAsc(BomItem::getId));
        }
        List<WorkOrderMaterialIssue> issueRows = workOrderMaterialIssueMapper.selectList(
                new LambdaQueryWrapper<WorkOrderMaterialIssue>()
                        .eq(WorkOrderMaterialIssue::getWorkOrderId, wo.getId()));
        Map<Long, WorkOrderMaterialIssue> issueByMaterial = new HashMap<>();
        for (WorkOrderMaterialIssue row : issueRows) {
            if (row.getMaterialId() != null) {
                issueByMaterial.put(row.getMaterialId(), row);
            }
        }

        BigDecimal planQty = BigDecimal.valueOf(wo.getPlanQuantity() == null ? 0 : wo.getPlanQuantity());
        BigDecimal bomQty = plan.bom != null && plan.bom.getProductQuantity() != null
                && plan.bom.getProductQuantity().compareTo(BigDecimal.ZERO) > 0
                ? plan.bom.getProductQuantity() : BigDecimal.ONE;
        Map<Long, BigDecimal> requiredByMaterial = new LinkedHashMap<>();
        Map<Long, String> bomUnitByMaterial = new HashMap<>();
        Set<Long> bomMaterialIds = new HashSet<>();
        for (BomItem item : bomItems) {
            if (item.getMaterialId() == null || item.getQuantity() == null
                    || item.getQuantity().compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }
            bomMaterialIds.add(item.getMaterialId());
            BigDecimal scrapRate = nz(item.getScrapRate()).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP);
            BigDecimal required = item.getQuantity()
                    .multiply(planQty)
                    .divide(bomQty, 6, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.ONE.add(scrapRate))
                    .setScale(4, RoundingMode.HALF_UP);
            requiredByMaterial.merge(item.getMaterialId(), required, BigDecimal::add);
            String unit = trimToNull(item.getUnit());
            if (unit != null) {
                bomUnitByMaterial.putIfAbsent(item.getMaterialId(), unit);
            }
        }
        // 已领料但已从当前 BOM 中移除的物料也要展示，便于退料
        for (WorkOrderMaterialIssue issue : issueRows) {
            if (issue.getMaterialId() != null && !requiredByMaterial.containsKey(issue.getMaterialId())) {
                requiredByMaterial.put(issue.getMaterialId(), BigDecimal.ZERO);
            }
        }

        Set<Long> materialIds = new LinkedHashSet<>(requiredByMaterial.keySet());
        Map<Long, Material> materialMap = new HashMap<>();
        if (!materialIds.isEmpty()) {
            List<Material> materials = materialDataMapper.selectBatchIds(materialIds);
            if (materials != null) {
                for (Material material : materials) {
                    if (material != null && material.getId() != null) {
                        materialMap.put(material.getId(), material);
                    }
                }
            }
        }

        Map<Long, BigDecimal> availableByMaterial = new HashMap<>();
        if (!materialIds.isEmpty()) {
            List<InventoryRecord> invRows = inventoryRecordMapper.selectList(
                    new LambdaQueryWrapper<InventoryRecord>().in(InventoryRecord::getMaterialId, materialIds));
            for (InventoryRecord inv : invRows) {
                if (inv.getMaterialId() == null) {
                    continue;
                }
                availableByMaterial.merge(inv.getMaterialId(), availableOf(inv), BigDecimal::add);
            }
        }

        for (Map.Entry<Long, BigDecimal> entry : requiredByMaterial.entrySet()) {
            Long materialId = entry.getKey();
            Material material = materialMap.get(materialId);
            WorkOrderMaterialIssue issue = issueByMaterial.get(materialId);
            MaterialPlanLine line = new MaterialPlanLine();
            line.materialId = materialId;
            line.materialCode = material == null ? null : material.getMaterialCode();
            line.materialName = material == null ? null : material.getMaterialName();
            String unit = material != null ? trimToNull(material.getUnit()) : null;
            if (unit == null && issue != null) {
                unit = trimToNull(issue.getUnit());
            }
            if (unit == null) {
                unit = bomUnitByMaterial.get(materialId);
            }
            line.unit = unit == null ? "" : unit;
            line.requiredQuantity = entry.getValue().setScale(4, RoundingMode.HALF_UP);
            line.totalIssuedQuantity = issue == null ? BigDecimal.ZERO : nz(issue.getIssuedQuantity());
            line.returnedQuantity = issue == null ? BigDecimal.ZERO : nz(issue.getReturnedQuantity());
            line.netIssuedQuantity = line.totalIssuedQuantity.subtract(line.returnedQuantity).max(BigDecimal.ZERO);
            line.remainingQuantity = line.requiredQuantity.subtract(line.netIssuedQuantity).max(BigDecimal.ZERO);
            line.availableQuantity = availableByMaterial.getOrDefault(materialId, BigDecimal.ZERO);
            line.inBom = bomMaterialIds.contains(materialId);
            line.sufficient = line.availableQuantity.compareTo(line.remainingQuantity) >= 0;
            plan.lines.add(line);
        }
        return plan;
    }

    private Map<String, Object> buildRequirementView(MaterialPlan plan) {
        WorkOrder wo = plan.workOrder;
        List<Map<String, Object>> items = new ArrayList<>();
        int pendingItems = 0;
        int shortageItems = 0;
        int issuedItems = 0;
        for (MaterialPlanLine line : plan.lines) {
            if (line.remainingQuantity.signum() > 0) {
                pendingItems++;
            } else {
                issuedItems++;
            }
            if (line.remainingQuantity.signum() > 0 && !line.sufficient) {
                shortageItems++;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("materialId", String.valueOf(line.materialId));
            item.put("materialCode", line.materialCode);
            item.put("materialName", line.materialName);
            item.put("unit", line.unit);
            item.put("requiredQuantity", line.requiredQuantity);
            item.put("issuedQuantity", line.netIssuedQuantity);
            item.put("totalIssuedQuantity", line.totalIssuedQuantity);
            item.put("returnedQuantity", line.returnedQuantity);
            item.put("remainingQuantity", line.remainingQuantity);
            item.put("availableQuantity", line.availableQuantity);
            item.put("inBom", line.inBom);
            item.put("sufficient", line.sufficient);
            items.add(item);
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalItems", plan.lines.size());
        summary.put("pendingItems", pendingItems);
        summary.put("issuedItems", issuedItems);
        summary.put("shortageItems", shortageItems);

        Map<String, Object> view = new LinkedHashMap<>();
        view.put("workOrderId", wo.getId() == null ? null : String.valueOf(wo.getId()));
        view.put("orderNo", wo.getOrderNo());
        view.put("status", wo.getStatus());
        view.put("productId", wo.getProductId() == null ? null : String.valueOf(wo.getProductId()));
        view.put("bomId", wo.getBomId() == null ? null : String.valueOf(wo.getBomId()));
        view.put("bomCode", plan.bom == null ? null : plan.bom.getBomCode());
        view.put("bomName", plan.bom == null ? null : plan.bom.getBomName());
        view.put("hasBom", plan.bom != null);
        view.put("canIssue", WorkOrderStatusEnum.ISSUED.getCode().equals(wo.getStatus())
                || WorkOrderStatusEnum.IN_PRODUCTION.getCode().equals(wo.getStatus()));
        view.put("canReturn", WorkOrderStatusEnum.ISSUED.getCode().equals(wo.getStatus())
                || WorkOrderStatusEnum.IN_PRODUCTION.getCode().equals(wo.getStatus())
                || WorkOrderStatusEnum.PENDING_QC.getCode().equals(wo.getStatus()));
        view.put("finishedStockPosted", wo.getFinishedStockPosted() != null && wo.getFinishedStockPosted() == 1);
        view.put("summary", summary);
        view.put("items", items);
        return view;
    }

    private List<InventoryRecord> findStocks(Long materialId, MaterialMovementDTO dto) {
        if (dto.getInventoryId() != null) {
            InventoryRecord record = inventoryRecordMapper.selectById(dto.getInventoryId());
            if (record == null || record.getMaterialId() == null || !record.getMaterialId().equals(materialId)) {
                throw new BizException(400, "库存记录不存在或不属于该物料");
            }
            return List.of(record);
        }
        LambdaQueryWrapper<InventoryRecord> query = new LambdaQueryWrapper<InventoryRecord>()
                .eq(InventoryRecord::getMaterialId, materialId);
        if (hasText(dto.getWarehouse())) {
            query.eq(InventoryRecord::getWarehouse, dto.getWarehouse().trim());
        }
        if (hasText(dto.getBatchNo())) {
            query.eq(InventoryRecord::getBatchNo, dto.getBatchNo().trim());
        }
        query.orderByAsc(InventoryRecord::getId);
        List<InventoryRecord> records = inventoryRecordMapper.selectList(query);
        return records == null ? List.of() : records;
    }

    private void upsertMaterialIssue(WorkOrder wo, MaterialPlanLine line, BigDecimal quantity, boolean isReturn) {
        WorkOrderMaterialIssue existing = workOrderMaterialIssueMapper.selectOne(
                new LambdaQueryWrapper<WorkOrderMaterialIssue>()
                        .eq(WorkOrderMaterialIssue::getWorkOrderId, wo.getId())
                        .eq(WorkOrderMaterialIssue::getMaterialId, line.materialId)
                        .last("LIMIT 1"));
        LocalDateTime now = LocalDateTime.now();
        if (existing == null) {
            WorkOrderMaterialIssue record = new WorkOrderMaterialIssue();
            record.setWorkOrderId(wo.getId());
            record.setMaterialId(line.materialId);
            record.setRequiredQuantity(line.requiredQuantity);
            record.setIssuedQuantity(isReturn ? BigDecimal.ZERO : quantity);
            record.setReturnedQuantity(isReturn ? quantity : BigDecimal.ZERO);
            record.setUnit(line.unit);
            record.setCreateTime(now);
            record.setUpdateTime(now);
            workOrderMaterialIssueMapper.insert(record);
            return;
        }
        if (isReturn) {
            existing.setReturnedQuantity(nz(existing.getReturnedQuantity()).add(quantity));
        } else {
            existing.setIssuedQuantity(nz(existing.getIssuedQuantity()).add(quantity));
        }
        existing.setRequiredQuantity(line.requiredQuantity);
        existing.setUnit(line.unit);
        existing.setUpdateTime(now);
        workOrderMaterialIssueMapper.updateById(existing);
    }

    private void insertInventoryTransaction(Long materialId, String transactionType, BigDecimal quantity,
                                            BigDecimal balanceAfter, String batchNo, WorkOrder wo, String remark) {
        InventoryTransactionRecord tx = new InventoryTransactionRecord();
        tx.setTransactionNo(generateTransactionNo());
        tx.setMaterialId(materialId);
        tx.setTransactionType(transactionType);
        tx.setQuantity(quantity);
        tx.setBalanceAfter(balanceAfter);
        tx.setBatchNo(batchNo);
        tx.setReferenceType("WORK_ORDER");
        tx.setReferenceId(wo.getId());
        String safeRemark = remark == null ? null : remark.trim();
        if (safeRemark != null && safeRemark.length() > 500) {
            safeRemark = safeRemark.substring(0, 500);
        }
        tx.setRemark(safeRemark);
        tx.setCreateBy(getCurrentUserId());
        tx.setCreateTime(LocalDateTime.now());
        inventoryTransactionRecordMapper.insert(tx);
    }

    private String generateTransactionNo() {
        String datePart = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        String rand = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(Locale.ROOT);
        return "TX" + datePart + rand;
    }

    private void postFinishedGoods(WorkOrder wo) {
        if (wo.getProductId() == null || (wo.getFinishedStockPosted() != null && wo.getFinishedStockPosted() == 1)) {
            return;
        }
        int completed = wo.getCompletedQuantity() == null ? 0 : wo.getCompletedQuantity();
        if (completed <= 0) {
            return;
        }
        Material product = materialDataMapper.selectById(wo.getProductId());
        if (product == null || (product.getDeleted() != null && product.getDeleted() != 0)) {
            throw new BizException(400, "工单关联的产品物料不存在，无法办理完工入库");
        }
        String warehouse = "主仓库";
        String batchNo = "FINISHED";
        BigDecimal add = BigDecimal.valueOf(completed);
        LocalDateTime now = LocalDateTime.now();
        InventoryRecord stock = inventoryRecordMapper.selectOne(new LambdaQueryWrapper<InventoryRecord>()
                .eq(InventoryRecord::getMaterialId, wo.getProductId())
                .eq(InventoryRecord::getWarehouse, warehouse)
                .eq(InventoryRecord::getBatchNo, batchNo)
                .last("LIMIT 1"));
        BigDecimal balanceAfter;
        if (stock == null) {
            InventoryRecord record = new InventoryRecord();
            record.setMaterialId(wo.getProductId());
            record.setWarehouse(warehouse);
            record.setBatchNo(batchNo);
            record.setQuantity(add);
            record.setLockedQuantity(BigDecimal.ZERO);
            record.setLastTransactionTime(now);
            record.setUpdateTime(now);
            inventoryRecordMapper.insert(record);
            balanceAfter = add;
        } else {
            int updated = inventoryRecordMapper.update(null, new LambdaUpdateWrapper<InventoryRecord>()
                    .setSql("quantity = quantity + {0}", add)
                    .set(InventoryRecord::getLastTransactionTime, now)
                    .eq(InventoryRecord::getId, stock.getId()));
            if (updated == 0) {
                throw new BizException(400, "成品入库失败，请重试");
            }
            InventoryRecord latest = inventoryRecordMapper.selectById(stock.getId());
            balanceAfter = latest != null && latest.getQuantity() != null
                    ? latest.getQuantity()
                    : nz(stock.getQuantity()).add(add);
        }
        insertInventoryTransaction(wo.getProductId(), "RECEIVE", add, balanceAfter, batchNo,
                wo, "工单完工入库 " + wo.getOrderNo());
        wo.setFinishedStockPosted(1);
        updateById(wo);
        log.info("工单完工入库: orderNo={}, productId={}, quantity={}", wo.getOrderNo(), wo.getProductId(), completed);
    }

    private BigDecimal availableOf(InventoryRecord stock) {
        if (stock == null) {
            return BigDecimal.ZERO;
        }
        if (stock.getAvailableQuantity() != null) {
            return stock.getAvailableQuantity().max(BigDecimal.ZERO);
        }
        return nz(stock.getQuantity()).subtract(nz(stock.getLockedQuantity())).max(BigDecimal.ZERO);
    }

    private BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String formatQty(BigDecimal value) {
        if (value == null) {
            return "0";
        }
        return value.stripTrailingZeros().toPlainString();
    }

    private String safeUnit(String unit) {
        return unit == null || unit.isBlank() ? "" : unit;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private record ResolvedProductBom(Long productId, Long bomId, String productName, String productModel) {
    }

    private static final class MaterialPlan {
        private WorkOrder workOrder;
        private Bom bom;
        private final List<MaterialPlanLine> lines = new ArrayList<>();
    }

    private static final class MaterialPlanLine {
        private Long materialId;
        private String materialCode;
        private String materialName;
        private String unit;
        private BigDecimal requiredQuantity;
        private BigDecimal totalIssuedQuantity;
        private BigDecimal returnedQuantity;
        private BigDecimal netIssuedQuantity;
        private BigDecimal remainingQuantity;
        private BigDecimal availableQuantity;
        private boolean inBom;
        private boolean sufficient;
    }

    private String generateOrderNo() {
        // 优先使用Redis自增序列保证并发唯一（带日期前缀，可读性好）
        try {
            Long seq = stringRedisTemplate.opsForValue().increment(ORDER_SEQ_KEY);
            if (seq != null) {
                return "WO" + LocalDateTime.now().format(SEQ_FORMAT) + String.format("%04d", seq % 10000);
            }
        } catch (Exception e) {
            log.warn("Redis生成工单号失败，降级为时间戳: {}", e.getMessage());
        }
        return "WO" + System.currentTimeMillis();
    }

    private Long getCurrentUserId() {
        Long userId = com.mes.common.security.UserContext.getUserId();
        return userId != null ? userId : 1L;
    }
}
