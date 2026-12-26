package com.mes.workorder.controller;

import com.mes.common.result.PageResult;
import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.workorder.dto.CreateWorkOrderDTO;
import com.mes.workorder.dto.MaterialMovementDTO;
import com.mes.workorder.dto.SubmitReportDTO;
import com.mes.workorder.dto.UpdateWorkOrderDTO;
import com.mes.workorder.entity.WorkOrder;
import com.mes.workorder.entity.WorkReport;
import com.mes.workorder.service.WorkOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/workorder")
@RequiredArgsConstructor
@Tag(name = "工单管理", description = "工单CRUD、状态流转、报工接口")
public class WorkOrderController {

    private final WorkOrderService workOrderService;

    @PostMapping
    @Operation(summary = "创建工单")
    @RequirePermission("workorder:create")
    public Result<WorkOrder> create(@Valid @RequestBody CreateWorkOrderDTO dto) {
        log.info("收到创建工单请求: productName={}, productModel={}, planQuantity={}, workstationId={}, processTemplateId={}",
                dto.getProductName(), dto.getProductModel(), dto.getPlanQuantity(), dto.getWorkstationId(), dto.getProcessTemplateId());
        return Result.ok(workOrderService.create(dto));
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询工单详情")
    @RequirePermission("workorder:view")
    public Result<WorkOrder> detail(@PathVariable Long id) {
        WorkOrder order = workOrderService.getById(id);
        if (order == null) {
            return Result.fail(404, "工单不存在");
        }
        return Result.ok(order);
    }

    @PutMapping("/{id}")
    @Operation(summary = "更新工单")
    @RequirePermission("workorder:edit")
    public Result<Void> update(@PathVariable Long id, @RequestBody UpdateWorkOrderDTO dto) {
        workOrderService.updateStatus(id, dto);
        return Result.ok();
    }

    @PostMapping("/{id}/issue")
    @Operation(summary = "下发工单")
    @RequirePermission("workorder:edit")
    public Result<Void> issue(@PathVariable Long id) {
        workOrderService.issue(id);
        return Result.ok();
    }

    @PostMapping("/{id}/start")
    @Operation(summary = "开始生产")
    @RequirePermission("workorder:edit")
    public Result<Void> start(@PathVariable Long id) {
        workOrderService.startProduction(id);
        return Result.ok();
    }

    @PostMapping("/{id}/complete")
    @Operation(summary = "完成工单")
    @RequirePermission("workorder:edit")
    public Result<Void> complete(@PathVariable Long id) {
        workOrderService.complete(id);
        return Result.ok();
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "关闭工单")
    @RequirePermission("workorder:edit")
    public Result<Void> close(@PathVariable Long id) {
        workOrderService.close(id);
        return Result.ok();
    }

    @PostMapping("/report")
    @Operation(summary = "提交报工")
    @RequirePermission("workorder:edit")
    public Result<WorkReport> submitReport(@Valid @RequestBody SubmitReportDTO dto) {
        return Result.ok(workOrderService.submitReport(dto));
    }

    @GetMapping("/{id}/reports")
    @Operation(summary = "查询工单报工记录")
    @RequirePermission("workorder:view")
    public Result<List<WorkReport>> reports(@PathVariable Long id) {
        return Result.ok(workOrderService.listReports(id));
    }

    @GetMapping("/{id}/materials")
    @Operation(summary = "查询工单物料需求与领料进度")
    @RequirePermission("workorder:view")
    public Result<Map<String, Object>> materials(@PathVariable Long id) {
        return Result.ok(workOrderService.getMaterialRequirements(id));
    }

    @PostMapping("/{id}/materials/issue")
    @Operation(summary = "工单领料")
    @RequirePermission("workorder:edit")
    public Result<Map<String, Object>> issueMaterial(@PathVariable Long id,
                                                     @Valid @RequestBody MaterialMovementDTO dto) {
        return Result.ok(workOrderService.issueMaterial(id, dto));
    }

    @PostMapping("/{id}/materials/return")
    @Operation(summary = "工单退料")
    @RequirePermission("workorder:edit")
    public Result<Map<String, Object>> returnMaterial(@PathVariable Long id,
                                                      @Valid @RequestBody MaterialMovementDTO dto) {
        return Result.ok(workOrderService.returnMaterial(id, dto));
    }

    @GetMapping("/report/pending")
    @Operation(summary = "待审核报工列表")
    @RequirePermission("workorder:view")
    public Result<List<Map<String, Object>>> pendingReports() {
        return Result.ok(workOrderService.listPendingReports());
    }

    @PostMapping("/report/{id}/approve")
    @Operation(summary = "报工审核通过")
    @RequirePermission("workorder:edit")
    public Result<WorkReport> approveReport(@PathVariable Long id) {
        return Result.ok(workOrderService.approveReport(id));
    }

    @PostMapping("/report/{id}/reject")
    @Operation(summary = "报工审核驳回")
    @RequirePermission("workorder:edit")
    public Result<WorkReport> rejectReport(@PathVariable Long id, @RequestBody(required = false) Map<String, String> body) {
        String remark = body == null ? null : body.get("remark");
        return Result.ok(workOrderService.rejectReport(id, remark));
    }

    @GetMapping("/page")
    @Operation(summary = "分页查询工单")
    @RequirePermission("workorder:view")
    public Result<PageResult<WorkOrder>> page(
            @RequestParam(defaultValue = "1") int current,
            @RequestParam(defaultValue = "10") int size,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        // 防止 size 过大拖垮数据库
        size = Math.min(Math.max(size, 1), 100);
        return Result.ok(workOrderService.queryPage(current, size, status, keyword));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "删除工单")
    @RequirePermission("workorder:delete")
    public Result<Void> delete(@PathVariable Long id) {
        return workOrderService.delete(id);
    }

    @PostMapping("/batch")
    @Operation(summary = "批量执行工单动作（下达/开始/完成/关闭）")
    @RequirePermission("workorder:edit")
    public Result<Map<String, Object>> batch(@Valid @RequestBody com.mes.workorder.dto.BatchWorkOrderDTO dto) {
        String action = dto.getAction() == null ? "" : dto.getAction().trim().toUpperCase();
        if (!List.of("ISSUE", "START", "COMPLETE", "CLOSE").contains(action)) {
            return Result.fail(400, "不支持的批量动作: " + dto.getAction());
        }
        int success = 0;
        List<Map<String, Object>> errors = new java.util.ArrayList<>();
        for (Long id : dto.getIds()) {
            try {
                switch (action) {
                    case "ISSUE" -> workOrderService.issue(id);
                    case "START" -> workOrderService.startProduction(id);
                    case "COMPLETE" -> workOrderService.complete(id);
                    case "CLOSE" -> workOrderService.close(id);
                    default -> { }
                }
                success++;
            } catch (Exception e) {
                Map<String, Object> err = new java.util.HashMap<>();
                err.put("id", id == null ? null : String.valueOf(id));
                err.put("message", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
                errors.add(err);
            }
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("action", action);
        result.put("success", success);
        result.put("failed", errors.size());
        result.put("errors", errors);
        return Result.ok(result);
    }
}
