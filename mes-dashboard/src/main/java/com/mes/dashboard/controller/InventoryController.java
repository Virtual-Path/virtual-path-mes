package com.mes.dashboard.controller;

import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.common.security.RequireRole;
import com.mes.dashboard.entity.Inventory;
import com.mes.dashboard.entity.InventoryTransaction;
import com.mes.dashboard.service.BomService;
import com.mes.dashboard.service.InventoryQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/dashboard/inventory")
@RequiredArgsConstructor
@RequirePermission("inventory:view")
@Tag(name = "库存管理", description = "库存查询与调整")
public class InventoryController {

    private final BomService bomService;
    private final InventoryQueryService inventoryQueryService;

    @GetMapping("/overview")
    @Operation(summary = "库存中心总览")
    public Result<Map<String, Object>> overview(@RequestParam(required = false) String keyword,
                                                @RequestParam(required = false) String warehouse,
                                                @RequestParam(required = false) Boolean lowStock) {
        return Result.ok(inventoryQueryService.getOverview(keyword, warehouse, lowStock));
    }

    @GetMapping("/transaction/page")
    @Operation(summary = "分页查询库存流水")
    public Result<com.mes.common.result.PageResult<Map<String, Object>>> transactionPage(
            @RequestParam(required = false) Long materialId,
            @RequestParam(required = false) String transactionType,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int current,
            @RequestParam(defaultValue = "10") int size) {
        return Result.ok(inventoryQueryService.pageTransactions(materialId, transactionType, keyword, current, size));
    }

    @GetMapping("/list")
    @Operation(summary = "获取库存列表")
    public Result<List<Inventory>> list(@RequestParam(required = false) Long materialId,
                                        @RequestParam(required = false) String warehouse) {
        return Result.ok(bomService.listInventory(materialId, warehouse));
    }

    @PostMapping
    @Operation(summary = "新增库存记录")
    @RequireRole({"ADMIN", "MANAGER"})
    public Result<Inventory> create(@RequestBody Map<String, Object> params) {
        Object materialIdValue = params.get("materialId");
        Object quantityValue = params.get("quantity");
        if (materialIdValue == null || quantityValue == null) {
            return Result.fail(400, "参数缺失: materialId / quantity 不能为空");
        }
        try {
            Long materialId = Long.valueOf(materialIdValue.toString());
            BigDecimal quantity = new BigDecimal(quantityValue.toString());
            String warehouse = params.get("warehouse") == null ? null : String.valueOf(params.get("warehouse"));
            String batchNo = params.get("batchNo") == null ? null : String.valueOf(params.get("batchNo"));
            String remark = params.get("remark") == null ? "" : String.valueOf(params.get("remark"));
            return Result.ok(bomService.createInventory(materialId, warehouse, batchNo, quantity, remark));
        } catch (NumberFormatException e) {
            return Result.fail(400, "参数格式错误: materialId/quantity 必须为数字");
        }
    }

    @PostMapping("/adjust")
    @Operation(summary = "调整库存")
    @RequireRole({"ADMIN", "MANAGER"})
    public Result<Inventory> adjust(@RequestBody Map<String, Object> params) {
        Object inventoryIdValue = params.get("inventoryId");
        Object quantityValue = params.get("quantity");
        if (inventoryIdValue == null || quantityValue == null) {
            return Result.fail(400, "参数缺失: inventoryId / quantity 不能为空");
        }
        try {
            Long inventoryId = Long.valueOf(inventoryIdValue.toString());
            BigDecimal quantity = new BigDecimal(quantityValue.toString());
            String remark = params.get("remark") == null ? "" : String.valueOf(params.get("remark"));
            return Result.ok(bomService.adjustInventory(inventoryId, quantity, remark));
        } catch (NumberFormatException | ClassCastException e) {
            return Result.fail(400, "参数格式错误: inventoryId/quantity 必须为数字");
        }
    }

    @GetMapping("/transaction/list")
    @Operation(summary = "获取库存交易记录")
    public Result<List<InventoryTransaction>> listTransactions(
            @RequestParam(required = false) Long materialId,
            @RequestParam(required = false) String transactionType) {
        return Result.ok(bomService.listTransactions(materialId, transactionType));
    }
}
