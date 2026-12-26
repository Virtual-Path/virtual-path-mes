package com.mes.auth.service;

import com.mes.common.entity.SysAuditLog;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class AuditExportServiceTest {

    @Test
    void toCsvEscapesQuotesAndPreventsFormulaInjection() {
        SysAuditLog row = new SysAuditLog();
        row.setId(1L);
        row.setActorName("=cmd|' /C calc'!A0");
        row.setAction("auth.login");
        row.setResourceType("user");
        row.setResourceId("7");
        row.setResult("SUCCESS");
        row.setDetail("{\"note\":\"a \\\"quoted\\\" value\"}");
        row.setCreateTime(LocalDateTime.of(2026, 12, 24, 10, 0));

        String csv = AuditExportService.toCsv(List.of(row));

        assertTrue(csv.startsWith("id,createTime,actorType"));
        assertTrue(csv.contains("\"'=cmd|' /C calc'!A0\""));
        assertTrue(csv.contains("\"{\"\"note\"\":\"\"a \\\"\"quoted\\\"\" value\"\"}\""));
    }
}
