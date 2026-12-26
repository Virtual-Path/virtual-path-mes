package com.mes.dashboard.exception;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import com.mes.dashboard.entity.ExceptionCase;
import com.mes.dashboard.entity.ExceptionRule;
import com.mes.dashboard.entity.MaintenanceProposal;
import com.mes.dashboard.mapper.ExceptionCaseMapper;
import com.mes.dashboard.mapper.ExceptionRuleMapper;
import com.mes.dashboard.mapper.MaintenanceProposalMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Exception grading engine: evaluate facts against enabled rules (highest priority first),
 * create a case, execute the graded action and attach an AI / rule-based suggestion.
 *
 * <h3>Actions</h3>
 * <ul>
 *   <li>{@code AUTO_RESOLVE} → case status {@code AUTO_RESOLVED}, handled by system.</li>
 *   <li>{@code DEGRADE} → case status {@code DEGRADED}, device marked degraded in
 *       {@link DegradedStateRegistry} (unless {@code actionConfig.markDegraded == false}).</li>
 *   <li>{@code MANUAL} → case stays {@code OPEN} and a WebSocket notification is pushed;
 *       {@code escalate} moves {@code OPEN → ESCALATED}, {@code resolve} moves
 *       {@code OPEN | ESCALATED | DEGRADED → RESOLVED}.</li>
 * </ul>
 * No enabled rule matching falls back to {@code MANUAL} with {@code ruleId = null}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExceptionService {

    private static final String AUDIT_CASE = "EXCEPTION_CASE";
    private static final Set<String> SOURCE_TYPES = Set.of("ALARM", "QUALITY", "DEVICE", "MANUAL");
    private static final Set<String> STATUSES = Set.of(
            ExceptionCase.STATUS_OPEN, ExceptionCase.STATUS_AUTO_RESOLVED, ExceptionCase.STATUS_DEGRADED,
            ExceptionCase.STATUS_ESCALATED, ExceptionCase.STATUS_RESOLVED);

    private final ExceptionRuleMapper ruleMapper;
    private final ExceptionCaseMapper caseMapper;
    private final MaintenanceProposalMapper maintenanceProposalMapper;
    private final ExceptionPredicateEvaluator evaluator;
    private final AiSuggestionService aiSuggestionService;
    private final DegradedStateRegistry degradedRegistry;
    private final ExceptionNotifier notifier;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    /* ==================== Evaluate ==================== */

    public ExceptionCase evaluate(EvaluateRequest request) {
        if (request == null) {
            throw new BizException(400, "Request body is required");
        }
        String title = trimToNull(request.getTitle());
        if (title == null) {
            throw new BizException(400, "title is required");
        }
        title = truncate(title, 255);
        String sourceType = normalizeSourceType(request.getSourceType());
        String sourceId = truncate(trimToNull(request.getSourceId()), 128);
        String deviceId = truncate(trimToNull(request.getDeviceId()), 64);
        String detail = truncate(trimToNull(request.getDetail()), 1000);
        Map<String, Object> facts = request.getFacts() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(request.getFacts());

        ExceptionRule matched = findMatchingRule(facts);
        ExceptionLevel level = matched == null ? null : ExceptionLevel.parse(matched.getLevel());
        if (level == null) {
            level = ExceptionLevel.MANUAL;
        }
        Map<String, Object> actionConfig = parseMap(matched == null ? null : matched.getActionConfig());

        LocalDateTime now = LocalDateTime.now();
        ExceptionCase entity = new ExceptionCase();
        entity.setSourceType(sourceType);
        entity.setSourceId(sourceId);
        entity.setDeviceId(deviceId);
        entity.setTitle(title);
        entity.setDetail(detail);
        entity.setFactsJson(toJson(facts));
        entity.setRuleId(matched == null ? null : matched.getId());
        entity.setLevel(level.name());
        entity.setAction(level.name());
        entity.setStatus(ExceptionCase.STATUS_OPEN);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setAiSuggestion(aiSuggestionService.suggest(entity, matched, facts));

        // Execute the graded action.
        switch (level) {
            case AUTO_RESOLVE -> {
                entity.setStatus(ExceptionCase.STATUS_AUTO_RESOLVED);
                entity.setHandledBy("system");
                entity.setHandledAt(now);
            }
            case DEGRADE -> {
                entity.setStatus(ExceptionCase.STATUS_DEGRADED);
                entity.setHandledBy("system");
                entity.setHandledAt(now);
            }
            default -> {
                entity.setStatus(ExceptionCase.STATUS_OPEN);
                entity.setHandledBy(null);
                entity.setHandledAt(null);
            }
        }

        caseMapper.insert(entity);
        if (entity.getId() == null) {
            throw new BizException(500, "Failed to persist exception case");
        }

        boolean markDegraded = actionFlag(actionConfig, "markDegraded", true);
        if (level == ExceptionLevel.DEGRADE && deviceId != null && markDegraded) {
            degradedRegistry.markDegraded(deviceId, entity.getId(), title);
        }
        boolean createMaintenanceProposal = actionFlag(actionConfig, "createMaintenanceProposal", false);
        MaintenanceProposalOutcome proposalOutcome = null;
        if (createMaintenanceProposal) {
            proposalOutcome = createOrReuseMaintenanceProposal(
                    entity, matched, level, title, detail, sourceType, sourceId, deviceId, now);
            if (proposalOutcome.proposalId() != null) {
                attachMaintenanceProposalToCase(entity, proposalOutcome.proposalId());
            }
            if (PROPOSAL_RESULT_FAILED.equals(proposalOutcome.result())) {
                Map<String, Object> failureDetail = new LinkedHashMap<>();
                if (deviceId != null) {
                    failureDetail.put("deviceId", deviceId);
                }
                failureDetail.put("error", truncate(proposalOutcome.error(), 200));
                audit("EXCEPTION_MAINTENANCE_PROPOSAL", entity.getId(), "FAILURE", failureDetail);
            }
        }
        // MANUAL always pushes a notification; AUTO_RESOLVE / DEGRADE notify only when actionConfig.notify is true.
        boolean notify = level == ExceptionLevel.MANUAL || actionFlag(actionConfig, "notify", false);
        if (notify) {
            pushNotification("EXCEPTION_CREATED", entity);
        }

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("sourceType", sourceType);
        auditDetail.put("level", level.name());
        auditDetail.put("action", level.name());
        auditDetail.put("status", entity.getStatus());
        auditDetail.put("ruleId", matched == null ? null : String.valueOf(matched.getId()));
        auditDetail.put("ruleName", matched == null ? AiSuggestionService.FALLBACK_RULE_NAME : matched.getName());
        auditDetail.put("markDegraded", level == ExceptionLevel.DEGRADE && deviceId != null && markDegraded);
        auditDetail.put("createMaintenanceProposal", createMaintenanceProposal);
        if (proposalOutcome != null) {
            auditDetail.put("maintenanceProposalResult", proposalOutcome.result());
            auditDetail.put("maintenanceProposalCreated", PROPOSAL_RESULT_CREATED.equals(proposalOutcome.result()));
            if (proposalOutcome.proposalId() != null) {
                auditDetail.put("maintenanceProposalId", String.valueOf(proposalOutcome.proposalId()));
            }
            if (proposalOutcome.error() != null) {
                auditDetail.put("maintenanceProposalError", truncate(proposalOutcome.error(), 200));
            }
        }
        if (deviceId != null) {
            auditDetail.put("deviceId", deviceId);
        }
        audit("EXCEPTION_EVALUATE", entity.getId(), "SUCCESS", auditDetail);
        log.info("Exception case {} evaluated: sourceType={}, level={}, status={}, rule={}",
                entity.getId(), sourceType, level, entity.getStatus(), matched == null ? "fallback" : matched.getName());
        entity.setFacts(facts);
        return entity;
    }

    /** Picks the highest-priority enabled rule whose condition matches; deterministic ordering. */
    public ExceptionRule findMatchingRule(Map<String, Object> facts) {
        List<ExceptionRule> rules = ruleMapper.selectList(new LambdaQueryWrapper<ExceptionRule>()
                .eq(ExceptionRule::getEnabled, 1)
                .orderByDesc(ExceptionRule::getPriority)
                .orderByAsc(ExceptionRule::getId));
        List<ExceptionRule> candidates = new ArrayList<>();
        if (rules != null) {
            for (ExceptionRule rule : rules) {
                if (rule != null && Integer.valueOf(1).equals(rule.getEnabled())) {
                    candidates.add(rule);
                }
            }
        }
        candidates.sort(Comparator
                .comparing((ExceptionRule rule) -> rule.getPriority() == null ? 0 : rule.getPriority(),
                        Comparator.reverseOrder())
                .thenComparing(rule -> rule.getId() == null ? Long.MAX_VALUE : rule.getId()));
        for (ExceptionRule rule : candidates) {
            if (evaluator.matches(rule.getConditionJson(), facts)) {
                return rule;
            }
        }
        return null;
    }

    /* ==================== Case transitions ==================== */

    public ExceptionCase resolve(Long id, CaseActionRequest request) {
        ExceptionCase entity = requireCase(id);
        String from = entity.getStatus();
        if (!ExceptionCase.STATUS_OPEN.equals(from)
                && !ExceptionCase.STATUS_ESCALATED.equals(from)
                && !ExceptionCase.STATUS_DEGRADED.equals(from)) {
            throw new BizException(400, "Cannot resolve exception case in status " + from);
        }
        LocalDateTime now = LocalDateTime.now();
        String handledBy = actor(request == null ? null : request.getHandledBy());
        String remark = request == null ? null : truncate(trimToNull(request.getRemark()), 500);
        entity.setStatus(ExceptionCase.STATUS_RESOLVED);
        entity.setHandledBy(truncate(handledBy, 100));
        entity.setHandledAt(now);
        entity.setUpdatedAt(now);
        caseMapper.updateById(entity);

        if (ExceptionCase.STATUS_DEGRADED.equals(from) && entity.getDeviceId() != null) {
            degradedRegistry.clear(entity.getDeviceId(), entity.getId());
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("from", from);
        detail.put("to", ExceptionCase.STATUS_RESOLVED);
        detail.put("handledBy", handledBy);
        if (remark != null) {
            detail.put("remark", remark);
        }
        audit("EXCEPTION_RESOLVE", id, "SUCCESS", detail);
        log.info("Exception case {} resolved by {} ({} -> RESOLVED)", id, handledBy, from);
        entity.setFacts(parseMap(entity.getFactsJson()));
        return entity;
    }

    public ExceptionCase escalate(Long id, CaseActionRequest request) {
        ExceptionCase entity = requireCase(id);
        String from = entity.getStatus();
        if (!ExceptionCase.STATUS_OPEN.equals(from)) {
            throw new BizException(400, "Only OPEN exception cases can be escalated (current: " + from + ")");
        }
        LocalDateTime now = LocalDateTime.now();
        String handledBy = actor(request == null ? null : request.getHandledBy());
        String remark = request == null ? null : truncate(trimToNull(request.getRemark()), 500);
        entity.setStatus(ExceptionCase.STATUS_ESCALATED);
        entity.setHandledBy(truncate(handledBy, 100));
        entity.setHandledAt(now);
        entity.setUpdatedAt(now);
        caseMapper.updateById(entity);

        pushNotification("EXCEPTION_ESCALATED", entity);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("from", from);
        detail.put("to", ExceptionCase.STATUS_ESCALATED);
        detail.put("handledBy", handledBy);
        if (remark != null) {
            detail.put("remark", remark);
        }
        audit("EXCEPTION_ESCALATE", id, "SUCCESS", detail);
        log.info("Exception case {} escalated by {} ({} -> ESCALATED)", id, handledBy, from);
        entity.setFacts(parseMap(entity.getFactsJson()));
        return entity;
    }

    /* ==================== Queries ==================== */

    public List<ExceptionCase> listCases(String status, String level) {
        String statusFilter = null;
        String levelFilter = null;
        if (StringUtils.hasText(status)) {
            statusFilter = status.trim().toUpperCase(Locale.ROOT);
            if (!STATUSES.contains(statusFilter)) {
                throw new BizException(400, "Unknown exception status: " + status);
            }
        }
        if (StringUtils.hasText(level)) {
            ExceptionLevel parsed = ExceptionLevel.parse(level);
            if (parsed == null) {
                throw new BizException(400, "level must be one of AUTO_RESOLVE, DEGRADE, MANUAL");
            }
            levelFilter = parsed.name();
        }
        LambdaQueryWrapper<ExceptionCase> wrapper = new LambdaQueryWrapper<>();
        if (statusFilter != null) {
            wrapper.eq(ExceptionCase::getStatus, statusFilter);
        }
        if (levelFilter != null) {
            wrapper.eq(ExceptionCase::getLevel, levelFilter);
        }
        wrapper.orderByDesc(ExceptionCase::getCreatedAt).orderByDesc(ExceptionCase::getId);
        List<ExceptionCase> cases = caseMapper.selectList(wrapper);
        List<ExceptionCase> result = new ArrayList<>();
        if (cases != null) {
            for (ExceptionCase item : cases) {
                if (item == null) {
                    continue;
                }
                // Filter in memory as well so callers get the same result regardless of mapper behaviour.
                if (statusFilter != null && !statusFilter.equalsIgnoreCase(item.getStatus())) {
                    continue;
                }
                if (levelFilter != null && !levelFilter.equalsIgnoreCase(item.getLevel())) {
                    continue;
                }
                result.add(item);
            }
        }
        result.sort(Comparator
                .comparing(ExceptionCase::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ExceptionCase::getId, Comparator.nullsLast(Comparator.reverseOrder())));
        for (ExceptionCase item : result) {
            item.setFacts(parseMap(item.getFactsJson()));
        }
        return result;
    }

    public ExceptionCase getCase(Long id) {
        ExceptionCase entity = requireCase(id);
        entity.setFacts(parseMap(entity.getFactsJson()));
        return entity;
    }

    public List<Map<String, Object>> listDegraded() {
        return degradedRegistry.snapshot();
    }

    /* ==================== Maintenance proposal action ==================== */

    private static final String PROPOSAL_STATUS_PENDING = "PENDING";
    private static final String PROPOSAL_RESULT_CREATED = "CREATED";
    private static final String PROPOSAL_RESULT_DUPLICATE = "DUPLICATE";
    private static final String PROPOSAL_RESULT_SKIPPED = "SKIPPED";
    private static final String PROPOSAL_RESULT_FAILED = "FAILED";

    /** Outcome of the {@code createMaintenanceProposal} exception action. */
    private record MaintenanceProposalOutcome(String result, Long proposalId, String error) {
    }

    /**
     * Creates a {@code PENDING} {@code ai_maintenance_proposal} row for the case's device unless an
     * open proposal for that device already exists. Never throws: failures are logged, audited by
     * the caller and never fail the evaluate request.
     */
    private MaintenanceProposalOutcome createOrReuseMaintenanceProposal(ExceptionCase entity,
                                                                        ExceptionRule rule,
                                                                        ExceptionLevel level,
                                                                        String title,
                                                                        String detail,
                                                                        String sourceType,
                                                                        String sourceId,
                                                                        String deviceId,
                                                                        LocalDateTime now) {
        if (deviceId == null) {
            log.debug("Skipping maintenance proposal for exception case {}: deviceId is missing", entity.getId());
            return new MaintenanceProposalOutcome(PROPOSAL_RESULT_SKIPPED, null, "deviceId is required");
        }
        String deviceCode = truncate(deviceId, 64);
        try {
            MaintenanceProposal existing = findOpenProposal(deviceCode);
            if (existing != null) {
                log.debug("Reusing open maintenance proposal {} for device {} (exception case {})",
                        existing.getId(), deviceCode, entity.getId());
                return new MaintenanceProposalOutcome(PROPOSAL_RESULT_DUPLICATE, existing.getId(), null);
            }
            MaintenanceProposal proposal = new MaintenanceProposal();
            proposal.setDeviceCode(deviceCode);
            proposal.setTitle(truncate("异常分级维护建议: " + title, 200));
            proposal.setDescription(buildProposalDescription(entity, rule, level, title, detail, sourceType, sourceId));
            proposal.setSeverity(proposalSeverity(level));
            proposal.setSuggestedAction(truncate(entity.getAiSuggestion(), 500));
            proposal.setStatus(PROPOSAL_STATUS_PENDING);
            proposal.setCreateBy(UserContext.getUserId());
            proposal.setDeleted(0);
            proposal.setCreateTime(now);
            proposal.setUpdateTime(now);
            maintenanceProposalMapper.insert(proposal);
            log.info("Created maintenance proposal {} for exception case {} (device={}, source=exception)",
                    proposal.getId(), entity.getId(), deviceCode);
            return new MaintenanceProposalOutcome(PROPOSAL_RESULT_CREATED, proposal.getId(), null);
        } catch (Exception e) {
            log.warn("Failed to create maintenance proposal for exception case {} (device={}): {}",
                    entity.getId(), deviceCode, e.getMessage());
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new MaintenanceProposalOutcome(PROPOSAL_RESULT_FAILED, null, message);
        }
    }

    /** Finds the oldest open (PENDING, not deleted) proposal for the device, if any. */
    private MaintenanceProposal findOpenProposal(String deviceCode) {
        List<MaintenanceProposal> open = maintenanceProposalMapper.selectList(
                new LambdaQueryWrapper<MaintenanceProposal>()
                        .eq(MaintenanceProposal::getDeviceCode, deviceCode)
                        .eq(MaintenanceProposal::getStatus, PROPOSAL_STATUS_PENDING)
                        .eq(MaintenanceProposal::getDeleted, 0)
                        .orderByAsc(MaintenanceProposal::getId)
                        .last("LIMIT 1"));
        if (open == null || open.isEmpty()) {
            return null;
        }
        return open.get(0);
    }

    private static String proposalSeverity(ExceptionLevel level) {
        if (level == ExceptionLevel.DEGRADE) {
            return "HIGH";
        }
        if (level == ExceptionLevel.MANUAL) {
            return "MEDIUM";
        }
        return "LOW";
    }

    private static String buildProposalDescription(ExceptionCase entity, ExceptionRule rule, ExceptionLevel level,
                                                   String title, String detail, String sourceType, String sourceId) {
        StringBuilder sb = new StringBuilder();
        sb.append("source=exception\n");
        sb.append("来源: exception (").append(sourceType == null ? "MANUAL" : sourceType);
        if (sourceId != null) {
            sb.append(" / ").append(sourceId);
        }
        sb.append(")\n");
        sb.append("异常案例: #").append(entity.getId()).append(' ').append(title).append('\n');
        sb.append("处置级别: ").append(level == null ? ExceptionLevel.MANUAL.name() : level.name()).append('\n');
        if (rule != null) {
            sb.append("命中规则: ").append(rule.getName());
            if (rule.getId() != null) {
                sb.append(" (#").append(rule.getId()).append(')');
            }
            sb.append('\n');
        }
        if (detail != null) {
            sb.append("异常详情: ").append(detail).append('\n');
        }
        if (StringUtils.hasText(entity.getFactsJson())) {
            sb.append("异常事实: ").append(truncate(entity.getFactsJson(), 2000));
        }
        return sb.toString().trim();
    }

    /** Appends a stable reference to the proposal id on the case detail and persists it (best effort). */
    private void attachMaintenanceProposalToCase(ExceptionCase entity, Long proposalId) {
        entity.setMaintenanceProposalId(proposalId);
        String reference = "maintenanceProposalId=" + proposalId;
        String currentDetail = entity.getDetail();
        if (currentDetail != null && currentDetail.contains(reference)) {
            return;
        }
        String appended = StringUtils.hasText(currentDetail) ? currentDetail + "\n" + reference : reference;
        entity.setDetail(truncate(appended, 1000));
        try {
            caseMapper.updateById(entity);
        } catch (Exception e) {
            log.warn("Failed to reference maintenance proposal {} on exception case {}: {}",
                    proposalId, entity.getId(), e.getMessage());
        }
    }

    /* ==================== Helpers ==================== */

    private ExceptionCase requireCase(Long id) {
        if (id == null) {
            throw new BizException(400, "Exception case id is required");
        }
        ExceptionCase entity = caseMapper.selectById(id);
        if (entity == null) {
            throw new BizException(404, "Exception case not found: " + id);
        }
        return entity;
    }

    private String normalizeSourceType(String raw) {
        String value = trimToNull(raw);
        if (value == null) {
            return "MANUAL";
        }
        String normalized = value.toUpperCase(Locale.ROOT);
        if (!SOURCE_TYPES.contains(normalized)) {
            throw new BizException(400, "sourceType must be one of ALARM, QUALITY, DEVICE, MANUAL");
        }
        return normalized;
    }

    private void pushNotification(String event, ExceptionCase entity) {
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("caseId", entity.getId() == null ? null : String.valueOf(entity.getId()));
            payload.put("sourceType", entity.getSourceType());
            payload.put("sourceId", entity.getSourceId());
            payload.put("deviceId", entity.getDeviceId());
            payload.put("title", entity.getTitle());
            payload.put("level", entity.getLevel());
            payload.put("action", entity.getAction());
            payload.put("status", entity.getStatus());
            payload.put("ruleId", entity.getRuleId() == null ? null : String.valueOf(entity.getRuleId()));
            payload.put("createdAt", entity.getCreatedAt() == null ? null : entity.getCreatedAt().toString());
            notifier.notify(event, payload);
        } catch (Exception e) {
            log.warn("Failed to push exception notification '{}': {}", event, e.getMessage());
        }
    }

    private boolean actionFlag(Map<String, Object> config, String key, boolean defaultValue) {
        if (config == null || !config.containsKey(key)) {
            return defaultValue;
        }
        Object raw = config.get(key);
        if (raw instanceof Boolean bool) {
            return bool;
        }
        if (raw instanceof String str) {
            if ("true".equalsIgnoreCase(str.trim())) {
                return true;
            }
            if ("false".equalsIgnoreCase(str.trim())) {
                return false;
            }
        }
        return defaultValue;
    }

    private Map<String, Object> parseMap(String json) {
        if (!StringUtils.hasText(json)) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(json, new TypeReference<>() {
            });
            return parsed == null ? new LinkedHashMap<>() : new LinkedHashMap<>(parsed);
        } catch (Exception e) {
            log.warn("Corrupt JSON ignored: {}", e.getMessage());
            return new LinkedHashMap<>();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BizException(500, "Failed to serialize exception payload");
        }
    }

    private void audit(String action, Long caseId, String result, Map<String, ?> detail) {
        try {
            auditService.record(action, AUDIT_CASE, caseId == null ? null : String.valueOf(caseId), result, detail);
        } catch (Exception e) {
            log.warn("Audit failed for {}: {}", action, e.getMessage());
        }
    }

    private static String actor(String requested) {
        String value = trimToNull(requested);
        if (value != null) {
            return value;
        }
        String username = UserContext.getUsername();
        return StringUtils.hasText(username) ? username : "system";
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
