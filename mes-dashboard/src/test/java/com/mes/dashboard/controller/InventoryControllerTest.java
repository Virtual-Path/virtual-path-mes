package com.mes.dashboard.controller;

import com.mes.common.result.Result;
import com.mes.dashboard.entity.Inventory;
import com.mes.dashboard.service.BomService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InventoryControllerTest {

    @Mock
    private BomService bomService;
    @InjectMocks
    private InventoryController controller;

    @Test
    void createInventoryPassesParamsToService() {
        Inventory created = new Inventory();
        created.setId(9L);
        when(bomService.createInventory(eq(5L), eq("主仓库"), eq("B1"),
                eq(new BigDecimal("10.50")), eq("init"))).thenReturn(created);
        Map<String, Object> params = new HashMap<>();
        params.put("materialId", "5");
        params.put("warehouse", "主仓库");
        params.put("batchNo", "B1");
        params.put("quantity", "10.50");
        params.put("remark", "init");

        Result<Inventory> result = controller.create(params);

        assertEquals(200, result.getCode());
        assertSame(created, result.getData());
        verify(bomService).createInventory(5L, "主仓库", "B1", new BigDecimal("10.50"), "init");
    }

    @Test
    void createInventoryRejectsMissingOrMalformedParams() {
        assertEquals(400, controller.create(new HashMap<>()).getCode());

        Map<String, Object> bad = new HashMap<>();
        bad.put("materialId", "abc");
        bad.put("quantity", "10");
        assertEquals(400, controller.create(bad).getCode());
    }
}
