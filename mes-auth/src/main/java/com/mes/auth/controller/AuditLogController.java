package com.mes.auth.controller;

import com.mes.auth.service.AuditExportService;
import com.mes.common.entity.SysAuditLog;
import com.mes.common.result.PageResult;
import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.common.security.RequireRole;
import com.mes.common.service.AuditService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Admin audit log query and export endpoints.
 */
@RestController
@RequestMapping("/auth/audit-log")
@RequiredArgsConstructor
@Tag(name = "审计日志", description = "结构化审计日志查询与导出接口（仅管理员）")
@RequireRole("ADMIN")
@RequirePermission("user:manage")
public class AuditLogController {

    private final AuditService auditService;

    @GetMapping("/page")
    @Operation(summary = "分页查询审计日志")
    public Result<PageResult<SysAuditLog>> page(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) String actorType,
            @RequestParam(required = false) String resourceType,
            @RequestParam(required = false) String resourceId,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endTime,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size) {
        return Result.ok(auditService.query(action, actorUserId, actorType, resourceType, resourceId, result,
                startTime, endTime, keyword, current, size));
    }

    @GetMapping("/export")
    @Operation(summary = "导出审计日志 CSV")
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) Long actorUserId,
            @RequestParam(required = false) String actorType,
            @RequestParam(required = false) String resourceType,
            @RequestParam(required = false) String resourceId,
            @RequestParam(required = false) String result,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startTime,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endTime,
            @RequestParam(required = false) String keyword) {
        List<SysAuditLog> rows = auditService.export(action, actorUserId, actorType, resourceType, resourceId,
                result, startTime, endTime, keyword);
        String csv = AuditExportService.toCsv(rows);
        String filename = "audit-log-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + ".csv";
        byte[] bytes = ("\uFEFF" + csv).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(bytes);
    }
}
