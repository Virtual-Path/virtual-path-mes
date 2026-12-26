package com.mes.common.service;

import com.mes.common.entity.SysAuditLog;
import com.mes.common.mapper.SysAuditLogMapper;
import com.mes.common.security.CurrentUser;
import com.mes.common.security.UserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditServiceTest {

    private SysAuditLogMapper mapper;
    private AuditService auditService;

    @BeforeEach
    void setUp() {
        mapper = mock(SysAuditLogMapper.class);
        auditService = new AuditService(mapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void record_persistsActorAndSanitizedDetail() {
        UserContext.set(new CurrentUser(7L, "admin", "ADMIN"));
        auditService.record("api_token.create", "api_token", "99", "SUCCESS", Map.of("name", "erp-sync"));

        ArgumentCaptor<SysAuditLog> captor = ArgumentCaptor.forClass(SysAuditLog.class);
        verify(mapper).insert(captor.capture());
        SysAuditLog row = captor.getValue();
        assertEquals(7L, row.getActorUserId());
        assertEquals("admin", row.getActorName());
        assertEquals("USER", row.getActorType());
        assertEquals("api_token.create", row.getAction());
        assertEquals("api_token", row.getResourceType());
        assertEquals("99", row.getResourceId());
        assertEquals("SUCCESS", row.getResult());
        assertTrue(row.getDetail().contains("erp-sync"));
    }

    @Test
    void record_marksApiTokenActor() {
        UserContext.set(new CurrentUser(7L, "api-token:erp-sync", "API_TOKEN", true, Set.of("dashboard")));
        auditService.record("api_token.use", "api_token", "99", "SUCCESS", Map.of());

        ArgumentCaptor<SysAuditLog> captor = ArgumentCaptor.forClass(SysAuditLog.class);
        verify(mapper).insert(captor.capture());
        assertEquals("API_TOKEN", captor.getValue().getActorType());
        assertEquals("api-token:erp-sync", captor.getValue().getActorName());
    }

    @Test
    void record_neverBreaksBusinessWhenInsertFails() {
        when(mapper.insert(any(SysAuditLog.class))).thenThrow(new RuntimeException("db down"));
        auditService.record("auth.login", "user", "1", "FAILURE", Map.of("reason", "bad_password"));
        verify(mapper).insert(any(SysAuditLog.class));
    }

    @Test
    void purgeBefore_delegatesToMapper() {
        when(mapper.deleteBefore(any())).thenReturn(3);
        assertEquals(3, auditService.purgeBefore(java.time.LocalDateTime.now().minusDays(30)));
        assertEquals(0, auditService.purgeBefore(null));
    }
}
