package com.mes.dashboard.controller;

import com.mes.common.entity.BomItem;
import com.mes.dashboard.service.BomService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class BomControllerTest {

    @Mock
    private BomService bomService;
    @InjectMocks
    private BomController controller;

    @Test
    void bomItemEndpointsPassPathBomIdToService() {
        BomItem item = new BomItem();
        item.setId(7L);
        controller.createItem(100L, item);
        verify(bomService).createBomItem(100L, item);

        controller.updateItem(100L, item);
        verify(bomService).updateBomItem(100L, item);

        controller.deleteItem(100L, 7L);
        verify(bomService).deleteBomItem(100L, 7L);
    }
}
