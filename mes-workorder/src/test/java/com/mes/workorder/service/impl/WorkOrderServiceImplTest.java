package com.mes.workorder.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.mes.common.entity.Bom;
import com.mes.common.entity.BomItem;
import com.mes.common.entity.Material;
import com.mes.common.exception.BizException;
import com.mes.workorder.dto.CreateWorkOrderDTO;
import com.mes.workorder.dto.MaterialMovementDTO;
import com.mes.workorder.entity.InventoryRecord;
import com.mes.workorder.entity.InventoryTransactionRecord;
import com.mes.workorder.entity.WorkOrder;
import com.mes.workorder.entity.WorkOrderMaterialIssue;
import com.mes.workorder.mapper.BomDataMapper;
import com.mes.workorder.mapper.BomItemDataMapper;
import com.mes.workorder.mapper.InventoryRecordMapper;
import com.mes.workorder.mapper.InventoryTransactionRecordMapper;
import com.mes.workorder.mapper.MaterialDataMapper;
import com.mes.workorder.mapper.WorkOrderMapper;
import com.mes.workorder.mapper.WorkOrderMaterialIssueMapper;
import com.mes.workorder.mapper.WorkReportMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkOrderServiceImplTest {

    @Mock private WorkReportMapper workReportMapper;
    @Mock private WorkOrderMapper workOrderMapper;
    @Mock private StringRedisTemplate stringRedisTemplate;
    @Mock private MaterialDataMapper materialDataMapper;
    @Mock private BomDataMapper bomDataMapper;
    @Mock private BomItemDataMapper bomItemDataMapper;
    @Mock private InventoryRecordMapper inventoryRecordMapper;
    @Mock private InventoryTransactionRecordMapper transactionMapper;
    @Mock private WorkOrderMaterialIssueMapper materialIssueMapper;

    private WorkOrderServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, WorkOrder.class);
        TableInfoHelper.initTableInfo(assistant, Bom.class);
        TableInfoHelper.initTableInfo(assistant, BomItem.class);
        TableInfoHelper.initTableInfo(assistant, WorkOrderMaterialIssue.class);
        TableInfoHelper.initTableInfo(assistant, InventoryRecord.class);
        TableInfoHelper.initTableInfo(assistant, InventoryTransactionRecord.class);
        TableInfoHelper.initTableInfo(assistant, Material.class);
    }

    @BeforeEach
    void setUp() {
        service = new WorkOrderServiceImpl(workReportMapper, workOrderMapper, stringRedisTemplate,
                materialDataMapper, bomDataMapper, bomItemDataMapper, inventoryRecordMapper,
                transactionMapper, materialIssueMapper);
        ReflectionTestUtils.setField(service, "baseMapper", workOrderMapper);
    }

    @Test
    void createLinksProductAndPrefersPublishedBom() {
        Material product = material(8L, "FIN-001", "Phone Shell", "A6061", "pcs");
        Bom draft = bom(11L, 8L, "DRAFT", "BOM-DRAFT");
        Bom published = bom(10L, 8L, "PUBLISHED", "BOM-PUB");
        CreateWorkOrderDTO dto = new CreateWorkOrderDTO();
        dto.setOrderNo("WO-TEST-1");
        dto.setProductId(8L);
        dto.setPlanQuantity(100);
        dto.setProductModel(null);
        when(workOrderMapper.selectCount(any())).thenReturn(0L);
        when(materialDataMapper.selectById(8L)).thenReturn(product);
        when(bomDataMapper.selectList(any())).thenReturn(List.of(draft, published));
        when(workOrderMapper.insert(any(WorkOrder.class))).thenReturn(1);

        WorkOrder created = service.create(dto);

        ArgumentCaptor<WorkOrder> captor = ArgumentCaptor.forClass(WorkOrder.class);
        verify(workOrderMapper).insert(captor.capture());
        WorkOrder saved = captor.getValue();
        assertEquals(8L, saved.getProductId());
        assertEquals(10L, saved.getBomId());
        assertEquals("Phone Shell", saved.getProductName());
        assertEquals("A6061", saved.getProductModel());
        assertEquals(0, saved.getFinishedStockPosted());
        assertEquals("WO-TEST-1", created.getOrderNo());
    }

    @Test
    void createRejectsBomThatDoesNotMatchProduct() {
        Bom bom = bom(10L, 9L, "PUBLISHED", "BOM-PUB");
        CreateWorkOrderDTO dto = new CreateWorkOrderDTO();
        dto.setProductId(8L);
        dto.setBomId(10L);
        dto.setPlanQuantity(10);
        when(bomDataMapper.selectById(10L)).thenReturn(bom);

        BizException ex = assertThrows(BizException.class, () -> service.create(dto));
        assertTrue(ex.getMessage().contains("不匹配"));
    }

    @Test
    void materialRequirementsCalculateScrapAndNetIssued() {
        WorkOrder wo = workOrder(1L, 100, "ISSUED");
        wo.setBomId(10L);
        wo.setProductId(8L);
        when(workOrderMapper.selectById(1L)).thenReturn(wo);
        when(bomDataMapper.selectById(10L)).thenReturn(bom(10L, 8L, "PUBLISHED", "BOM-PUB"));
        BomItem item = new BomItem();
        item.setMaterialId(1L);
        item.setQuantity(new BigDecimal("2"));
        item.setScrapRate(new BigDecimal("5"));
        item.setUnit("kg");
        when(bomItemDataMapper.selectList(any())).thenReturn(List.of(item));
        WorkOrderMaterialIssue issue = new WorkOrderMaterialIssue();
        issue.setWorkOrderId(1L);
        issue.setMaterialId(1L);
        issue.setIssuedQuantity(new BigDecimal("100"));
        issue.setReturnedQuantity(new BigDecimal("20"));
        when(materialIssueMapper.selectList(any())).thenReturn(List.of(issue));
        Material raw = material(1L, "RAW-001", "Aluminum Sheet", "2mm", "kg");
        doReturn(List.of(raw)).when(materialDataMapper).selectBatchIds(anyCollection());
        InventoryRecord stock = stock(5L, 1L, new BigDecimal("200"), new BigDecimal("10"), new BigDecimal("190"));
        when(inventoryRecordMapper.selectList(any())).thenReturn(List.of(stock));

        Map<String, Object> view = service.getMaterialRequirements(1L);

        assertEquals(Boolean.TRUE, view.get("hasBom"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> items = (List<Map<String, Object>>) view.get("items");
        assertEquals(1, items.size());
        Map<String, Object> line = items.get(0);
        assertEquals(0, new BigDecimal("210").compareTo((BigDecimal) line.get("requiredQuantity")));
        assertEquals(0, new BigDecimal("80").compareTo((BigDecimal) line.get("issuedQuantity")));
        assertEquals(0, new BigDecimal("130").compareTo((BigDecimal) line.get("remainingQuantity")));
        assertEquals(0, new BigDecimal("190").compareTo((BigDecimal) line.get("availableQuantity")));
        assertEquals(Boolean.TRUE, line.get("sufficient"));
        @SuppressWarnings("unchecked")
        Map<String, Object> summary = (Map<String, Object>) view.get("summary");
        assertEquals(1, summary.get("pendingItems"));
    }

    @Test
    void issueMaterialDeductsStockAndRecordsTransaction() {
        WorkOrder wo = workOrder(1L, 100, "ISSUED");
        wo.setBomId(10L);
        wo.setProductId(8L);
        when(workOrderMapper.selectById(1L)).thenReturn(wo);
        when(bomDataMapper.selectById(10L)).thenReturn(bom(10L, 8L, "PUBLISHED", "BOM-PUB"));
        BomItem item = new BomItem();
        item.setMaterialId(1L);
        item.setQuantity(new BigDecimal("1.3"));
        item.setScrapRate(BigDecimal.ZERO);
        item.setUnit("kg");
        when(bomItemDataMapper.selectList(any())).thenReturn(List.of(item));
        when(materialIssueMapper.selectList(any())).thenReturn(List.of());
        Material raw = material(1L, "RAW-001", "Aluminum Sheet", "2mm", "kg");
        doReturn(List.of(raw)).when(materialDataMapper).selectBatchIds(anyCollection());
        InventoryRecord stock = stock(5L, 1L, new BigDecimal("200"), new BigDecimal("10"), new BigDecimal("190"));
        when(inventoryRecordMapper.selectList(any())).thenReturn(List.of(stock));
        when(inventoryRecordMapper.update(any(), any())).thenReturn(1);
        InventoryRecord after = stock(5L, 1L, new BigDecimal("60"), new BigDecimal("10"), new BigDecimal("50"));
        when(inventoryRecordMapper.selectById(5L)).thenReturn(after);
        when(materialIssueMapper.selectOne(any())).thenReturn(null);
        when(materialIssueMapper.insert(any(WorkOrderMaterialIssue.class))).thenReturn(1);

        MaterialMovementDTO dto = new MaterialMovementDTO();
        dto.setMaterialId(1L);
        dto.setQuantity(new BigDecimal("130"));
        dto.setRemark("first issue");
        service.issueMaterial(1L, dto);

        ArgumentCaptor<InventoryTransactionRecord> txCaptor = ArgumentCaptor.forClass(InventoryTransactionRecord.class);
        verify(transactionMapper).insert(txCaptor.capture());
        InventoryTransactionRecord tx = txCaptor.getValue();
        assertEquals("ISSUE", tx.getTransactionType());
        assertEquals(0, new BigDecimal("-130").compareTo(tx.getQuantity()));
        assertEquals(0, new BigDecimal("60").compareTo(tx.getBalanceAfter()));
        assertEquals("WORK_ORDER", tx.getReferenceType());
        assertEquals(1L, tx.getReferenceId());

        ArgumentCaptor<WorkOrderMaterialIssue> issueCaptor = ArgumentCaptor.forClass(WorkOrderMaterialIssue.class);
        verify(materialIssueMapper).insert(issueCaptor.capture());
        WorkOrderMaterialIssue savedIssue = issueCaptor.getValue();
        assertEquals(0, new BigDecimal("130").compareTo(savedIssue.getIssuedQuantity()));
        assertEquals(0, new BigDecimal("130").compareTo(savedIssue.getRequiredQuantity()));
    }

    @Test
    void issueMaterialRejectsInsufficientStockWithoutUpdatingInventory() {
        WorkOrder wo = workOrder(1L, 100, "IN_PRODUCTION");
        wo.setBomId(10L);
        wo.setProductId(8L);
        when(workOrderMapper.selectById(1L)).thenReturn(wo);
        when(bomDataMapper.selectById(10L)).thenReturn(bom(10L, 8L, "PUBLISHED", "BOM-PUB"));
        BomItem item = new BomItem();
        item.setMaterialId(1L);
        item.setQuantity(new BigDecimal("2"));
        item.setUnit("kg");
        when(bomItemDataMapper.selectList(any())).thenReturn(List.of(item));
        when(materialIssueMapper.selectList(any())).thenReturn(List.of());
        Material raw = material(1L, "RAW-001", "Aluminum Sheet", "2mm", "kg");
        doReturn(List.of(raw)).when(materialDataMapper).selectBatchIds(anyCollection());
        InventoryRecord stock = stock(5L, 1L, new BigDecimal("50"), new BigDecimal("0"), new BigDecimal("50"));
        when(inventoryRecordMapper.selectList(any())).thenReturn(List.of(stock));

        MaterialMovementDTO dto = new MaterialMovementDTO();
        dto.setMaterialId(1L);
        dto.setQuantity(new BigDecimal("80"));

        BizException ex = assertThrows(BizException.class, () -> service.issueMaterial(1L, dto));
        assertTrue(ex.getMessage().contains("可用库存不足"));
        verify(inventoryRecordMapper, never()).update(any(), any());
        verify(transactionMapper, never()).insert(any(InventoryTransactionRecord.class));
    }

    @Test
    void returnMaterialAddsStockAndUpdatesReturnedQuantity() {
        WorkOrder wo = workOrder(1L, 100, "IN_PRODUCTION");
        wo.setBomId(10L);
        wo.setProductId(8L);
        when(workOrderMapper.selectById(1L)).thenReturn(wo);
        when(bomDataMapper.selectById(10L)).thenReturn(bom(10L, 8L, "PUBLISHED", "BOM-PUB"));
        BomItem item = new BomItem();
        item.setMaterialId(1L);
        item.setQuantity(new BigDecimal("1"));
        item.setUnit("kg");
        when(bomItemDataMapper.selectList(any())).thenReturn(List.of(item));
        WorkOrderMaterialIssue issue = new WorkOrderMaterialIssue();
        issue.setId(7L);
        issue.setWorkOrderId(1L);
        issue.setMaterialId(1L);
        issue.setIssuedQuantity(new BigDecimal("80"));
        issue.setReturnedQuantity(BigDecimal.ZERO);
        when(materialIssueMapper.selectList(any())).thenReturn(List.of(issue));
        when(materialIssueMapper.selectOne(any())).thenReturn(issue);
        Material raw = material(1L, "RAW-001", "Aluminum Sheet", "2mm", "kg");
        doReturn(List.of(raw)).when(materialDataMapper).selectBatchIds(anyCollection());
        InventoryRecord stock = stock(5L, 1L, new BigDecimal("20"), new BigDecimal("0"), new BigDecimal("20"));
        when(inventoryRecordMapper.selectList(any())).thenReturn(List.of(stock));
        when(inventoryRecordMapper.update(any(), any())).thenReturn(1);
        InventoryRecord after = stock(5L, 1L, new BigDecimal("50"), new BigDecimal("0"), new BigDecimal("50"));
        when(inventoryRecordMapper.selectById(5L)).thenReturn(after);

        MaterialMovementDTO dto = new MaterialMovementDTO();
        dto.setMaterialId(1L);
        dto.setQuantity(new BigDecimal("30"));
        service.returnMaterial(1L, dto);

        ArgumentCaptor<InventoryTransactionRecord> txCaptor = ArgumentCaptor.forClass(InventoryTransactionRecord.class);
        verify(transactionMapper).insert(txCaptor.capture());
        assertEquals("RETURN", txCaptor.getValue().getTransactionType());
        assertEquals(0, new BigDecimal("30").compareTo(txCaptor.getValue().getQuantity()));
        assertEquals(0, new BigDecimal("50").compareTo(txCaptor.getValue().getBalanceAfter()));
        verify(materialIssueMapper).updateById(issue);
        assertEquals(0, new BigDecimal("30").compareTo(issue.getReturnedQuantity()));
        assertEquals(0, new BigDecimal("80").compareTo(issue.getIssuedQuantity()));
    }

    @Test
    void completePostsFinishedGoodsOnce() {
        WorkOrder wo = workOrder(2L, 100, "IN_PRODUCTION");
        wo.setProductId(8L);
        wo.setCompletedQuantity(40);
        wo.setFinishedStockPosted(0);
        when(workOrderMapper.selectById(2L)).thenReturn(wo);
        when(materialDataMapper.selectById(8L))
                .thenReturn(material(8L, "FIN-001", "Phone Shell", "A6061", "pcs"));
        InventoryRecord existing = stock(9L, 8L, new BigDecimal("100"), BigDecimal.ZERO, new BigDecimal("100"));
        when(inventoryRecordMapper.selectOne(any())).thenReturn(existing);
        when(inventoryRecordMapper.update(any(), any())).thenReturn(1);
        when(inventoryRecordMapper.selectById(9L))
                .thenReturn(stock(9L, 8L, new BigDecimal("140"), BigDecimal.ZERO, new BigDecimal("140")));
        when(workOrderMapper.updateById(any(WorkOrder.class))).thenReturn(1);

        service.complete(2L);

        assertEquals("COMPLETED", wo.getStatus());
        assertEquals(1, wo.getFinishedStockPosted());
        ArgumentCaptor<InventoryTransactionRecord> txCaptor = ArgumentCaptor.forClass(InventoryTransactionRecord.class);
        verify(transactionMapper).insert(txCaptor.capture());
        InventoryTransactionRecord tx = txCaptor.getValue();
        assertEquals("RECEIVE", tx.getTransactionType());
        assertEquals(0, new BigDecimal("40").compareTo(tx.getQuantity()));
        assertEquals(0, new BigDecimal("140").compareTo(tx.getBalanceAfter()));
        assertEquals("WORK_ORDER", tx.getReferenceType());
        verify(workOrderMapper, times(2)).updateById(any(WorkOrder.class));
    }

    @Test
    void deleteRejectsInProductionOrder() {
        WorkOrder wo = workOrder(3L, 100, "IN_PRODUCTION");
        when(workOrderMapper.selectById(3L)).thenReturn(wo);

        var result = service.delete(3L);

        assertEquals(500, result.getCode());
        verify(workOrderMapper, never()).deleteById(eq(3L));
    }

    private WorkOrder workOrder(Long id, int planQuantity, String status) {
        WorkOrder wo = new WorkOrder();
        wo.setId(id);
        wo.setOrderNo("WO-" + id);
        wo.setPlanQuantity(planQuantity);
        wo.setCompletedQuantity(0);
        wo.setStatus(status);
        wo.setDeleted(0);
        return wo;
    }

    private Material material(Long id, String code, String name, String spec, String unit) {
        Material material = new Material();
        material.setId(id);
        material.setMaterialCode(code);
        material.setMaterialName(name);
        material.setSpec(spec);
        material.setUnit(unit);
        material.setDeleted(0);
        return material;
    }

    private Bom bom(Long id, Long productId, String status, String code) {
        Bom bom = new Bom();
        bom.setId(id);
        bom.setProductId(productId);
        bom.setStatus(status);
        bom.setBomCode(code);
        bom.setBomName(code + " name");
        bom.setProductQuantity(BigDecimal.ONE);
        bom.setDeleted(0);
        return bom;
    }

    private InventoryRecord stock(Long id, Long materialId, BigDecimal quantity, BigDecimal locked, BigDecimal available) {
        InventoryRecord record = new InventoryRecord();
        record.setId(id);
        record.setMaterialId(materialId);
        record.setWarehouse("Main");
        record.setBatchNo("B1");
        record.setQuantity(quantity);
        record.setLockedQuantity(locked);
        record.setAvailableQuantity(available);
        return record;
    }
}
