package com.mes.dashboard.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.dashboard.entity.DeviceStatus;
import com.mes.dashboard.mapper.DeviceStatusMapper;
import com.mes.dashboard.mapper.OeeDataMapper;
import com.mes.dashboard.mapper.ProductionStatsMapper;
import com.mes.dashboard.mapper.WorkReportStatsMapper;
import com.mes.dashboard.service.TelemetryService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DeviceManagementServiceTest {

    @Mock private DeviceStatusMapper deviceStatusMapper;
    @Mock private OeeDataMapper oeeDataMapper;
    @Mock private ProductionStatsMapper productionStatsMapper;
    @Mock private WorkReportStatsMapper workReportStatsMapper;
    @Mock private StringRedisTemplate redisTemplate;
    @Mock private TelemetryService telemetryService;

    private DashboardServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, DeviceStatus.class);
    }

    @BeforeEach
    void setUp() {
        service = new DashboardServiceImpl(deviceStatusMapper, oeeDataMapper, productionStatsMapper,
                workReportStatsMapper, redisTemplate, telemetryService, new ObjectMapper());
    }

    @Test
    void createDeviceValidatesAndNormalizesFields() {
        DeviceStatus device = new DeviceStatus();
        device.setDeviceCode(" DEV-100 ");
        device.setDeviceName(" Assembly Robot ");
        device.setProtocol("modbus tcp");
        device.setStatus("online");
        device.setTemperature(40.5);
        device.setSpeed(1200.0);
        when(deviceStatusMapper.selectCount(any())).thenReturn(0L);
        when(deviceStatusMapper.insert(any(DeviceStatus.class))).thenReturn(1);

        DeviceStatus created = service.createDevice(device);

        assertEquals("DEV-100", created.getDeviceCode());
        assertEquals("Assembly Robot", created.getDeviceName());
        assertEquals("MODBUS_TCP", created.getProtocol());
        assertEquals("ONLINE", created.getStatus());
        assertEquals(0, created.getDeleted());
        assertNotNull(created.getLastHeartbeat());
        verify(deviceStatusMapper).insert(created);
    }

    @Test
    void createDeviceRejectsDuplicateCodeAndInvalidCode() {
        DeviceStatus duplicate = new DeviceStatus();
        duplicate.setDeviceCode("DEV-001");
        duplicate.setDeviceName("Dup");
        when(deviceStatusMapper.selectCount(any())).thenReturn(1L);
        BizException dupEx = assertThrows(BizException.class, () -> service.createDevice(duplicate));
        assertTrue(dupEx.getMessage().contains("已存在"));
        verify(deviceStatusMapper, never()).insert(any(DeviceStatus.class));

        DeviceStatus invalid = new DeviceStatus();
        invalid.setDeviceCode("bad code");
        invalid.setDeviceName("Bad");
        BizException codeEx = assertThrows(BizException.class, () -> service.createDevice(invalid));
        assertTrue(codeEx.getMessage().contains("设备编码"));
    }

    @Test
    void createDeviceDefaultsStatusAndRejectsMissingName() {
        DeviceStatus noName = new DeviceStatus();
        noName.setDeviceCode("DEV-200");
        BizException nameEx = assertThrows(BizException.class, () -> service.createDevice(noName));
        assertTrue(nameEx.getMessage().contains("名称"));

        DeviceStatus device = new DeviceStatus();
        device.setDeviceCode("DEV-201");
        device.setDeviceName("Packaging Line");
        when(deviceStatusMapper.selectCount(any())).thenReturn(0L);
        when(deviceStatusMapper.insert(any(DeviceStatus.class))).thenReturn(1);
        DeviceStatus created = service.createDevice(device);
        assertEquals("OFFLINE", created.getStatus());
    }

    @Test
    void updateDeviceKeepsCodeImmutable() {
        DeviceStatus existing = existingDevice();
        when(deviceStatusMapper.selectById(1L)).thenReturn(existing);
        DeviceStatus request = new DeviceStatus();
        request.setId(1L);
        request.setDeviceCode("DEV-999");
        request.setDeviceName("Renamed");

        BizException ex = assertThrows(BizException.class, () -> service.updateDevice(request));
        assertTrue(ex.getMessage().contains("不可修改"));
        verify(deviceStatusMapper, never()).updateById(any(DeviceStatus.class));
    }

    @Test
    void updateDeviceWithIdAllowsClearingWorkstationAndLine() {
        DeviceStatus existing = existingDevice();
        when(deviceStatusMapper.selectById(1L)).thenReturn(existing);
        when(deviceStatusMapper.updateById(any(DeviceStatus.class))).thenReturn(1);
        DeviceStatus request = new DeviceStatus();
        request.setId(1L);
        request.setDeviceCode("DEV-100");
        request.setDeviceName("New Name");
        request.setDeviceType("INSPECTION");
        request.setProtocol("opc ua");
        request.setStatus("MAINTENANCE");
        request.setWorkstationId(null);
        request.setProductionLineId(null);

        DeviceStatus updated = service.updateDevice(request);

        assertEquals("New Name", updated.getDeviceName());
        assertEquals("INSPECTION", updated.getDeviceType());
        assertEquals("OPC_UA", updated.getProtocol());
        assertEquals("MAINTENANCE", updated.getStatus());
        assertNull(updated.getWorkstationId());
        assertNull(updated.getProductionLineId());
        verify(deviceStatusMapper).updateById(existing);
    }

    @Test
    void partialUpdateByCodeKeepsAssignmentsAndValidatesStatus() {
        DeviceStatus existing = existingDevice();
        when(deviceStatusMapper.selectOne(any())).thenReturn(existing);
        DeviceStatus request = new DeviceStatus();
        request.setDeviceCode("DEV-100");
        request.setDeviceName("Renamed by simulator");
        when(deviceStatusMapper.updateById(any(DeviceStatus.class))).thenReturn(1);

        DeviceStatus updated = service.updateDevice(request);
        assertEquals("Renamed by simulator", updated.getDeviceName());
        assertEquals(5L, updated.getWorkstationId());
        assertEquals(6L, updated.getProductionLineId());

        DeviceStatus bad = new DeviceStatus();
        bad.setDeviceCode("DEV-100");
        bad.setStatus("BROKEN");
        BizException ex = assertThrows(BizException.class, () -> service.updateDevice(bad));
        assertTrue(ex.getMessage().contains("状态无效"));
    }

    private DeviceStatus existingDevice() {
        DeviceStatus existing = new DeviceStatus();
        existing.setId(1L);
        existing.setDeviceCode("DEV-100");
        existing.setDeviceName("Old Name");
        existing.setDeviceType("CNC");
        existing.setStatus("ONLINE");
        existing.setWorkstationId(5L);
        existing.setProductionLineId(6L);
        existing.setDeleted(0);
        return existing;
    }
}
