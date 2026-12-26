package com.mes.workorder.controller;

import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.workorder.dto.MaintenanceProposalDTO;
import com.mes.workorder.entity.MaintenanceProposal;
import com.mes.workorder.service.MaintenanceProposalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/workorder/maintenance-proposal")
@RequiredArgsConstructor
@Tag(name = "预测性维护", description = "维护建议 → 审批 → 自动创建维护工单")
public class MaintenanceProposalController {

    private final MaintenanceProposalService proposalService;

    @GetMapping("/list")
    @Operation(summary = "查询预测性维护建议")
    @RequirePermission("workorder:view")
    public Result<List<MaintenanceProposal>> list(@RequestParam(required = false) String status) {
        return Result.ok(proposalService.list(status));
    }

    @PostMapping
    @Operation(summary = "创建预测性维护建议")
    @RequirePermission("workorder:edit")
    public Result<MaintenanceProposal> create(@Valid @RequestBody MaintenanceProposalDTO dto) {
        return Result.ok(proposalService.create(dto));
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "审批通过并自动创建维护工单")
    @RequirePermission("workorder:edit")
    public Result<MaintenanceProposal> approve(@PathVariable Long id,
                                               @RequestBody(required = false) Map<String, String> body) {
        return Result.ok(proposalService.approve(id, body == null ? null : body.get("remark")));
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "驳回预测性维护建议")
    @RequirePermission("workorder:edit")
    public Result<MaintenanceProposal> reject(@PathVariable Long id,
                                              @RequestBody(required = false) Map<String, String> body) {
        return Result.ok(proposalService.reject(id, body == null ? null : body.get("remark")));
    }
}
