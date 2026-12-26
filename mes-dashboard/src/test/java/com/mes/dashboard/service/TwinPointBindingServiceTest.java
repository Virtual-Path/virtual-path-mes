package com.mes.dashboard.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.dashboard.dto.TwinBindingTestRequest;
import com.mes.dashboard.dto.TwinBindingTestResponse;
import com.mes.dashboard.dto.TwinPointBindingDTO;
import com.mes.dashboard.dto.TwinPointBindingVO;
import com.mes.dashboard.entity.TwinPointBinding;
import com.mes.dashboard.mapper.TwinPointBindingMapper;
import com.mes.dashboard.service.TwinPointBindingService.CompiledBinding;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TwinPointBindingServiceTest {

    @Mock
    private TwinPointBindingMapper bindingMapper;

    private final TwinPointMappingEngine mappingEngine = new TwinPointMappingEngine();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private TwinPointBindingService service;

    @BeforeAll
    static void initTableInfo() {
        MapperBuilderAssistant assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, TwinPointBinding.class);
    }

    @BeforeEach
    void setUp() {
        service = new TwinPointBindingService(bindingMapper, mappingEngine, objectMapper);
    }

    private static TwinPointBinding binding(Long id, String deviceId, String pointKey, String modelInstanceId,
                                            String property, String valueType, String mapping, Integer enabled,
                                            String remark) {
        TwinPointBinding entity = new TwinPointBinding();
        entity.setId(id);
        entity.setDeviceId(deviceId);
        entity.setPointKey(pointKey);
        entity.setModelInstanceId(modelInstanceId);
        entity.setProperty(property);
        entity.setValueType(valueType);
        entity.setMapping(mapping);
        entity.setEnabled(enabled);
        entity.setRemark(remark);
        entity.setDeleted(0);
        return entity;
    }

    private static TwinPointBindingDTO dto(String deviceId, String pointKey, String modelInstanceId, String property) {
        TwinPointBindingDTO dto = new TwinPointBindingDTO();
        dto.setDeviceId(deviceId);
        dto.setPointKey(pointKey);
        dto.setModelInstanceId(modelInstanceId);
        dto.setProperty(property);
        return dto;
    }

    private static void assertBizCode(int code, String messagePart, Runnable action) {
        BizException ex = assertThrows(BizException.class, action::run);
        assertEquals(code, ex.getCode(), "unexpected biz code for message: " + ex.getMessage());
        if (messagePart != null) {
            assertTrue(ex.getMessage().contains(messagePart),
                    "expected message to contain '" + messagePart + "' but was: " + ex.getMessage());
        }
    }

    /* ==================== list ==================== */

    @Test
    void listMapsEntitiesAndParsesMapping() {
        TwinPointBinding row = binding(1L, "DEV-001", "holding:40001", "st_20", "state", "enum",
                "{\"enumMap\":{\"0\":\"IDLE\",\"1\":\"RUNNING\"}}", 1, "main gate");
        row.setCreateTime(LocalDateTime.of(2026, 12, 1, 10, 0));
        row.setUpdateTime(LocalDateTime.of(2026, 12, 2, 11, 30));
        TwinPointBinding deleted = binding(2L, "DEV-001", "mqtt:speed", "st_20", "speed", "number", null, 1, null);
        deleted.setDeleted(1);
        when(bindingMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(row, deleted));

        List<TwinPointBindingVO> list = service.list(" DEV-001 ", "st_20");

        assertEquals(1, list.size(), "soft-deleted rows are filtered out");
        TwinPointBindingVO vo = list.get(0);
        assertEquals("1", vo.getId(), "id is exposed as string to protect JS precision");
        assertEquals("DEV-001", vo.getDeviceId());
        assertEquals("holding:40001", vo.getPointKey());
        assertEquals("st_20", vo.getModelInstanceId());
        assertEquals("state", vo.getProperty());
        assertEquals("enum", vo.getValueType());
        assertEquals(Map.of("enumMap", Map.of("0", "IDLE", "1", "RUNNING")), vo.getMapping());
        assertTrue(vo.isEnabled());
        assertEquals("main gate", vo.getRemark());
        assertEquals(LocalDateTime.of(2026, 12, 1, 10, 0), vo.getCreatedAt());
        assertEquals(LocalDateTime.of(2026, 12, 2, 11, 30), vo.getUpdatedAt());
    }

    @Test
    void listToleratesNullRowsAndNullMapping() {
        when(bindingMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(java.util.Arrays.asList(null, binding(3L, "DEV-002", "status", "st_10", "runState", null, null, 0, null)));
        List<TwinPointBindingVO> list = service.list(null, "");
        assertEquals(1, list.size());
        assertEquals("number", list.get(0).getValueType());
        assertTrue(list.get(0).getMapping().isEmpty());
        assertFalse(list.get(0).isEnabled());
    }

    /* ==================== create ==================== */

    @Test
    void createNormalizesFieldsAndInvalidatesCache() {
        when(bindingMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        when(bindingMapper.insert(any(TwinPointBinding.class))).thenReturn(1);

        TwinPointBindingDTO dto = dto(" DEV-001 ", " mqtt:speed ", " st_20 ", " speed ");
        dto.setValueType("NUMBER");
        Map<String, Object> mapping = new LinkedHashMap<>();
        mapping.put("scale", 0.1);
        mapping.put("offset", 2);
        mapping.put("min", 0);
        dto.setMapping(mapping);
        dto.setRemark("  scale to m/s  ");
        long revisionBefore = service.cacheRevision();

        TwinPointBindingVO vo = service.create(dto);

        ArgumentCaptor<TwinPointBinding> captor = ArgumentCaptor.forClass(TwinPointBinding.class);
        verify(bindingMapper).insert(captor.capture());
        TwinPointBinding saved = captor.getValue();
        assertEquals("DEV-001", saved.getDeviceId());
        assertEquals("mqtt:speed", saved.getPointKey());
        assertEquals("st_20", saved.getModelInstanceId());
        assertEquals("speed", saved.getProperty());
        assertEquals("number", saved.getValueType());
        assertEquals(1, saved.getEnabled());
        assertEquals(0, saved.getDeleted());
        assertEquals("scale to m/s", saved.getRemark());
        assertNotNull(saved.getCreateTime());
        assertNotNull(saved.getUpdateTime());
        assertNotNull(saved.getMapping());
        assertTrue(saved.getMapping().contains("\"scale\":0.1"));

        assertEquals("DEV-001", vo.getDeviceId());
        assertEquals("number", vo.getValueType());
        assertEquals(0.1, ((Number) vo.getMapping().get("scale")).doubleValue(), 1e-9);
        assertEquals(2, ((Number) vo.getMapping().get("offset")).intValue());
        assertTrue(vo.isEnabled());
        assertEquals("scale to m/s", vo.getRemark());
        assertNotNull(vo.getCreatedAt());
        assertTrue(service.cacheRevision() > revisionBefore, "create must invalidate the runtime snapshot");
    }

    @Test
    void createAcceptsWildcardDeviceJsonStringMappingAndDisabledFlag() {
        when(bindingMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        when(bindingMapper.insert(any(TwinPointBinding.class))).thenReturn(1);

        TwinPointBindingDTO dto = dto("*", "holding:40001", "st_20", "state");
        dto.setValueType("enum");
        dto.setMapping(" {\"enumMap\":{\"0\":\"IDLE\",\"1\":\"RUNNING\"},\"enumDefault\":\"IDLE\"} ");
        dto.setEnabled(false);

        TwinPointBindingVO vo = service.create(dto);

        ArgumentCaptor<TwinPointBinding> captor = ArgumentCaptor.forClass(TwinPointBinding.class);
        verify(bindingMapper).insert(captor.capture());
        assertEquals("*", captor.getValue().getDeviceId());
        assertEquals(0, captor.getValue().getEnabled());
        assertEquals("enum", captor.getValue().getValueType());
        assertTrue(captor.getValue().getMapping().contains("\"enumDefault\":\"IDLE\""));
        assertFalse(vo.isEnabled());
        assertEquals("IDLE", ((Map<?, ?>) vo.getMapping().get("enumMap")).get("0"));
    }

    @Test
    void createTrimsBlankRemarkAndEmptyMappingToNull() {
        when(bindingMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        when(bindingMapper.insert(any(TwinPointBinding.class))).thenReturn(1);
        TwinPointBindingDTO dto = dto("DEV-001", "status", "st_10", "state");
        dto.setRemark("   ");
        dto.setMapping(Map.of());

        TwinPointBindingVO vo = service.create(dto);

        ArgumentCaptor<TwinPointBinding> captor = ArgumentCaptor.forClass(TwinPointBinding.class);
        verify(bindingMapper).insert(captor.capture());
        assertNull(captor.getValue().getMapping());
        assertNull(captor.getValue().getRemark());
        assertEquals("number", captor.getValue().getValueType(), "valueType defaults to number");
        assertTrue(vo.getMapping().isEmpty());
    }

    @Test
    void createRejectsInvalidInputBeforeTouchingTheDatabase() {
        assertBizCode(400, "请求体", () -> service.create(null));
        assertBizCode(400, "设备 ID", () -> service.create(dto("bad id!", "mqtt:speed", "st_20", "speed")));
        assertBizCode(400, "点位键", () -> service.create(dto("DEV-1", "bad key", "st_20", "speed")));
        assertBizCode(400, "点位键", () -> service.create(dto("DEV-1", "a".repeat(129), "st_20", "speed")));
        assertBizCode(400, "模型实例 ID", () -> service.create(dto("DEV-1", "mqtt:speed", "st 20", "speed")));
        assertBizCode(400, "属性", () -> service.create(dto("DEV-1", "mqtt:speed", "st_20", "1speed")));
        assertBizCode(400, "属性", () -> service.create(dto("DEV-1", "mqtt:speed", "st_20", "")));

        TwinPointBindingDTO badType = dto("DEV-1", "mqtt:speed", "st_20", "speed");
        badType.setValueType("date");
        assertBizCode(400, "valueType", () -> service.create(badType));

        TwinPointBindingDTO badKey = dto("DEV-1", "mqtt:speed", "st_20", "speed");
        badKey.setMapping(Map.of("scal", 0.1));
        assertBizCode(400, "scal", () -> service.create(badKey));

        TwinPointBindingDTO badScale = dto("DEV-1", "mqtt:speed", "st_20", "speed");
        badScale.setMapping(Map.of("scale", "abc"));
        assertBizCode(400, "scale", () -> service.create(badScale));

        TwinPointBindingDTO badJson = dto("DEV-1", "mqtt:speed", "st_20", "speed");
        badJson.setMapping("{not-json");
        assertBizCode(400, "mapping", () -> service.create(badJson));

        TwinPointBindingDTO badShape = dto("DEV-1", "mqtt:speed", "st_20", "speed");
        badShape.setMapping(List.of(1, 2));
        assertBizCode(400, "mapping", () -> service.create(badShape));

        TwinPointBindingDTO longRemark = dto("DEV-1", "mqtt:speed", "st_20", "speed");
        longRemark.setRemark("x".repeat(256));
        assertBizCode(400, "备注", () -> service.create(longRemark));

        verify(bindingMapper, never()).selectCount(any());
        verify(bindingMapper, never()).insert(any(TwinPointBinding.class));
    }

    @Test
    void createRejectsDuplicateBinding() {
        when(bindingMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(1L);
        long revisionBefore = service.cacheRevision();

        assertBizCode(400, "已存在", () -> service.create(dto("DEV-1", "mqtt:speed", "st_20", "speed")));

        verify(bindingMapper, never()).insert(any(TwinPointBinding.class));
        assertEquals(revisionBefore, service.cacheRevision());
    }

    /* ==================== update ==================== */

    @Test
    void updateRejectsMissingOrDeletedBinding() {
        assertBizCode(400, "绑定 ID", () -> service.update(null, dto("DEV-1", "mqtt:speed", "st_20", "speed")));
        when(bindingMapper.selectById(1L)).thenReturn(null);
        assertBizCode(404, "不存在", () -> service.update(1L, dto("DEV-1", "mqtt:speed", "st_20", "speed")));

        TwinPointBinding deleted = binding(2L, "DEV-1", "mqtt:speed", "st_20", "speed", "number", null, 1, null);
        deleted.setDeleted(1);
        when(bindingMapper.selectById(2L)).thenReturn(deleted);
        assertBizCode(404, "不存在", () -> service.update(2L, dto("DEV-1", "mqtt:speed", "st_20", "speed")));
        verify(bindingMapper, never()).updateById(any(TwinPointBinding.class));
    }

    @Test
    void updateAppliesChangesAndInvalidatesCache() {
        TwinPointBinding existing = binding(5L, "DEV-1", "mqtt:speed", "st_20", "speed", "number", null, 1, "old");
        when(bindingMapper.selectById(5L)).thenReturn(existing);
        when(bindingMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        when(bindingMapper.updateById(any(TwinPointBinding.class))).thenReturn(1);
        long revisionBefore = service.cacheRevision();

        TwinPointBindingDTO dto = dto("DEV-2", "holding:40001", "st_30", "temperature");
        dto.setValueType("enum");
        dto.setMapping(Map.of("enumMap", Map.of("1", "RUNNING"), "enumDefault", "IDLE"));
        dto.setEnabled(true);

        TwinPointBindingVO vo = service.update(5L, dto);

        verify(bindingMapper).updateById(existing);
        assertEquals("5", vo.getId());
        assertEquals("DEV-2", vo.getDeviceId());
        assertEquals("holding:40001", existing.getPointKey());
        assertEquals("st_30", existing.getModelInstanceId());
        assertEquals("temperature", existing.getProperty());
        assertEquals("enum", existing.getValueType());
        assertEquals(1, existing.getEnabled());
        assertTrue(existing.getMapping().contains("enumDefault"));
        assertNotNull(existing.getUpdateTime());
        assertTrue(service.cacheRevision() > revisionBefore);
    }

    /* ==================== delete ==================== */

    @Test
    void deleteRemovesExistingBindingAndInvalidatesCache() {
        TwinPointBinding existing = binding(7L, "DEV-1", "mqtt:speed", "st_20", "speed", "number", null, 1, null);
        when(bindingMapper.selectById(7L)).thenReturn(existing);
        long revisionBefore = service.cacheRevision();

        service.delete(7L);

        verify(bindingMapper).deleteById(7L);
        assertTrue(service.cacheRevision() > revisionBefore);
    }

    @Test
    void deleteRejectsMissingBinding() {
        assertBizCode(400, "绑定 ID", () -> service.delete(null));
        when(bindingMapper.selectById(9L)).thenReturn(null);
        assertBizCode(404, "不存在", () -> service.delete(9L));
        verify(bindingMapper, never()).deleteById(any(Long.class));
    }

    /* ==================== dry-run test ==================== */

    @Test
    void testDryRunMapsInlineSpec() {
        TwinBindingTestRequest request = new TwinBindingTestRequest();
        request.setRawValue(150);
        request.setValueType("number");
        Map<String, Object> mapping = new LinkedHashMap<>();
        mapping.put("scale", 0.1);
        mapping.put("max", 10);
        request.setMapping(mapping);

        TwinBindingTestResponse response = service.test(request);

        assertEquals(150, response.getRawValue());
        assertEquals("number", response.getValueType());
        assertEquals(10.0, ((Number) response.getValue()).doubleValue(), 1e-9);
        assertNull(response.getBindingId());
        verify(bindingMapper, never()).selectById(any());
    }

    @Test
    void testDryRunUsesSavedBindingAndSupportsOverrides() {
        TwinPointBinding existing = binding(3L, "DEV-1", "holding:40001", "st_20", "state", "enum",
                "{\"enumMap\":{\"0\":\"IDLE\",\"1\":\"RUNNING\"}}", 1, null);
        when(bindingMapper.selectById(3L)).thenReturn(existing);

        TwinBindingTestRequest saved = new TwinBindingTestRequest();
        saved.setId(3L);
        saved.setRawValue(1);
        TwinBindingTestResponse response = service.test(saved);
        assertEquals("RUNNING", response.getValue());
        assertEquals("enum", response.getValueType());
        assertEquals(3L, response.getBindingId());

        TwinBindingTestRequest override = new TwinBindingTestRequest();
        override.setId(3L);
        override.setRawValue(2);
        override.setValueType("number");
        override.setMapping(Map.of("scale", 10));
        TwinBindingTestResponse overridden = service.test(override);
        assertEquals(20.0, ((Number) overridden.getValue()).doubleValue(), 1e-9);
        assertEquals("number", overridden.getValueType());
    }

    @Test
    void testDryRunReportsMappingErrorsAsBusinessErrors() {
        TwinBindingTestRequest missingRaw = new TwinBindingTestRequest();
        missingRaw.setValueType("number");
        assertBizCode(400, "rawValue", () -> service.test(missingRaw));
        assertBizCode(400, "请求体", () -> service.test(null));

        TwinBindingTestRequest unmatched = new TwinBindingTestRequest();
        unmatched.setRawValue(9);
        unmatched.setValueType("enum");
        unmatched.setMapping(Map.of("enumMap", Map.of("1", "RUNNING")));
        BizException ex = assertThrows(BizException.class, () -> service.test(unmatched));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("映射试算失败"));
        assertTrue(ex.getMessage().contains("枚举映射未命中"));

        TwinBindingTestRequest missingBinding = new TwinBindingTestRequest();
        missingBinding.setId(404L);
        missingBinding.setRawValue(1);
        when(bindingMapper.selectById(404L)).thenReturn(null);
        assertBizCode(404, "不存在", () -> service.test(missingBinding));
    }

    /* ==================== runtime snapshot cache ==================== */

    @Test
    void runtimeSnapshotCompilesBindingsAndCachesUntilInvalidated() {
        TwinPointBinding speed = binding(1L, "DEV-001", "mqtt:speed", "st_20", "speed", "number",
                "{\"scale\":0.1}", 1, null);
        TwinPointBinding wildcard = binding(2L, "*", "status", "st_10", "state", "enum",
                "{\"enumMap\":{\"ONLINE\":\"RUNNING\"}}", 1, null);
        TwinPointBinding badJson = binding(3L, "DEV-001", "mqtt:x", "st_20", "x", "number", "{bad-json", 1, null);
        TwinPointBinding badType = binding(4L, "DEV-001", "mqtt:y", "st_20", "y", "weird", null, 1, null);
        when(bindingMapper.selectList(any(LambdaQueryWrapper.class)))
                .thenReturn(List.of(speed, wildcard, badJson, badType));

        List<CompiledBinding> deviceBindings = service.getBindingsForDevice(" DEV-001 ");
        assertEquals(2, deviceBindings.size());
        CompiledBinding first = deviceBindings.get(0);
        assertEquals(1L, first.id());
        assertEquals("mqtt:speed", first.pointKey());
        assertEquals("st_20", first.modelInstanceId());
        assertEquals("speed", first.property());
        assertEquals("number", first.valueType());
        assertEquals(0.1, ((Number) first.mapping().get("scale")).doubleValue(), 1e-9);
        assertEquals(2L, deviceBindings.get(1).id());
        assertEquals(2, service.cachedBindingCount());

        // Other devices only see wildcard bindings; still no reload.
        List<CompiledBinding> otherBindings = service.getBindingsForDevice("DEV-999");
        assertEquals(1, otherBindings.size());
        assertEquals(2L, otherBindings.get(0).id());
        service.getBindingsForDevice("DEV-001");
        verify(bindingMapper, times(1)).selectList(any(LambdaQueryWrapper.class));

        // CRUD invalidation forces a reload on next access.
        service.invalidateCache();
        when(bindingMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(speed));
        assertEquals(1, service.cachedBindingCount());
        verify(bindingMapper, times(2)).selectList(any(LambdaQueryWrapper.class));
        assertEquals(1, service.getBindingsForDevice("DEV-001").size());
        assertTrue(service.getBindingsForDevice("*").isEmpty(), "only exact-device bindings remain after reload");
        assertTrue(service.getBindingsForDevice(null).isEmpty(), "no wildcard bindings → empty list");
    }
}
