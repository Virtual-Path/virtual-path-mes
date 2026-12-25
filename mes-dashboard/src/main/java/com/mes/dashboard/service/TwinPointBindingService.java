package com.mes.dashboard.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.dashboard.dto.TwinBindingTestRequest;
import com.mes.dashboard.dto.TwinBindingTestResponse;
import com.mes.dashboard.dto.TwinPointBindingDTO;
import com.mes.dashboard.dto.TwinPointBindingVO;
import com.mes.dashboard.entity.TwinPointBinding;
import com.mes.dashboard.mapper.TwinPointBindingMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * 点位-模型绑定 CRUD + 运行时绑定快照缓存 + 试算。
 *
 * <p>运行时（Kafka 消费线程）通过 {@link #getBindingsForDevice(String)} 读取不可变快照：
 * 仅在版本号变化（CRUD 触发 {@link #invalidateCache()}）后的首次访问重新查库，
 * 适合万级点位的高频遥测分发。快照只包含 {@code enabled=1} 且未删除的绑定。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TwinPointBindingService {

    private static final Pattern DEVICE_ID = Pattern.compile("^(\\*|[A-Za-z0-9_-]{1,64})$");
    private static final Pattern POINT_KEY = Pattern.compile("^[A-Za-z0-9_.:/-]{1,128}$");
    private static final Pattern MODEL_INSTANCE_ID = Pattern.compile("^[A-Za-z0-9_.:-]{1,128}$");
    private static final Pattern PROPERTY = Pattern.compile("^[A-Za-z][A-Za-z0-9_.-]{0,63}$");
    private static final int MAX_REMARK_LENGTH = 255;

    private final TwinPointBindingMapper bindingMapper;
    private final TwinPointMappingEngine mappingEngine;
    private final ObjectMapper objectMapper;

    private final AtomicLong revision = new AtomicLong();
    private volatile Snapshot snapshot;

    /** 运行时分发使用的编译后绑定（mapping 已解析为 Map）。 */
    public record CompiledBinding(Long id, String deviceId, String pointKey, String modelInstanceId,
                                  String property, String valueType, Map<String, Object> mapping) {
    }

    private record Snapshot(long revision, Map<String, List<CompiledBinding>> byDevice,
                            List<CompiledBinding> wildcard, int total) {
    }

    /* ==================== CRUD ==================== */

    public List<TwinPointBindingVO> list(String deviceId, String modelInstanceId) {
        LambdaQueryWrapper<TwinPointBinding> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(deviceId)) {
            wrapper.eq(TwinPointBinding::getDeviceId, deviceId.trim());
        }
        if (StringUtils.hasText(modelInstanceId)) {
            wrapper.eq(TwinPointBinding::getModelInstanceId, modelInstanceId.trim());
        }
        wrapper.orderByDesc(TwinPointBinding::getCreateTime).orderByDesc(TwinPointBinding::getId);
        List<TwinPointBinding> rows = bindingMapper.selectList(wrapper);
        List<TwinPointBindingVO> result = new ArrayList<>();
        if (rows != null) {
            for (TwinPointBinding row : rows) {
                if (row != null && (row.getDeleted() == null || row.getDeleted() == 0)) {
                    result.add(toVO(row));
                }
            }
        }
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public TwinPointBindingVO create(TwinPointBindingDTO dto) {
        TwinPointBinding entity = new TwinPointBinding();
        applyDto(entity, dto);
        ensureUnique(entity, null);
        LocalDateTime now = LocalDateTime.now();
        entity.setDeleted(0);
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        bindingMapper.insert(entity);
        invalidateCache();
        return toVO(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public TwinPointBindingVO update(Long id, TwinPointBindingDTO dto) {
        TwinPointBinding existing = requireExisting(id);
        applyDto(existing, dto);
        ensureUnique(existing, id);
        existing.setUpdateTime(LocalDateTime.now());
        bindingMapper.updateById(existing);
        invalidateCache();
        return toVO(existing);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        requireExisting(id);
        bindingMapper.deleteById(id);
        invalidateCache();
    }

    /**
     * Dry-run: map a sample raw value using a saved binding ({@code id}) or an unsaved spec
     * ({@code valueType} + {@code mapping}).
     */
    public TwinBindingTestResponse test(TwinBindingTestRequest request) {
        if (request == null) {
            throw new BizException(400, "请求体不能为空");
        }
        if (request.getRawValue() == null) {
            throw new BizException(400, "原始值 rawValue 不能为空");
        }
        String valueType = request.getValueType();
        LinkedHashMap<String, Object> mapping;
        if (request.getId() != null) {
            TwinPointBinding existing = requireExisting(request.getId());
            if (!StringUtils.hasText(valueType)) {
                valueType = existing.getValueType();
            }
            if (request.getMapping() != null) {
                mapping = normalizeMapping(request.getMapping());
            } else {
                Map<String, Object> stored = parseStoredMapping(existing.getMapping());
                mapping = stored == null ? new LinkedHashMap<>() : new LinkedHashMap<>(stored);
            }
        } else {
            mapping = normalizeMapping(request.getMapping());
        }
        try {
            String normalizedType = mappingEngine.normalizeValueType(valueType);
            mappingEngine.validate(normalizedType, mapping);
            Object value = mappingEngine.mapValue(request.getRawValue(), normalizedType, mapping);
            return new TwinBindingTestResponse(request.getRawValue(), value, normalizedType, request.getId());
        } catch (IllegalArgumentException e) {
            throw new BizException(400, "映射试算失败: " + e.getMessage());
        }
    }

    /* ==================== Runtime snapshot cache ==================== */

    /** Invalidate the runtime snapshot; the next dispatch reloads enabled bindings. */
    public void invalidateCache() {
        revision.incrementAndGet();
        snapshot = null;
    }

    /** Enabled bindings matching {@code deviceId} (exact device plus wildcard "*"). */
    public List<CompiledBinding> getBindingsForDevice(String deviceId) {
        Snapshot current = currentSnapshot();
        if (!StringUtils.hasText(deviceId)) {
            return current.wildcard();
        }
        List<CompiledBinding> exact = current.byDevice().get(deviceId.trim());
        if (exact == null || exact.isEmpty()) {
            return current.wildcard();
        }
        if (current.wildcard().isEmpty()) {
            return exact;
        }
        List<CompiledBinding> merged = new ArrayList<>(exact.size() + current.wildcard().size());
        merged.addAll(exact);
        merged.addAll(current.wildcard());
        return merged;
    }

    /** Number of compiled enabled bindings in the current snapshot (diagnostics). */
    public int cachedBindingCount() {
        return currentSnapshot().total();
    }

    public long cacheRevision() {
        return revision.get();
    }

    private Snapshot currentSnapshot() {
        Snapshot current = snapshot;
        long rev = revision.get();
        if (current != null && current.revision() == rev) {
            return current;
        }
        synchronized (this) {
            current = snapshot;
            rev = revision.get();
            if (current != null && current.revision() == rev) {
                return current;
            }
            Snapshot loaded = loadSnapshot(rev);
            snapshot = loaded;
            return loaded;
        }
    }

    private Snapshot loadSnapshot(long rev) {
        List<TwinPointBinding> rows = bindingMapper.selectList(new LambdaQueryWrapper<TwinPointBinding>()
                .eq(TwinPointBinding::getEnabled, 1)
                .eq(TwinPointBinding::getDeleted, 0));
        Map<String, List<CompiledBinding>> byDevice = new HashMap<>();
        List<CompiledBinding> wildcard = new ArrayList<>();
        int total = 0;
        if (rows != null) {
            for (TwinPointBinding row : rows) {
                if (row == null || row.getDeviceId() == null || row.getPointKey() == null
                        || row.getModelInstanceId() == null || row.getProperty() == null) {
                    continue;
                }
                Map<String, Object> mapping = parseStoredMapping(row.getMapping());
                if (mapping == null) {
                    log.warn("Skipping twin binding {} with unreadable mapping JSON", row.getId());
                    continue;
                }
                String valueType;
                try {
                    valueType = mappingEngine.normalizeValueType(row.getValueType());
                } catch (IllegalArgumentException e) {
                    log.warn("Skipping twin binding {} with invalid valueType {}", row.getId(), row.getValueType());
                    continue;
                }
                CompiledBinding compiled = new CompiledBinding(row.getId(), row.getDeviceId(), row.getPointKey(),
                        row.getModelInstanceId(), row.getProperty(), valueType, mapping);
                if ("*".equals(row.getDeviceId())) {
                    wildcard.add(compiled);
                } else {
                    byDevice.computeIfAbsent(row.getDeviceId(), key -> new ArrayList<>()).add(compiled);
                }
                total++;
            }
        }
        return new Snapshot(rev, byDevice, List.copyOf(wildcard), total);
    }

    /* ==================== Validation / helpers ==================== */

    private void applyDto(TwinPointBinding entity, TwinPointBindingDTO dto) {
        if (dto == null) {
            throw new BizException(400, "请求体不能为空");
        }
        String deviceId = requirePattern(dto.getDeviceId(), "设备 ID (deviceId)", DEVICE_ID,
                "设备 ID 仅支持字母、数字、下划线、连字符（1~64），或使用 * 匹配任意设备");
        String pointKey = requirePattern(dto.getPointKey(), "点位键 (pointKey)", POINT_KEY,
                "点位键仅支持字母、数字、下划线、点、冒号、斜杠与连字符，长度 1~128");
        String modelInstanceId = requirePattern(dto.getModelInstanceId(), "模型实例 ID (modelInstanceId)", MODEL_INSTANCE_ID,
                "模型实例 ID 仅支持字母、数字、下划线、点、冒号与连字符，长度 1~128");
        String property = requirePattern(dto.getProperty(), "属性 (property)", PROPERTY,
                "属性名须以字母开头，仅支持字母、数字、下划线、点与连字符，长度 1~64");

        String valueType;
        try {
            valueType = mappingEngine.normalizeValueType(dto.getValueType());
        } catch (IllegalArgumentException e) {
            throw new BizException(400, e.getMessage());
        }
        LinkedHashMap<String, Object> mapping = normalizeMapping(dto.getMapping());
        try {
            mappingEngine.validate(valueType, mapping);
        } catch (IllegalArgumentException e) {
            throw new BizException(400, e.getMessage());
        }
        String remark = dto.getRemark() == null ? null : dto.getRemark().trim();
        if (remark != null && remark.isEmpty()) {
            remark = null;
        }
        if (remark != null && remark.length() > MAX_REMARK_LENGTH) {
            throw new BizException(400, "备注长度不能超过 " + MAX_REMARK_LENGTH);
        }

        entity.setDeviceId(deviceId);
        entity.setPointKey(pointKey);
        entity.setModelInstanceId(modelInstanceId);
        entity.setProperty(property);
        entity.setValueType(valueType);
        entity.setMapping(mapping.isEmpty() ? null : writeJson(mapping));
        entity.setEnabled(Boolean.FALSE.equals(dto.getEnabled()) ? 0 : 1);
        entity.setRemark(remark);
    }

    private void ensureUnique(TwinPointBinding entity, Long excludeId) {
        LambdaQueryWrapper<TwinPointBinding> wrapper = new LambdaQueryWrapper<TwinPointBinding>()
                .eq(TwinPointBinding::getDeviceId, entity.getDeviceId())
                .eq(TwinPointBinding::getPointKey, entity.getPointKey())
                .eq(TwinPointBinding::getModelInstanceId, entity.getModelInstanceId())
                .eq(TwinPointBinding::getProperty, entity.getProperty());
        if (excludeId != null) {
            wrapper.ne(TwinPointBinding::getId, excludeId);
        }
        Long count = bindingMapper.selectCount(wrapper);
        if (count != null && count > 0) {
            throw new BizException(400, "相同设备/点位/模型实例/属性的绑定已存在");
        }
    }

    private TwinPointBinding requireExisting(Long id) {
        if (id == null) {
            throw new BizException(400, "绑定 ID 不能为空");
        }
        TwinPointBinding existing = bindingMapper.selectById(id);
        if (existing == null || (existing.getDeleted() != null && existing.getDeleted() != 0)) {
            throw new BizException(404, "点位绑定不存在");
        }
        return existing;
    }

    private String requirePattern(String raw, String label, Pattern pattern, String message) {
        if (!StringUtils.hasText(raw)) {
            throw new BizException(400, label + " 不能为空");
        }
        String value = raw.trim();
        if (!pattern.matcher(value).matches()) {
            throw new BizException(400, message);
        }
        return value;
    }

    private LinkedHashMap<String, Object> normalizeMapping(Object raw) {
        if (raw == null) {
            return new LinkedHashMap<>();
        }
        try {
            if (raw instanceof String text) {
                if (text.isBlank()) {
                    return new LinkedHashMap<>();
                }
                Map<String, Object> parsed = objectMapper.readValue(text, new TypeReference<LinkedHashMap<String, Object>>() {
                });
                return parsed == null ? new LinkedHashMap<>() : new LinkedHashMap<>(parsed);
            }
            if (raw instanceof Map<?, ?> map) {
                LinkedHashMap<String, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() == null) {
                        throw new BizException(400, "mapping 的键不能为空");
                    }
                    out.put(String.valueOf(entry.getKey()), entry.getValue());
                }
                return objectMapper.convertValue(out, new TypeReference<LinkedHashMap<String, Object>>() {
                });
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(400, "mapping 不是合法的 JSON 对象");
        }
        throw new BizException(400, "mapping 必须是 JSON 对象或其字符串形式");
    }

    private String writeJson(Map<String, Object> mapping) {
        try {
            return objectMapper.writeValueAsString(mapping);
        } catch (Exception e) {
            throw new BizException(400, "mapping 序列化失败");
        }
    }

    private Map<String, Object> parseStoredMapping(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {
            });
            return parsed == null ? new LinkedHashMap<>() : parsed;
        } catch (Exception e) {
            return null;
        }
    }

    private TwinPointBindingVO toVO(TwinPointBinding entity) {
        TwinPointBindingVO vo = new TwinPointBindingVO();
        vo.setId(entity.getId() == null ? null : String.valueOf(entity.getId()));
        vo.setDeviceId(entity.getDeviceId());
        vo.setPointKey(entity.getPointKey());
        vo.setModelInstanceId(entity.getModelInstanceId());
        vo.setProperty(entity.getProperty());
        try {
            vo.setValueType(mappingEngine.normalizeValueType(entity.getValueType()));
        } catch (IllegalArgumentException e) {
            vo.setValueType(entity.getValueType());
        }
        Map<String, Object> mapping = parseStoredMapping(entity.getMapping());
        vo.setMapping(mapping == null ? new LinkedHashMap<>() : mapping);
        vo.setEnabled(entity.getEnabled() == null || entity.getEnabled() != 0);
        vo.setRemark(entity.getRemark());
        vo.setCreatedAt(entity.getCreateTime());
        vo.setUpdatedAt(entity.getUpdateTime());
        return vo;
    }
}
