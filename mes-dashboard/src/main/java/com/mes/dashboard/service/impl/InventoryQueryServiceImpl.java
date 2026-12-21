package com.mes.dashboard.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mes.common.entity.Material;
import com.mes.common.result.PageResult;
import com.mes.dashboard.entity.Inventory;
import com.mes.dashboard.entity.InventoryTransaction;
import com.mes.dashboard.mapper.InventoryMapper;
import com.mes.dashboard.mapper.InventoryTransactionMapper;
import com.mes.dashboard.mapper.MaterialMapper;
import com.mes.dashboard.service.InventoryQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * 库存中心查询实现。
 */
@Service
@RequiredArgsConstructor
public class InventoryQueryServiceImpl implements InventoryQueryService {

    private final MaterialMapper materialMapper;
    private final InventoryMapper inventoryMapper;
    private final InventoryTransactionMapper inventoryTransactionMapper;

    @Override
    public Map<String, Object> getOverview(String keyword, String warehouse, Boolean lowStock) {
        String kw = normalize(keyword);
        String wh = normalize(warehouse);
        boolean onlyLow = Boolean.TRUE.equals(lowStock);

        List<Material> materials = materialMapper.selectList(new LambdaQueryWrapper<Material>()
                .eq(Material::getDeleted, 0)
                .orderByAsc(Material::getMaterialCode)
                .orderByAsc(Material::getId));
        List<Inventory> inventories = inventoryMapper.selectList(new LambdaQueryWrapper<Inventory>()
                .orderByAsc(Inventory::getMaterialId)
                .orderByAsc(Inventory::getId));

        Map<Long, List<Inventory>> byMaterial = inventories.stream()
                .filter(inv -> inv.getMaterialId() != null)
                .collect(Collectors.groupingBy(Inventory::getMaterialId, LinkedHashMap::new, Collectors.toList()));
        Map<Long, Material> materialById = materials.stream()
                .filter(m -> m.getId() != null)
                .collect(Collectors.toMap(Material::getId, m -> m, (a, b) -> a));

        Summary summary = new Summary();
        Set<String> warehouses = new TreeSet<>();
        inventories.forEach(inv -> {
            if (inv.getWarehouse() != null && !inv.getWarehouse().isBlank()) {
                warehouses.add(inv.getWarehouse());
            }
        });

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Material material : materials) {
            List<Inventory> stockRows = byMaterial.getOrDefault(material.getId(), List.of());
            BigDecimal totalQuantity = BigDecimal.ZERO;
            BigDecimal totalLocked = BigDecimal.ZERO;
            BigDecimal totalAvailable = BigDecimal.ZERO;
            for (Inventory inv : stockRows) {
                BigDecimal qty = nz(inv.getQuantity());
                BigDecimal locked = nz(inv.getLockedQuantity());
                totalQuantity = totalQuantity.add(qty);
                totalLocked = totalLocked.add(locked);
                totalAvailable = totalAvailable.add(availableOf(inv));
            }

            BigDecimal minStock = nz(material.getMinStock());
            boolean isLow = minStock.compareTo(BigDecimal.ZERO) > 0 && totalQuantity.compareTo(minStock) <= 0;
            boolean isOut = totalQuantity.compareTo(BigDecimal.ZERO) <= 0;

            summary.totalMaterials++;
            summary.totalQuantity = summary.totalQuantity.add(totalQuantity);
            summary.totalLockedQuantity = summary.totalLockedQuantity.add(totalLocked);
            summary.totalAvailableQuantity = summary.totalAvailableQuantity.add(totalAvailable);
            if (material.getDefaultPrice() != null) {
                summary.totalValue = summary.totalValue.add(totalQuantity.multiply(material.getDefaultPrice()));
            }
            if (stockRows.size() > 0) {
                summary.totalRecords += stockRows.size();
            }
            if (isLow) {
                summary.lowStockCount++;
            }
            if (isOut) {
                summary.outOfStockCount++;
            }
            if (kw != null && !matches(kw, material.getMaterialCode(), material.getMaterialName())) {
                continue;
            }
            if (onlyLow && !isLow) {
                continue;
            }

            List<Inventory> filteredStocks = stockRows.stream()
                    .filter(inv -> wh == null || wh.equals(inv.getWarehouse()))
                    .toList();
            if (stockRows.isEmpty()) {
                if (wh == null) {
                    rows.add(toRow(material, null, totalQuantity, totalLocked, totalAvailable, isLow, isOut));
                }
                continue;
            }
            for (Inventory inv : filteredStocks) {
                rows.add(toRow(material, inv, totalQuantity, totalLocked, totalAvailable, isLow, isOut));
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> summaryMap = new LinkedHashMap<>();
        summaryMap.put("totalMaterials", summary.totalMaterials);
        summaryMap.put("totalRecords", summary.totalRecords);
        summaryMap.put("totalQuantity", summary.totalQuantity.setScale(2, RoundingMode.HALF_UP));
        summaryMap.put("totalLockedQuantity", summary.totalLockedQuantity.setScale(2, RoundingMode.HALF_UP));
        summaryMap.put("totalAvailableQuantity", summary.totalAvailableQuantity.setScale(2, RoundingMode.HALF_UP));
        summaryMap.put("totalValue", summary.totalValue.setScale(2, RoundingMode.HALF_UP));
        summaryMap.put("lowStockCount", summary.lowStockCount);
        summaryMap.put("outOfStockCount", summary.outOfStockCount);
        result.put("summary", summaryMap);
        result.put("rows", rows);
        result.put("warehouses", new ArrayList<>(warehouses));
        return result;
    }

    @Override
    public PageResult<Map<String, Object>> pageTransactions(Long materialId, String transactionType,
                                                             String keyword, int current, int size) {
        int safeCurrent = Math.max(current, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String kw = normalize(keyword);
        String txType = normalize(transactionType);

        LambdaQueryWrapper<InventoryTransaction> query = new LambdaQueryWrapper<>();
        if (materialId != null) {
            query.eq(InventoryTransaction::getMaterialId, materialId);
        }
        if (txType != null) {
            query.eq(InventoryTransaction::getTransactionType, txType.toUpperCase(Locale.ROOT));
        }
        if (kw != null) {
            List<Long> matchedMaterialIds = materialMapper.selectList(new LambdaQueryWrapper<Material>()
                            .eq(Material::getDeleted, 0)
                            .and(w -> w.like(Material::getMaterialCode, kw)
                                    .or()
                                    .like(Material::getMaterialName, kw)))
                    .stream()
                    .map(Material::getId)
                    .filter(id -> id != null)
                    .toList();
            query.and(w -> {
                w.like(InventoryTransaction::getTransactionNo, kw)
                        .or()
                        .like(InventoryTransaction::getRemark, kw);
                if (!matchedMaterialIds.isEmpty()) {
                    w.or().in(InventoryTransaction::getMaterialId, matchedMaterialIds);
                }
            });
        }
        query.orderByDesc(InventoryTransaction::getCreateTime).orderByDesc(InventoryTransaction::getId);

        Page<InventoryTransaction> page = inventoryTransactionMapper.selectPage(new Page<>(safeCurrent, safeSize), query);
        List<InventoryTransaction> records = page.getRecords() == null ? List.of() : page.getRecords();
        Set<Long> materialIds = records.stream()
                .map(InventoryTransaction::getMaterialId)
                .filter(id -> id != null)
                .collect(Collectors.toSet());
        Map<Long, Material> materialMap = new HashMap<>();
        if (!materialIds.isEmpty()) {
            for (Material material : materialMapper.selectBatchIds(materialIds)) {
                materialMap.put(material.getId(), material);
            }
        }
        List<Map<String, Object>> rows = records.stream()
                .map(tx -> toTransactionRow(tx, materialMap.get(tx.getMaterialId())))
                .toList();
        return PageResult.of(page.getTotal(), rows, safeCurrent, safeSize);
    }

    private Map<String, Object> toRow(Material material, Inventory inv,
                                      BigDecimal totalQuantity, BigDecimal totalLocked,
                                      BigDecimal totalAvailable, boolean lowStock, boolean outOfStock) {
        Map<String, Object> row = new LinkedHashMap<>();
        boolean hasInventory = inv != null && inv.getId() != null;
        row.put("id", hasInventory ? String.valueOf(inv.getId()) : null);
        row.put("materialId", material.getId() == null ? null : String.valueOf(material.getId()));
        row.put("materialCode", material.getMaterialCode());
        row.put("materialName", material.getMaterialName());
        row.put("materialType", material.getMaterialType());
        row.put("unit", material.getUnit());
        row.put("spec", material.getSpec());
        row.put("defaultPrice", material.getDefaultPrice());
        row.put("minStock", nz(material.getMinStock()));
        row.put("maxStock", nz(material.getMaxStock()));
        row.put("materialStatus", material.getStatus());
        row.put("warehouse", hasInventory ? inv.getWarehouse() : null);
        row.put("batchNo", hasInventory ? inv.getBatchNo() : null);
        row.put("quantity", hasInventory ? nz(inv.getQuantity()) : BigDecimal.ZERO);
        row.put("lockedQuantity", hasInventory ? nz(inv.getLockedQuantity()) : BigDecimal.ZERO);
        row.put("availableQuantity", hasInventory ? availableOf(inv) : BigDecimal.ZERO);
        row.put("lastTransactionTime", hasInventory ? inv.getLastTransactionTime() : null);
        row.put("updateTime", hasInventory ? inv.getUpdateTime() : material.getUpdateTime());
        row.put("totalQuantity", totalQuantity);
        row.put("totalLockedQuantity", totalLocked);
        row.put("totalAvailableQuantity", totalAvailable);
        row.put("lowStock", lowStock);
        row.put("outOfStock", outOfStock);
        row.put("hasInventory", hasInventory);
        return row;
    }

    private Map<String, Object> toTransactionRow(InventoryTransaction tx, Material material) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", tx.getId() == null ? null : String.valueOf(tx.getId()));
        row.put("transactionNo", tx.getTransactionNo());
        row.put("materialId", tx.getMaterialId() == null ? null : String.valueOf(tx.getMaterialId()));
        row.put("materialCode", material == null ? null : material.getMaterialCode());
        row.put("materialName", material == null ? null : material.getMaterialName());
        row.put("unit", material == null ? null : material.getUnit());
        row.put("transactionType", tx.getTransactionType());
        row.put("quantity", tx.getQuantity());
        row.put("balanceAfter", tx.getBalanceAfter());
        row.put("batchNo", tx.getBatchNo());
        row.put("referenceType", tx.getReferenceType());
        row.put("referenceId", tx.getReferenceId() == null ? null : String.valueOf(tx.getReferenceId()));
        row.put("remark", tx.getRemark());
        row.put("createBy", tx.getCreateBy());
        row.put("createTime", tx.getCreateTime());
        return row;
    }

    private BigDecimal availableOf(Inventory inv) {
        if (inv.getAvailableQuantity() != null) {
            return inv.getAvailableQuantity();
        }
        return nz(inv.getQuantity()).subtract(nz(inv.getLockedQuantity())).max(BigDecimal.ZERO);
    }

    private BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String normalize(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private boolean matches(String keyword, String... values) {
        String needle = keyword.toLowerCase(Locale.ROOT);
        for (String value : values) {
            if (value != null && value.toLowerCase(Locale.ROOT).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static final class Summary {
        long totalMaterials;
        long totalRecords;
        long lowStockCount;
        long outOfStockCount;
        BigDecimal totalQuantity = BigDecimal.ZERO;
        BigDecimal totalLockedQuantity = BigDecimal.ZERO;
        BigDecimal totalAvailableQuantity = BigDecimal.ZERO;
        BigDecimal totalValue = BigDecimal.ZERO;
    }
}
