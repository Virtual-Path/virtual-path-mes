package com.mes.dashboard.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mes.common.entity.Material;
import com.mes.common.result.PageResult;
import com.mes.dashboard.entity.Inventory;
import com.mes.dashboard.entity.InventoryTransaction;
import com.mes.dashboard.mapper.InventoryMapper;
import com.mes.dashboard.mapper.InventoryTransactionMapper;
import com.mes.dashboard.mapper.MaterialMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryQueryServiceImplTest {

    @Mock private MaterialMapper materialMapper;
    @Mock private InventoryMapper inventoryMapper;
    @Mock private InventoryTransactionMapper inventoryTransactionMapper;
    @InjectMocks private InventoryQueryServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Material.class);
        TableInfoHelper.initTableInfo(assistant, Inventory.class);
        TableInfoHelper.initTableInfo(assistant, InventoryTransaction.class);
    }

    @Test
    void overviewMarksLowStockAndIncludesMaterialsWithoutStock() {
        Material m1 = material(1L, "RAW-001", "Aluminum", "RAW", "kg", "50", "500");
        m1.setDefaultPrice(new BigDecimal("10"));
        Material m2 = material(2L, "SEMI-001", "Housing", "SEMI", "pcs", "10", "100");
        m2.setDefaultPrice(new BigDecimal("5"));
        when(materialMapper.selectList(any())).thenReturn(List.of(m1, m2));
        when(inventoryMapper.selectList(any())).thenReturn(List.of(inventory(11L, 1L, "Main", "B1", "100", "10", "90")));

        Map<String, Object> overview = service.getOverview(null, null, null);

        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) overview.get("summary");
        assertEquals(2L, summary.get("totalMaterials"));
        assertEquals(1L, summary.get("totalRecords"));
        assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) summary.get("totalQuantity")));
        assertEquals(0, new BigDecimal("90").compareTo((BigDecimal) summary.get("totalAvailableQuantity")));
        assertEquals(0, new BigDecimal("1000").compareTo((BigDecimal) summary.get("totalValue")));
        assertEquals(1L, summary.get("lowStockCount"));
        assertEquals(1L, summary.get("outOfStockCount"));

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) overview.get("rows");
        assertEquals(2, rows.size());
        Map<String, Object> row1 = rows.get(0);
        assertEquals(Boolean.TRUE, row1.get("hasInventory"));
        assertEquals(Boolean.FALSE, row1.get("lowStock"));
        assertEquals("11", row1.get("id"));
        Map<String, Object> row2 = rows.get(1);
        assertEquals(Boolean.FALSE, row2.get("hasInventory"));
        assertEquals(Boolean.TRUE, row2.get("lowStock"));
        assertEquals(Boolean.TRUE, row2.get("outOfStock"));
        assertNull(row2.get("id"));
    }

    @Test
    void overviewFiltersLowStockAndWarehouse() {
        Material low = material(1L, "RAW-001", "Aluminum", "RAW", "kg", "100", "500");
        Material low2 = material(2L, "RAW-002", "Steel", "RAW", "kg", "150", "200");
        when(materialMapper.selectList(any())).thenReturn(List.of(low, low2));
        when(inventoryMapper.selectList(any())).thenReturn(List.of(
                inventory(11L, 1L, "Main", "B1", "50", "0", "50"),
                inventory(12L, 1L, "Line2", "B1", "30", "0", "30"),
                inventory(13L, 2L, "Main", "B2", "100", "0", "100")
        ));

        Map<String, Object> lowOnly = service.getOverview(null, null, true);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> lowRows = (List<Map<String, Object>>) lowOnly.get("rows");
        assertEquals(3, lowRows.size());
        assertEquals(Boolean.TRUE, lowRows.get(0).get("lowStock"));
        assertEquals("RAW-001", lowRows.get(0).get("materialCode"));
        assertEquals("RAW-001", lowRows.get(1).get("materialCode"));
        assertEquals(Boolean.TRUE, lowRows.get(2).get("lowStock"));
        assertEquals("RAW-002", lowRows.get(2).get("materialCode"));

        Map<String, Object> mainOnly = service.getOverview(null, "Main", null);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> mainRows = (List<Map<String, Object>>) mainOnly.get("rows");
        assertEquals(2, mainRows.size());
        assertEquals("Main", mainRows.get(0).get("warehouse"));
        assertEquals(0, new BigDecimal("80").compareTo((BigDecimal) mainRows.get(0).get("totalQuantity")));
        assertEquals(2, ((Number) ((Map<?, ?>) mainOnly.get("summary")).get("totalMaterials")).intValue());
    }

    @Test
    void transactionPageEnrichesMaterialFields() {
        InventoryTransaction tx = new InventoryTransaction();
        tx.setId(21L);
        tx.setTransactionNo("TX-1");
        tx.setMaterialId(1L);
        tx.setTransactionType("ISSUE");
        tx.setQuantity(new BigDecimal("-12.5"));
        tx.setBalanceAfter(new BigDecimal("87.5"));
        tx.setReferenceType("WORK_ORDER");
        tx.setReferenceId(99L);
        tx.setCreateTime(LocalDateTime.of(2026, 12, 21, 9, 30));
        Page<InventoryTransaction> page = new Page<>(1, 10);
        page.setTotal(1);
        page.setRecords(List.of(tx));
        when(inventoryTransactionMapper.selectPage(any(), any())).thenReturn(page);
        Material material = material(1L, "RAW-001", "Aluminum", "RAW", "kg", "50", "500");
        doReturn(List.of(material)).when(materialMapper).selectBatchIds(anyCollection());

        PageResult<Map<String, Object>> result = service.pageTransactions(null, null, null, 1, 10);

        assertEquals(1L, result.getTotal());
        assertEquals(1, result.getRecords().size());
        Map<String, Object> row = result.getRecords().get(0);
        assertEquals("RAW-001", row.get("materialCode"));
        assertEquals("Aluminum", row.get("materialName"));
        assertEquals("ISSUE", row.get("transactionType"));
        assertEquals("99", row.get("referenceId"));
        assertEquals("21", row.get("id"));
    }

    private Material material(Long id, String code, String name, String type, String unit, String min, String max) {
        Material material = new Material();
        material.setId(id);
        material.setMaterialCode(code);
        material.setMaterialName(name);
        material.setMaterialType(type);
        material.setUnit(unit);
        material.setMinStock(new BigDecimal(min));
        material.setMaxStock(new BigDecimal(max));
        material.setStatus("ACTIVE");
        material.setDeleted(0);
        return material;
    }

    private Inventory inventory(Long id, Long materialId, String warehouse, String batch,
                                String qty, String locked, String available) {
        Inventory inventory = new Inventory();
        inventory.setId(id);
        inventory.setMaterialId(materialId);
        inventory.setWarehouse(warehouse);
        inventory.setBatchNo(batch);
        inventory.setQuantity(new BigDecimal(qty));
        inventory.setLockedQuantity(new BigDecimal(locked));
        inventory.setAvailableQuantity(new BigDecimal(available));
        inventory.setUpdateTime(LocalDateTime.of(2026, 12, 21, 8, 0));
        return inventory;
    }
}
