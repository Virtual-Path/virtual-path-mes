package com.mes.dashboard.service.impl;

import com.mes.common.entity.ProductionLine;
import com.mes.common.entity.Workstation;
import com.mes.common.exception.BizException;
import com.mes.common.mapper.ProductionLineMapper;
import com.mes.common.mapper.WorkstationMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BasicDataServiceTest {

    @Mock
    private ProductionLineMapper productionLineMapper;
    @Mock
    private WorkstationMapper workstationMapper;
    @InjectMocks
    private ProductionLineServiceImpl productionLineService;
    @InjectMocks
    private WorkstationServiceImpl workstationService;

    @Test
    void createProductionLineRejectsDuplicateCode() {
        ProductionLine line = new ProductionLine();
        line.setLineCode(" LINE-001 ");
        line.setLineName(" Line A ");
        line.setStatus("normal");
        when(productionLineMapper.selectCount(any())).thenReturn(1L);

        BizException ex = assertThrows(BizException.class, () -> productionLineService.createProductionLine(line));
        assertTrue(ex.getMessage().contains("已存在"));
        verify(productionLineMapper, never()).insert(any(ProductionLine.class));
    }

    @Test
    void deleteProductionLineBlockedWhenWorkstationsExist() {
        ProductionLine line = new ProductionLine();
        line.setId(1L);
        when(productionLineMapper.selectById(1L)).thenReturn(line);
        when(productionLineMapper.countActiveWorkstations(1L)).thenReturn(2L);

        BizException ex = assertThrows(BizException.class, () -> productionLineService.deleteProductionLine(1L));
        assertTrue(ex.getMessage().contains("工位"));
        verify(productionLineMapper, never()).deleteById(anyLong());
    }

    @Test
    void createWorkstationRequiresExistingProductionLine() {
        Workstation station = new Workstation();
        station.setWorkstationCode("WS-900");
        station.setWorkstationName("New Station");
        station.setProductionLineId(99L);
        when(productionLineMapper.selectById(99L)).thenReturn(null);

        BizException ex = assertThrows(BizException.class, () -> workstationService.createWorkstation(station));
        assertTrue(ex.getMessage().contains("生产线不存在"));
        verify(workstationMapper, never()).insert(any(Workstation.class));
    }

    @Test
    void deleteWorkstationBlockedWhenReferencedByOrdersDevicesOrSchedules() {
        Workstation station = new Workstation();
        station.setId(4L);
        when(workstationMapper.selectById(4L)).thenReturn(station);
        when(workstationMapper.countActiveWorkOrders(4L)).thenReturn(1L);

        BizException ex = assertThrows(BizException.class, () -> workstationService.deleteWorkstation(4L));
        assertTrue(ex.getMessage().contains("无法删除"));
        verify(workstationMapper, never()).deleteById(anyLong());
    }

    @Test
    void createWorkstationDefaultsCapacityAndNormalizesStatus() {
        Workstation station = new Workstation();
        station.setWorkstationCode(" WS-901 ");
        station.setWorkstationName(" Station 901 ");
        station.setProductionLineId(1L);
        station.setStatus("idle");
        ProductionLine line = new ProductionLine();
        line.setId(1L);
        line.setDeleted(0);
        when(productionLineMapper.selectById(1L)).thenReturn(line);
        when(workstationMapper.selectCount(any())).thenReturn(0L);
        when(workstationMapper.insert(any(Workstation.class))).thenReturn(1);

        Workstation created = workstationService.createWorkstation(station);

        assertEquals("WS-901", created.getWorkstationCode());
        assertEquals("IDLE", created.getStatus());
        assertEquals(100, created.getCapacityPerHour());
        assertEquals(0, created.getIsBottleneck());
        assertEquals(0, created.getDeleted());
        verify(workstationMapper).insert(created);
    }
}
