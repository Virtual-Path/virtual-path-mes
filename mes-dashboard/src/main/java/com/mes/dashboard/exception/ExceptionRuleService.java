package com.mes.dashboard.exception;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mes.common.exception.BizException;
import com.mes.common.service.AuditService;
import com.mes.dashboard.entity.ExceptionRule;
import com.mes.dashboard.mapper.ExceptionRuleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CRUD for exception grading rules ({@code exception_rule}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExceptionRuleService {

    private static final String AUDIT_RESOURCE = "EXCEPTION_RULE";
    private static final int DEFAULT_PRIORITY = 100;
    private static final int MAX_PRIORITY = 1_000_000;

    private final ExceptionRuleMapper ruleMapper;
    private final ExceptionRuleValidator validator;
    private final AuditService auditService;

    /** All rules ordered by priority descending (higher wins), then id ascending. */
    public List<ExceptionRule> list() {
        List<ExceptionRule> rules = ruleMapper.selectList(new LambdaQueryWrapper<ExceptionRule>()
                .orderByDesc(ExceptionRule::getPriority)
                .orderByAsc(ExceptionRule::getId));
        List<ExceptionRule> sorted = rules == null ? new ArrayList<>() : new ArrayList<>(rules);
        sorted.sort(Comparator
                .comparing((ExceptionRule rule) -> rule.getPriority() == null ? 0 : rule.getPriority(),
                        Comparator.reverseOrder())
                .thenComparing(rule -> rule.getId() == null ? Long.MAX_VALUE : rule.getId()));
        return sorted;
    }

    public ExceptionRule get(Long id) {
        return requireRule(id);
    }

    public ExceptionRule create(RuleRequest request) {
        if (request == null) {
            throw new BizException(400, "Rule payload is required");
        }
        RuleFields fields = validate(request);
        Long duplicates = ruleMapper.selectCount(new LambdaQueryWrapper<ExceptionRule>()
                .eq(ExceptionRule::getName, fields.name));
        if (duplicates != null && duplicates > 0) {
            throw new BizException(400, "Exception rule name already exists: " + fields.name);
        }
        LocalDateTime now = LocalDateTime.now();
        ExceptionRule rule = new ExceptionRule();
        apply(rule, fields);
        rule.setCreatedAt(now);
        rule.setUpdatedAt(now);
        ruleMapper.insert(rule);
        audit("EXCEPTION_RULE_CREATE", rule.getId(), detail(rule));
        return rule;
    }

    public ExceptionRule update(Long id, RuleRequest request) {
        ExceptionRule rule = requireRule(id);
        if (request == null) {
            throw new BizException(400, "Rule payload is required");
        }
        RuleFields fields = validate(request);
        Long duplicates = ruleMapper.selectCount(new LambdaQueryWrapper<ExceptionRule>()
                .eq(ExceptionRule::getName, fields.name)
                .ne(ExceptionRule::getId, id));
        if (duplicates != null && duplicates > 0) {
            throw new BizException(400, "Exception rule name already exists: " + fields.name);
        }
        apply(rule, fields);
        rule.setUpdatedAt(LocalDateTime.now());
        ruleMapper.updateById(rule);
        audit("EXCEPTION_RULE_UPDATE", id, detail(rule));
        return rule;
    }

    public void delete(Long id) {
        ExceptionRule rule = requireRule(id);
        ruleMapper.deleteById(id);
        audit("EXCEPTION_RULE_DELETE", id, detail(rule));
    }

    private ExceptionRule requireRule(Long id) {
        if (id == null) {
            throw new BizException(400, "Rule id is required");
        }
        ExceptionRule rule = ruleMapper.selectById(id);
        if (rule == null) {
            throw new BizException(404, "Exception rule not found: " + id);
        }
        return rule;
    }

    private RuleFields validate(RuleRequest request) {
        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty() || name.length() > 200) {
            throw new BizException(400, "name is required (1-200 characters)");
        }
        int priority = request.getPriority() == null ? DEFAULT_PRIORITY : request.getPriority();
        if (priority < 0 || priority > MAX_PRIORITY) {
            throw new BizException(400, "priority must be between 0 and " + MAX_PRIORITY);
        }
        int enabled = request.getEnabled() == null || request.getEnabled() ? 1 : 0;
        String conditionJson = validator.validateCondition(request.getConditionJson());
        String level = validator.validateLevel(request.getLevel());
        String actionConfig = validator.validateActionConfig(request.getActionConfig());
        return new RuleFields(name, priority, enabled, conditionJson, level, actionConfig);
    }

    private void apply(ExceptionRule rule, RuleFields fields) {
        rule.setName(fields.name);
        rule.setPriority(fields.priority);
        rule.setEnabled(fields.enabled);
        rule.setConditionJson(fields.conditionJson);
        rule.setLevel(fields.level);
        rule.setActionConfig(fields.actionConfig);
    }

    private Map<String, Object> detail(ExceptionRule rule) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("name", rule.getName());
        detail.put("priority", rule.getPriority());
        detail.put("enabled", rule.getEnabled());
        detail.put("level", rule.getLevel());
        detail.put("conditionJson", rule.getConditionJson());
        return detail;
    }

    private void audit(String action, Long id, Map<String, ?> detail) {
        try {
            auditService.record(action, AUDIT_RESOURCE, id == null ? null : String.valueOf(id), "SUCCESS", detail);
        } catch (Exception e) {
            log.warn("Audit failed for {}: {}", action, e.getMessage());
        }
    }

    private record RuleFields(String name, int priority, int enabled, String conditionJson, String level,
                              String actionConfig) {
    }
}
