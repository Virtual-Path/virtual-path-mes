package com.mes.common.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.entity.SysAuditLog;
import com.mes.common.mapper.SysAuditLogMapper;
import com.mes.common.result.PageResult;
import com.mes.common.security.AuditLog;
import com.mes.common.security.CurrentUser;
import com.mes.common.security.UserContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Shared audit writer and query service for security-sensitive operations.
 *
 * <p>Writes an append-only row to {@code sys_audit_log} and emits a matching
 * {@code AUDIT} logger record. Persistence failures never break the business
 * operation; they are logged and swallowed. Secrets and raw tokens must never
 * be passed in {@code detail}.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_DETAIL_LENGTH = 4000;
    private static final int MAX_EXPORT_SIZE = 5000;

    private final SysAuditLogMapper auditLogMapper;

    public void record(String action, String resourceType, String resourceId, String result) {
        record(action, resourceType, resourceId, result, Map.of());
    }

    public void record(String action, String resourceType, String resourceId, String result,
                       Map<String, ?> detail) {
        CurrentUser user = UserContext.get();
        Long actorUserId = user == null ? null : user.getUserId();
        String actorName = user == null ? null : user.getUsername();
        String actorType;
        if (user == null) {
            actorType = "SYSTEM";
        } else if (user.isApiToken()) {
            actorType = "API_TOKEN";
        } else {
            actorType = "USER";
        }
        record(action, actorUserId, actorName, actorType, resourceType, resourceId, result, detail, null);
    }

    public void recordAnonymous(String action, String resourceType, String resourceId, String result,
                                Map<String, ?> detail, String ipAddress) {
        record(action, null, null, "ANONYMOUS", resourceType, resourceId, result, detail, ipAddress);
    }

    public void record(String action, Long actorUserId, String actorName, String actorType,
                       String resourceType, String resourceId, String result,
                       Map<String, ?> detail, String ipAddress) {
        String detailJson = serializeDetail(detail);
        try {
            AuditLog.event(action, actorName == null ? actorType : actorName,
                    (resourceType == null ? "-" : resourceType) + (resourceId == null ? "" : ":" + resourceId),
                    result, detailJson);
        } catch (Exception ignored) {
            // logging must never break the request
        }
        try {
            SysAuditLog entry = new SysAuditLog();
            entry.setActorUserId(actorUserId);
            entry.setActorName(truncate(actorName, 100));
            entry.setActorType(truncate(actorType == null ? "SYSTEM" : actorType, 20));
            entry.setAction(truncate(action, 100));
            entry.setResourceType(truncate(resourceType, 100));
            entry.setResourceId(truncate(resourceId, 128));
            entry.setResult(truncate(result == null ? "SUCCESS" : result, 20));
            entry.setCorrelationId(truncate(detailString(detail, "correlationId"), 100));
            entry.setIpAddress(truncate(ipAddress, 64));
            entry.setDetail(detailJson);
            entry.setCreateTime(LocalDateTime.now());
            auditLogMapper.insert(entry);
        } catch (Exception e) {
            log.warn("Persisting audit log failed (action={}): {}", action, e.getMessage());
        }
    }

    public PageResult<SysAuditLog> query(String action, Long actorUserId, String actorType,
                                         String resourceType, String resourceId, String result,
                                         LocalDateTime startTime, LocalDateTime endTime,
                                         String keyword, long current, long size) {
        LambdaQueryWrapper<SysAuditLog> wrapper = buildWrapper(action, actorUserId, actorType,
                resourceType, resourceId, result, startTime, endTime, keyword);
        long safeCurrent = Math.max(1L, current);
        long safeSize = Math.min(200L, Math.max(1L, size));
        Page<SysAuditLog> page = auditLogMapper.selectPage(new Page<>(safeCurrent, safeSize), wrapper);
        return PageResult.of(page);
    }

    public List<SysAuditLog> export(String action, Long actorUserId, String actorType,
                                    String resourceType, String resourceId, String result,
                                    LocalDateTime startTime, LocalDateTime endTime,
                                    String keyword) {
        LambdaQueryWrapper<SysAuditLog> wrapper = buildWrapper(action, actorUserId, actorType,
                resourceType, resourceId, result, startTime, endTime, keyword);
        wrapper.last("LIMIT " + MAX_EXPORT_SIZE);
        return auditLogMapper.selectList(wrapper);
    }

    /**
     * Purge audit rows older than the retention window. Returns removed row count.
     */
    public int purgeBefore(LocalDateTime cutoff) {
        if (cutoff == null) {
            return 0;
        }
        return auditLogMapper.deleteBefore(cutoff);
    }

    private LambdaQueryWrapper<SysAuditLog> buildWrapper(String action, Long actorUserId, String actorType,
                                                         String resourceType, String resourceId, String result,
                                                         LocalDateTime startTime, LocalDateTime endTime,
                                                         String keyword) {
        LambdaQueryWrapper<SysAuditLog> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(action)) {
            wrapper.like(SysAuditLog::getAction, action.trim());
        }
        if (actorUserId != null) {
            wrapper.eq(SysAuditLog::getActorUserId, actorUserId);
        }
        if (StringUtils.hasText(actorType)) {
            wrapper.eq(SysAuditLog::getActorType, actorType.trim());
        }
        if (StringUtils.hasText(resourceType)) {
            wrapper.eq(SysAuditLog::getResourceType, resourceType.trim());
        }
        if (StringUtils.hasText(resourceId)) {
            wrapper.eq(SysAuditLog::getResourceId, resourceId.trim());
        }
        if (StringUtils.hasText(result)) {
            wrapper.eq(SysAuditLog::getResult, result.trim());
        }
        if (startTime != null) {
            wrapper.ge(SysAuditLog::getCreateTime, startTime);
        }
        if (endTime != null) {
            wrapper.le(SysAuditLog::getCreateTime, endTime);
        }
        if (StringUtils.hasText(keyword)) {
            String kw = keyword.trim();
            wrapper.and(w -> w.like(SysAuditLog::getAction, kw)
                    .or().like(SysAuditLog::getActorName, kw)
                    .or().like(SysAuditLog::getResourceId, kw)
                    .or().like(SysAuditLog::getDetail, kw));
        }
        wrapper.orderByDesc(SysAuditLog::getCreateTime).orderByDesc(SysAuditLog::getId);
        return wrapper;
    }

    private String serializeDetail(Map<String, ?> detail) {
        if (detail == null || detail.isEmpty()) {
            return null;
        }
        try {
            return truncate(MAPPER.writeValueAsString(detail), MAX_DETAIL_LENGTH);
        } catch (Exception e) {
            return null;
        }
    }

    private String detailString(Map<String, ?> detail, String key) {
        if (detail == null) {
            return null;
        }
        Object value = detail.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }
}
