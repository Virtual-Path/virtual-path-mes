package com.mes.dashboard.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.mes.common.entity.Bom;
import com.mes.common.entity.BomItem;
import com.mes.common.entity.Material;
import com.mes.common.exception.BizException;
import com.mes.common.result.PageResult;
import com.mes.dashboard.entity.Inventory;
import com.mes.dashboard.entity.InventoryTransaction;
import com.mes.dashboard.mapper.BomItemMapper;
import com.mes.dashboard.mapper.BomMapper;
import com.mes.dashboard.mapper.InventoryMapper;
import com.mes.dashboard.mapper.InventoryTransactionMapper;
import com.mes.dashboard.mapper.MaterialMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BomServiceImplTest {

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, Inventory.class);
        TableInfoHelper.initTableInfo(assistant, InventoryTransaction.class);
    }

    @Mock
    private MaterialMapper materialMapper;
    @Mock
    private BomMapper bomMapper;
    @Mock
    private BomItemMapper bomItemMapper;
    @Mock
    private InventoryMapper inventoryMapper;
    @Mock
    private InventoryTransactionMapper inventoryTransactionMapper;

    @InjectMocks
    private BomServiceImpl service;

    @Test
    void createMaterialNormalizesTypeAndTrimsFields() {
        when(materialMapper.selectCount(any())).thenReturn(0L);
        when(materialMapper.insert(any(Material.class))).thenReturn(1);

        Material material = new Material();
        material.setMaterialCode("  SEMI-001  ");
        material.setMaterialName("  CNC blank  ");
        material.setMaterialType("半成品");
        material.setUnit(" pcs ");
        material.setDefaultPrice(new BigDecimal("12.50"));
        material.setMinStock(new BigDecimal("10.50"));
        material.setMaxStock(new BigDecimal("100.25"));
        material.setStatus("active");

        Material created = service.createMaterial(material);

        assertEquals("SEMI-001", created.getMaterialCode());
        assertEquals("CNC blank", created.getMaterialName());
        assertEquals("SEMI", created.getMaterialType());
        assertEquals("pcs", created.getUnit());
        assertEquals("ACTIVE", created.getStatus());
        assertEquals(0, created.getDeleted());
        assertEquals(new BigDecimal("10.50"), created.getMinStock());
        verify(materialMapper).insert(created);
    }

    @Test
    void createMaterialRejectsMinStockGreaterThanMaxStock() {
        Material material = new Material();
        material.setMaterialCode("RAW-999");
        material.setMaterialName("Bad stock limits");
        material.setMaterialType("RAW");
        material.setMinStock(new BigDecimal("200"));
        material.setMaxStock(new BigDecimal("100"));

        BizException ex = assertThrows(BizException.class, () -> service.createMaterial(material));
        assertTrue(ex.getMessage().contains("最低库存"));
        verify(materialMapper, never()).insert(any(Material.class));
    }

    @Test
    void listMaterialsEnrichesInventoryQuantityFromAllWarehouseRows() {
        Material material = new Material();
        material.setId(1L);
        material.setMaterialCode("RAW-001");
        material.setMaterialName("Aluminium");
        Page<Material> page = new Page<>(1, 20);
        page.setRecords(List.of(material));
        page.setTotal(1);
        when(materialMapper.selectPage(any(Page.class), any(Wrapper.class))).thenReturn(page);

        Inventory i1 = new Inventory();
        i1.setMaterialId(1L);
        i1.setQuantity(new BigDecimal("120.00"));
        Inventory i2 = new Inventory();
        i2.setMaterialId(1L);
        i2.setQuantity(new BigDecimal("30.00"));
        when(inventoryMapper.selectList(any())).thenReturn(List.of(i1, i2));

        PageResult<Material> result = service.listMaterials(null, null, null, 1, 20);

        assertEquals(1, result.getTotal());
        assertEquals(new BigDecimal("150.00"), result.getRecords().get(0).getInventoryQuantity());
    }

    @Test
    void deleteMaterialBlockedWhenReferencedByBomInventoryOrTransactions() {
        Material existing = new Material();
        existing.setId(5L);
        existing.setMaterialCode("RAW-005");
        when(materialMapper.selectById(5L)).thenReturn(existing);
        when(materialMapper.countActiveBomItems(5L)).thenReturn(1L);

        BizException ex = assertThrows(BizException.class, () -> service.deleteMaterial(5L));
        assertTrue(ex.getMessage().contains("无法删除"));
        verify(materialMapper, never()).deleteById(anyLong());
    }

    @Test
    void createBomItemBindsPathBomIdAndValidatesQuantity() {
        Bom bom = new Bom();
        bom.setId(10L);
        bom.setBomCode("BOM-001");
        bom.setDeleted(0);
        when(bomMapper.selectById(10L)).thenReturn(bom);
        Material material = new Material();
        material.setId(20L);
        material.setDeleted(0);
        when(materialMapper.selectById(20L)).thenReturn(material);
        when(bomItemMapper.insert(any(BomItem.class))).thenReturn(1);

        BomItem item = new BomItem();
        item.setBomId(999L);
        item.setMaterialId(20L);
        item.setQuantity(new BigDecimal("2.5"));
        item.setScrapRate(new BigDecimal("3.5"));

        BomItem created = service.createBomItem(10L, item);

        assertEquals(10L, created.getBomId());
        assertEquals(new BigDecimal("2.5"), created.getQuantity());
        assertEquals(new BigDecimal("3.5"), created.getScrapRate());
        verify(bomItemMapper).insert(created);

        BomItem zeroQty = new BomItem();
        zeroQty.setMaterialId(20L);
        zeroQty.setQuantity(BigDecimal.ZERO);
        assertThrows(BizException.class, () -> service.createBomItem(10L, zeroQty));
    }

    @Test
    void updateAndDeleteBomItemRejectMismatchedBomId() {
        BomItem existing = new BomItem();
        existing.setId(7L);
        existing.setBomId(2L);
        when(bomItemMapper.selectById(7L)).thenReturn(existing);

        BomItem update = new BomItem();
        update.setId(7L);
        BizException updateEx = assertThrows(BizException.class, () -> service.updateBomItem(1L, update));
        assertTrue(updateEx.getMessage().contains("不属于"));
        BizException deleteEx = assertThrows(BizException.class, () -> service.deleteBomItem(1L, 7L));
        assertTrue(deleteEx.getMessage().contains("不属于"));
        verify(bomItemMapper, never()).updateById(any(BomItem.class));
        verify(bomItemMapper, never()).deleteById(anyLong());
    }

    @Test
    void validateBomDetectsTransitiveCircularReference() {
        Bom bom1 = new Bom();
        bom1.setId(1L);
        bom1.setBomCode("BOM-1");
        bom1.setProductId(1L);
        bom1.setDeleted(0);
        Bom bom2 = new Bom();
        bom2.setId(2L);
        bom2.setBomCode("BOM-2");
        bom2.setProductId(2L);
        bom2.setDeleted(0);
        when(bomMapper.selectById(1L)).thenReturn(bom1);

        Material m1 = new Material();
        m1.setId(1L);
        m1.setDeleted(0);
        Material m2 = new Material();
        m2.setId(2L);
        m2.setDeleted(0);
        when(materialMapper.selectById(1L)).thenReturn(m1);
        when(materialMapper.selectById(2L)).thenReturn(m2);

        BomItem item1 = new BomItem();
        item1.setBomId(1L);
        item1.setMaterialId(2L);
        item1.setQuantity(BigDecimal.ONE);
        BomItem item2 = new BomItem();
        item2.setBomId(2L);
        item2.setMaterialId(1L);
        item2.setQuantity(BigDecimal.ONE);
        when(bomItemMapper.selectList(any())).thenReturn(List.of(item1), List.of(item2));

        when(bomMapper.selectList(any())).thenReturn(List.of(bom2));

        BizException ex = assertThrows(BizException.class, () -> service.validateBom(1L));
        assertTrue(ex.getMessage().contains("循环引用"));
        verify(bomMapper, never()).updateById(any(Bom.class));
    }

    @Test
    void createInventoryAddsDefaultWarehouseBatchAndReceiveTransaction() {
        Material material = new Material();
        material.setId(3L);
        material.setDeleted(0);
        when(materialMapper.selectById(3L)).thenReturn(material);
        when(inventoryMapper.selectCount(any())).thenReturn(0L);
        when(inventoryMapper.insert(any(Inventory.class))).thenAnswer(invocation -> {
            Inventory entity = invocation.getArgument(0);
            entity.setId(99L);
            return 1;
        });
        Inventory saved = new Inventory();
        saved.setId(99L);
        saved.setMaterialId(3L);
        saved.setWarehouse("主仓库");
        saved.setBatchNo("DEFAULT");
        saved.setQuantity(new BigDecimal("25.00"));
        saved.setAvailableQuantity(new BigDecimal("25.00"));
        when(inventoryMapper.selectById(99L)).thenReturn(saved);
        when(inventoryTransactionMapper.insert(any(InventoryTransaction.class))).thenReturn(1);

        Inventory result = service.createInventory(3L, "  ", " ", new BigDecimal("25.00"), " initial stock ");

        assertEquals(new BigDecimal("25.00"), result.getAvailableQuantity());
        ArgumentCaptor<InventoryTransaction> txCaptor = ArgumentCaptor.forClass(InventoryTransaction.class);
        verify(inventoryTransactionMapper).insert(txCaptor.capture());
        InventoryTransaction tx = txCaptor.getValue();
        assertNotNull(tx.getTransactionNo());
        assertEquals("RECEIVE", tx.getTransactionType());
        assertEquals("ADJUST", tx.getReferenceType());
        assertEquals("DEFAULT", tx.getBatchNo());
        assertEquals(new BigDecimal("25.00"), tx.getBalanceAfter());
        assertEquals("initial stock", tx.getRemark());
        assertEquals(99L, tx.getReferenceId());
    }

    @Test
    void createInventoryRejectsDuplicateRecordAndNonPositiveQuantity() {
        Material material = new Material();
        material.setId(3L);
        material.setDeleted(0);
        when(materialMapper.selectById(3L)).thenReturn(material);
        when(inventoryMapper.selectCount(any())).thenReturn(1L);

        BizException duplicate = assertThrows(BizException.class,
                () -> service.createInventory(3L, "主仓库", "B1", BigDecimal.ONE, null));
        assertTrue(duplicate.getMessage().contains("已有库存记录"));
        verify(inventoryMapper, never()).insert(any(Inventory.class));

        BizException nonPositive = assertThrows(BizException.class,
                () -> service.createInventory(3L, "主仓库", "B2", BigDecimal.ZERO, null));
        assertTrue(nonPositive.getMessage().contains("大于0"));
    }

    @Test
    void adjustInventoryUsesValidTransactionTypeAndReturnsAvailableQuantity() {
        Inventory before = new Inventory();
        before.setId(1L);
        before.setMaterialId(3L);
        before.setQuantity(new BigDecimal("100.00"));
        before.setLockedQuantity(new BigDecimal("10.00"));
        before.setBatchNo("B1");
        Inventory after = new Inventory();
        after.setId(1L);
        after.setMaterialId(3L);
        after.setQuantity(new BigDecimal("150.00"));
        after.setLockedQuantity(new BigDecimal("10.00"));
        after.setAvailableQuantity(new BigDecimal("140.00"));
        when(inventoryMapper.selectById(1L)).thenReturn(before, after);
        when(inventoryMapper.update(any(), any())).thenReturn(1);
        when(inventoryTransactionMapper.insert(any(InventoryTransaction.class))).thenReturn(1);

        Inventory result = service.adjustInventory(1L, new BigDecimal("50.00"), "restock");

        assertEquals(new BigDecimal("140.00"), result.getAvailableQuantity());
        ArgumentCaptor<InventoryTransaction> txCaptor = ArgumentCaptor.forClass(InventoryTransaction.class);
        verify(inventoryTransactionMapper).insert(txCaptor.capture());
        InventoryTransaction tx = txCaptor.getValue();
        assertNotNull(tx.getTransactionNo());
        assertEquals("RECEIVE", tx.getTransactionType());
        assertEquals("ADJUST", tx.getReferenceType());
        assertEquals(new BigDecimal("150.00"), tx.getBalanceAfter());
    }

    @Test
    void adjustInventoryReservesLockedQuantityForOutboundAdjustments() {
        Inventory before = new Inventory();
        before.setId(1L);
        before.setMaterialId(3L);
        before.setQuantity(new BigDecimal("100.00"));
        before.setLockedQuantity(new BigDecimal("10.00"));
        before.setBatchNo("B1");
        when(inventoryMapper.selectById(1L)).thenReturn(before);
        when(inventoryMapper.update(isNull(), any())).thenReturn(0);

        BizException ex = assertThrows(BizException.class,
                () -> service.adjustInventory(1L, new BigDecimal("-95.00"), "issue too much"));

        assertTrue(ex.getMessage().contains("当前可用=90.00"));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Wrapper<Inventory>> wrapperCaptor = ArgumentCaptor.forClass(Wrapper.class);
        verify(inventoryMapper).update(isNull(), wrapperCaptor.capture());
        LambdaUpdateWrapper<Inventory> wrapper = (LambdaUpdateWrapper<Inventory>) wrapperCaptor.getValue();
        wrapper.getSqlSegment();
        assertEquals(1, wrapper.getParamNameValuePairs().values().stream()
                .filter(BigDecimal.class::isInstance)
                .map(BigDecimal.class::cast)
                .filter(value -> value.compareTo(new BigDecimal("105.00")) == 0)
                .count());
        verify(inventoryTransactionMapper, never()).insert(any(InventoryTransaction.class));
    }

    @Test
    void adjustInventoryRecordsIssueTransactionForOutboundAdjustments() {
        Inventory before = new Inventory();
        before.setId(1L);
        before.setMaterialId(3L);
        before.setQuantity(new BigDecimal("100.00"));
        before.setLockedQuantity(new BigDecimal("10.00"));
        before.setBatchNo("B1");
        Inventory after = new Inventory();
        after.setId(1L);
        after.setMaterialId(3L);
        after.setQuantity(new BigDecimal("80.00"));
        after.setLockedQuantity(new BigDecimal("10.00"));
        after.setAvailableQuantity(new BigDecimal("70.00"));
        when(inventoryMapper.selectById(1L)).thenReturn(before, after);
        when(inventoryMapper.update(isNull(), any())).thenReturn(1);
        when(inventoryTransactionMapper.insert(any(InventoryTransaction.class))).thenReturn(1);

        Inventory result = service.adjustInventory(1L, new BigDecimal("-20.00"), "scrap");

        assertEquals(new BigDecimal("70.00"), result.getAvailableQuantity());
        ArgumentCaptor<InventoryTransaction> txCaptor = ArgumentCaptor.forClass(InventoryTransaction.class);
        verify(inventoryTransactionMapper).insert(txCaptor.capture());
        InventoryTransaction tx = txCaptor.getValue();
        assertEquals("ISSUE", tx.getTransactionType());
        assertEquals(new BigDecimal("-20.00"), tx.getQuantity());
        assertEquals(new BigDecimal("80.00"), tx.getBalanceAfter());
    }
}
