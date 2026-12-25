package com.mes.dashboard.controller;

import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.dashboard.dispatch.CreateBatchRequest;
import com.mes.dashboard.dispatch.DispatchService;
import com.mes.dashboard.dispatch.DispatchWhitelistService;
import com.mes.dashboard.dispatch.WhitelistRequest;
import com.mes.dashboard.entity.DispatchBatch;
import com.mes.dashboard.entity.DispatchWhitelist;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Scenario parameter dispatch (M6): batch lifecycle (draft → dry-run → approve → dispatch → rollback)
 * and writable-point whitelist management.
 */
@RestController
@RequestMapping("/dashboard/dispatch")
@RequiredArgsConstructor
@Tag(name = "方案下发", description = "场景参数集生成、白名单、干跑、审批、下发与回滚")
@RequirePermission("planning:view")
public class DispatchController {

    private final DispatchService dispatchService;
    private final DispatchWhitelistService whitelistService;

    @PostMapping("/batches")
    @RequirePermission("planning:edit")
    @Operation(summary = "Create a dispatch batch (DRAFT) from a Scenario v1 document")
    public Result<DispatchBatch> createBatch(@RequestBody CreateBatchRequest request) {
        return Result.ok(dispatchService.createBatch(request));
    }

    @GetMapping("/batches")
    @Operation(summary = "List dispatch batches")
    public Result<List<DispatchBatch>> listBatches(@RequestParam(required = false) String status) {
        return Result.ok(dispatchService.listBatches(status));
    }

    @GetMapping("/batches/{id}")
    @Operation(summary = "Get a dispatch batch with its commands and event log")
    public Result<DispatchBatch> getBatch(@PathVariable Long id) {
        return Result.ok(dispatchService.getBatch(id));
    }

    @PostMapping("/batches/{id}/dry-run")
    @RequirePermission("planning:edit")
    @Operation(summary = "Dry-run: re-validate whitelist and emit planned commands without contacting devices")
    public Result<DispatchBatch> dryRun(@PathVariable Long id) {
        return Result.ok(dispatchService.dryRun(id));
    }

    @PostMapping("/batches/{id}/approve")
    @RequirePermission("planning:edit")
    @Operation(summary = "Approve a dispatch batch (requires X-Approved-By header or authenticated user)")
    public Result<DispatchBatch> approve(
            @PathVariable Long id,
            @RequestHeader(value = "X-Approved-By", required = false) String approvedBy) {
        return Result.ok(dispatchService.approve(id, approvedBy));
    }

    @PostMapping("/batches/{id}/dispatch")
    @RequirePermission("planning:edit")
    @Operation(summary = "Dispatch an APPROVED batch through the device gateway (idempotent per command)")
    public Result<DispatchBatch> dispatch(@PathVariable Long id) {
        return Result.ok(dispatchService.dispatch(id));
    }

    @PostMapping("/batches/{id}/rollback")
    @RequirePermission("planning:edit")
    @Operation(summary = "Roll back an applied batch by writing previous/default values back")
    public Result<DispatchBatch> rollback(@PathVariable Long id) {
        return Result.ok(dispatchService.rollback(id));
    }

    /* ==================== Whitelist ==================== */

    @GetMapping("/whitelist")
    @Operation(summary = "List writable-point whitelist entries")
    public Result<List<DispatchWhitelist>> listWhitelist() {
        return Result.ok(whitelistService.list());
    }

    @PostMapping("/whitelist")
    @RequirePermission("planning:edit")
    @Operation(summary = "Create a whitelist entry")
    public Result<DispatchWhitelist> createWhitelist(@RequestBody WhitelistRequest request) {
        return Result.ok(whitelistService.create(request));
    }

    @PutMapping("/whitelist/{id}")
    @RequirePermission("planning:edit")
    @Operation(summary = "Update a whitelist entry")
    public Result<DispatchWhitelist> updateWhitelist(@PathVariable Long id, @RequestBody WhitelistRequest request) {
        return Result.ok(whitelistService.update(id, request));
    }

    @PatchMapping("/whitelist/{id}/enabled")
    @RequirePermission("planning:edit")
    @Operation(summary = "Enable or disable a whitelist entry")
    public Result<DispatchWhitelist> setWhitelistEnabled(@PathVariable Long id, @RequestParam boolean enabled) {
        return Result.ok(whitelistService.setEnabled(id, enabled));
    }

    @DeleteMapping("/whitelist/{id}")
    @RequirePermission("planning:edit")
    @Operation(summary = "Delete a whitelist entry")
    public Result<Void> deleteWhitelist(@PathVariable Long id) {
        whitelistService.delete(id);
        return Result.ok();
    }
}
