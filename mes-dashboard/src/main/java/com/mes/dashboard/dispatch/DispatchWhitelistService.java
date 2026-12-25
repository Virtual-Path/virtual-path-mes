package com.mes.dashboard.dispatch;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mes.common.exception.BizException;
import com.mes.common.service.AuditService;
import com.mes.dashboard.entity.DispatchWhitelist;
import com.mes.dashboard.mapper.DispatchWhitelistMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * CRUD for the writable-point whitelist ({@code dispatch_whitelist}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DispatchWhitelistService {

    private static final Pattern DEVICE_ID = Pattern.compile("^[A-Za-z0-9_.:-]{1,64}$");
    private static final Pattern ADDRESS_PATTERN = Pattern.compile("^(\\*|[A-Za-z0-9_:.\\-]+\\*?)$");
    private static final Pattern DATA_TYPE = Pattern.compile("^[A-Za-z0-9_]{1,20}$");

    private final DispatchWhitelistMapper whitelistMapper;
    private final AuditService auditService;

    public List<DispatchWhitelist> list() {
        List<DispatchWhitelist> entries = whitelistMapper.selectList(
                new LambdaQueryWrapper<DispatchWhitelist>()
                        .orderByAsc(DispatchWhitelist::getDeviceId)
                        .orderByAsc(DispatchWhitelist::getAddressPattern));
        return entries == null ? List.of() : entries;
    }

    public DispatchWhitelist create(WhitelistRequest request) {
        if (request == null) {
            throw new BizException(400, "Whitelist entry is required");
        }
        String deviceId = requireDeviceId(request.getDeviceId());
        String pattern = normalizePattern(request.getAddressPattern());
        String dataType = normalizeDataType(request.getDataType());
        Long duplicates = whitelistMapper.selectCount(new LambdaQueryWrapper<DispatchWhitelist>()
                .eq(DispatchWhitelist::getDeviceId, deviceId)
                .eq(DispatchWhitelist::getAddressPattern, pattern));
        if (duplicates != null && duplicates > 0) {
            throw new BizException(400, "Whitelist entry already exists for " + deviceId + " " + pattern);
        }
        LocalDateTime now = LocalDateTime.now();
        DispatchWhitelist entry = new DispatchWhitelist();
        entry.setDeviceId(deviceId);
        entry.setAddressPattern(pattern);
        entry.setDataType(dataType);
        entry.setEnabled(request.getEnabled() == null || request.getEnabled() ? 1 : 0);
        entry.setRemark(truncate(request.getRemark(), 255));
        entry.setCreatedAt(now);
        entry.setUpdatedAt(now);
        whitelistMapper.insert(entry);
        audit("DISPATCH_WHITELIST_CREATE", entry.getId(), Map.of(
                "deviceId", deviceId, "addressPattern", pattern, "dataType", dataType,
                "enabled", entry.getEnabled()));
        return entry;
    }

    public DispatchWhitelist update(Long id, WhitelistRequest request) {
        DispatchWhitelist entry = requireEntry(id);
        if (request == null) {
            throw new BizException(400, "Whitelist entry is required");
        }
        String deviceId = requireDeviceId(request.getDeviceId());
        String pattern = normalizePattern(request.getAddressPattern());
        String dataType = normalizeDataType(request.getDataType());
        Long duplicates = whitelistMapper.selectCount(new LambdaQueryWrapper<DispatchWhitelist>()
                .eq(DispatchWhitelist::getDeviceId, deviceId)
                .eq(DispatchWhitelist::getAddressPattern, pattern)
                .ne(DispatchWhitelist::getId, id));
        if (duplicates != null && duplicates > 0) {
            throw new BizException(400, "Whitelist entry already exists for " + deviceId + " " + pattern);
        }
        entry.setDeviceId(deviceId);
        entry.setAddressPattern(pattern);
        entry.setDataType(dataType);
        if (request.getEnabled() != null) {
            entry.setEnabled(request.getEnabled() ? 1 : 0);
        }
        entry.setRemark(truncate(request.getRemark(), 255));
        entry.setUpdatedAt(LocalDateTime.now());
        whitelistMapper.updateById(entry);
        audit("DISPATCH_WHITELIST_UPDATE", id, Map.of(
                "deviceId", deviceId, "addressPattern", pattern, "dataType", dataType,
                "enabled", entry.getEnabled()));
        return entry;
    }

    public DispatchWhitelist setEnabled(Long id, boolean enabled) {
        DispatchWhitelist entry = requireEntry(id);
        entry.setEnabled(enabled ? 1 : 0);
        entry.setUpdatedAt(LocalDateTime.now());
        whitelistMapper.updateById(entry);
        audit(enabled ? "DISPATCH_WHITELIST_ENABLE" : "DISPATCH_WHITELIST_DISABLE", id,
                Map.of("deviceId", entry.getDeviceId(), "addressPattern", entry.getAddressPattern()));
        return entry;
    }

    public void delete(Long id) {
        DispatchWhitelist entry = requireEntry(id);
        whitelistMapper.deleteById(id);
        audit("DISPATCH_WHITELIST_DELETE", id,
                Map.of("deviceId", entry.getDeviceId(), "addressPattern", entry.getAddressPattern()));
    }

    private DispatchWhitelist requireEntry(Long id) {
        if (id == null) {
            throw new BizException(400, "Whitelist id is required");
        }
        DispatchWhitelist entry = whitelistMapper.selectById(id);
        if (entry == null) {
            throw new BizException(404, "Whitelist entry not found: " + id);
        }
        return entry;
    }

    private String requireDeviceId(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (!DEVICE_ID.matcher(value).matches()) {
            throw new BizException(400, "deviceId must be 1-64 characters of letters, digits, '_', '.', ':' or '-'");
        }
        return value;
    }

    private String normalizePattern(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty() || value.length() > 100 || !ADDRESS_PATTERN.matcher(value).matches()) {
            throw new BizException(400,
                    "addressPattern must be an exact address (holding:40001) or a trailing wildcard prefix (holding:400*)");
        }
        return value;
    }

    private String normalizeDataType(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty() || "*".equals(value) || "any".equalsIgnoreCase(value)) {
            return "*";
        }
        if (!DATA_TYPE.matcher(value).matches()) {
            throw new BizException(400, "dataType must be '*' or a gateway data type such as UInt16");
        }
        return value;
    }

    private static String truncate(String value, int max) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    private void audit(String action, Long id, Map<String, ?> detail) {
        try {
            auditService.record(action, "DISPATCH_WHITELIST", id == null ? null : String.valueOf(id), "SUCCESS", detail);
        } catch (Exception e) {
            log.warn("Audit failed for {}: {}", action, e.getMessage());
        }
    }
}
