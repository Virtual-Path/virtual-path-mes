package com.mes.dashboard.dispatch;

import com.mes.common.exception.BizException;
import com.mes.common.service.AuditService;
import com.mes.dashboard.entity.DispatchWhitelist;
import com.mes.dashboard.mapper.DispatchWhitelistMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class DispatchWhitelistServiceTest {

    @Mock
    private DispatchWhitelistMapper whitelistMapper;
    @Mock
    private AuditService auditService;

    private DispatchWhitelistService service;
    private final Map<Long, DispatchWhitelist> store = new LinkedHashMap<>();
    private final AtomicLong ids = new AtomicLong(50);

    @BeforeEach
    void setUp() {
        store.clear();
        service = new DispatchWhitelistService(whitelistMapper, auditService);
        lenient().when(whitelistMapper.insert(any(DispatchWhitelist.class))).thenAnswer(inv -> {
            DispatchWhitelist entry = inv.getArgument(0);
            if (entry.getId() == null) {
                entry.setId(ids.incrementAndGet());
            }
            store.put(entry.getId(), entry);
            return 1;
        });
        lenient().when(whitelistMapper.updateById(any(DispatchWhitelist.class))).thenAnswer(inv -> {
            DispatchWhitelist entry = inv.getArgument(0);
            store.put(entry.getId(), entry);
            return 1;
        });
        lenient().when(whitelistMapper.deleteById(any(Long.class))).thenAnswer(inv -> {
            store.remove(((Number) inv.getArgument(0)).longValue());
            return 1;
        });
        lenient().when(whitelistMapper.selectById(any())).thenAnswer(inv -> store.get(((Number) inv.getArgument(0)).longValue()));
        lenient().when(whitelistMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(store.values()));
        lenient().when(whitelistMapper.selectCount(any())).thenReturn(0L);
    }

    private static WhitelistRequest request(String deviceId, String pattern, String dataType, Boolean enabled, String remark) {
        WhitelistRequest request = new WhitelistRequest();
        request.setDeviceId(deviceId);
        request.setAddressPattern(pattern);
        request.setDataType(dataType);
        request.setEnabled(enabled);
        request.setRemark(remark);
        return request;
    }

    @Test
    void createNormalisesPatternDataTypeAndDefaults() {
        DispatchWhitelist created = service.create(request("line-mes-01", " HOLDING:400* ", "uint16", null, " demo "));
        assertEquals("line-mes-01", created.getDeviceId());
        assertEquals("holding:400*", created.getAddressPattern());
        assertEquals("uint16", created.getDataType());
        assertEquals(1, created.getEnabled());
        assertEquals("demo", created.getRemark());
        verify(auditService).record(eq("DISPATCH_WHITELIST_CREATE"), eq("DISPATCH_WHITELIST"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), any());

        DispatchWhitelist anyType = service.create(request("PLC-01", "*", "ANY", false, null));
        assertEquals("*", anyType.getDataType());
        assertEquals(0, anyType.getEnabled());
        assertNull(anyType.getRemark());
    }

    @Test
    void createValidatesInputsAndDuplicates() {
        assertEquals(400, assertThrows(BizException.class, () -> service.create(null)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.create(request("", "holding:*", "*", true, null))).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.create(request("bad device!", "holding:*", "*", true, null))).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.create(request("dev", "holding:*x", "*", true, null))).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.create(request("dev", "", "*", true, null))).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.create(request("dev", "holding:*", "bad type!", true, null))).getCode());
        verify(whitelistMapper, never()).insert(any(DispatchWhitelist.class));

        lenient().when(whitelistMapper.selectCount(any())).thenReturn(1L);
        BizException duplicate = assertThrows(BizException.class,
                () -> service.create(request("dev", "holding:*", "*", true, null)));
        assertTrue(duplicate.getMessage().contains("already exists"));
    }

    @Test
    void updateToggleDeleteAndMissingId() {
        DispatchWhitelist created = service.create(request("dev", "holding:*", "*", true, "first"));
        DispatchWhitelist updated = service.update(created.getId(),
                request("dev2", "holding:400*", "UInt16", false, "second"));
        assertEquals("dev2", updated.getDeviceId());
        assertEquals("holding:400*", updated.getAddressPattern());
        assertEquals("UInt16", updated.getDataType());
        assertEquals(0, updated.getEnabled());
        assertEquals("second", updated.getRemark());

        DispatchWhitelist enabled = service.setEnabled(created.getId(), true);
        assertEquals(1, enabled.getEnabled());
        verify(auditService).record(eq("DISPATCH_WHITELIST_ENABLE"), eq("DISPATCH_WHITELIST"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), any());
        assertEquals(0, service.setEnabled(created.getId(), false).getEnabled());

        service.delete(created.getId());
        assertTrue(service.list().isEmpty());
        verify(auditService).record(eq("DISPATCH_WHITELIST_DELETE"), eq("DISPATCH_WHITELIST"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), any());

        assertEquals(404, assertThrows(BizException.class, () -> service.update(created.getId(),
                request("dev", "holding:*", "*", true, null))).getCode());
        assertEquals(404, assertThrows(BizException.class, () -> service.setEnabled(created.getId(), true)).getCode());
        assertEquals(404, assertThrows(BizException.class, () -> service.delete(created.getId())).getCode());
    }

    @Test
    void listReturnsEmptyWhenMapperReturnsNull() {
        lenient().when(whitelistMapper.selectList(any())).thenReturn(null);
        List<DispatchWhitelist> entries = service.list();
        assertTrue(entries.isEmpty());
    }
}
