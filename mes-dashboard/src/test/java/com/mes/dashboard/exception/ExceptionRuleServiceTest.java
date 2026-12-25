package com.mes.dashboard.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.common.service.AuditService;
import com.mes.dashboard.entity.ExceptionRule;
import com.mes.dashboard.mapper.ExceptionRuleMapper;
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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ExceptionRuleServiceTest {

    @Mock
    private ExceptionRuleMapper ruleMapper;
    @Mock
    private AuditService auditService;

    private ExceptionRuleValidator validator;
    private ExceptionRuleService service;
    private final Map<Long, ExceptionRule> store = new LinkedHashMap<>();
    private final AtomicLong ids = new AtomicLong(900);

    @BeforeEach
    void setUp() {
        store.clear();
        validator = new ExceptionRuleValidator(new ObjectMapper());
        service = new ExceptionRuleService(ruleMapper, validator, auditService);

        lenient().when(ruleMapper.insert(any(ExceptionRule.class))).thenAnswer(inv -> {
            ExceptionRule rule = inv.getArgument(0);
            if (rule.getId() == null) {
                rule.setId(ids.incrementAndGet());
            }
            store.put(rule.getId(), rule);
            return 1;
        });
        lenient().when(ruleMapper.updateById(any(ExceptionRule.class))).thenAnswer(inv -> {
            ExceptionRule rule = inv.getArgument(0);
            store.put(rule.getId(), rule);
            return 1;
        });
        lenient().when(ruleMapper.deleteById(any(Long.class))).thenAnswer(inv -> {
            store.remove(((Number) inv.getArgument(0)).longValue());
            return 1;
        });
        lenient().when(ruleMapper.selectById(any())).thenAnswer(inv -> store.get(((Number) inv.getArgument(0)).longValue()));
        lenient().when(ruleMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(store.values()));
        lenient().when(ruleMapper.selectCount(any())).thenReturn(0L);
    }

    private static RuleRequest request(String name, Integer priority, Boolean enabled, String condition,
                                       String level, String actionConfig) {
        RuleRequest request = new RuleRequest();
        request.setName(name);
        request.setPriority(priority);
        request.setEnabled(enabled);
        request.setConditionJson(condition);
        request.setLevel(level);
        request.setActionConfig(actionConfig);
        return request;
    }

    @Test
    void createNormalisesFieldsAndDefaults() {
        ExceptionRule created = service.create(request("  Critical alarm  ", null, null,
                "{ \"alarmLevel\" : \"CRITICAL\" , \"source\" : \"device\" }", "auto_resolve", null));

        assertEquals("Critical alarm", created.getName());
        assertEquals(100, created.getPriority());
        assertEquals(1, created.getEnabled());
        assertEquals("AUTO_RESOLVE", created.getLevel());
        assertEquals("{\"alarmLevel\":\"CRITICAL\",\"source\":\"device\"}", created.getConditionJson());
        assertEquals("{}", created.getActionConfig());
        assertEquals(ids.get(), created.getId());
        verify(auditService).record(eq("EXCEPTION_RULE_CREATE"), eq("EXCEPTION_RULE"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), any());
    }

    @Test
    void createRejectsInvalidFields() {
        assertBiz(() -> service.create(null), "payload");
        assertBiz(() -> service.create(request("", 10, true, "{\"a\":\"b\"}", "MANUAL", null)), "name");
        assertBiz(() -> service.create(request("x", -1, true, "{\"a\":\"b\"}", "MANUAL", null)), "priority");
        assertBiz(() -> service.create(request("x", 10, true, "{\"a\":\"b\"}", "ESCALATE", null)), "level");
        assertBiz(() -> service.create(request("x", 10, true, "{not json", "MANUAL", null)), "conditionJson");
        assertBiz(() -> service.create(request("x", 10, true, "{}", "MANUAL", null)), "conditionJson");
        assertBiz(() -> service.create(request("x", 10, true, "[]", "MANUAL", null)), "conditionJson");
        assertBiz(() -> service.create(request("x", 10, true, "{\"delayMinutesGt\":\"soon\"}", "MANUAL", null)), "number");
        assertBiz(() -> service.create(request("x", 10, true, "{\"levelIn\":\"HIGH\"}", "MANUAL", null)), "array");
        assertBiz(() -> service.create(request("x", 10, true, "{\"msgContains\":5}", "MANUAL", null)), "string");
        assertBiz(() -> service.create(request("x", 10, true, "{\"all\":[]}", "MANUAL", null)), "all");
        assertBiz(() -> service.create(request("x", 10, true, "{\"a\":\"b\"}", "MANUAL", "[1,2]")), "actionConfig");
        assertBiz(() -> service.create(request("x", 10, true, "{\"a\":\"b\"}", "MANUAL", "not json")), "actionConfig");
        verify(ruleMapper, never()).insert(any(ExceptionRule.class));
    }

    @Test
    void createRejectsDuplicateName() {
        lenient().when(ruleMapper.selectCount(any())).thenReturn(1L);
        BizException ex = assertThrows(BizException.class, () -> service.create(
                request("dup", 10, true, "{\"a\":\"b\"}", "MANUAL", null)));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("dup"));
    }

    @Test
    void nestedConditionsAndActionFlagsPassValidation() {
        String nested = """
                {"all":[{"alarmLevelIn":["CRITICAL","HIGH"]},{"not":{"source":"sensor"}},{"any":[{"delayMinutesGt":30},{"qualityDefectRateGte":0.05}]}]}
                """;
        ExceptionRule created = service.create(request("nested", 70, true, nested, "DEGRADE",
                "{\"notify\":true,\"markDegraded\":true,\"createMaintenanceProposal\":false}"));
        assertEquals("DEGRADE", created.getLevel());
        assertEquals(70, created.getPriority());
        assertTrue(created.getActionConfig().contains("\"markDegraded\":true"));
        assertTrue(validator.validateCondition(nested).startsWith("{\"all\":["));
    }

    @Test
    void updateChangesExistingRuleAndChecksExistenceAndDuplicates() {
        ExceptionRule created = service.create(request("r1", 10, true, "{\"a\":\"b\"}", "MANUAL", null));
        ExceptionRule updated = service.update(created.getId(), request("r1 new", 55, false, "{\"deviceStatus\":\"FAULT\"}",
                "AUTO_RESOLVE", "{\"notify\":false}"));
        assertEquals(created.getId(), updated.getId());
        assertEquals("r1 new", updated.getName());
        assertEquals(55, updated.getPriority());
        assertEquals(0, updated.getEnabled());
        assertEquals("AUTO_RESOLVE", updated.getLevel());
        verify(auditService).record(eq("EXCEPTION_RULE_UPDATE"), eq("EXCEPTION_RULE"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), any());

        assertEquals(404, assertThrows(BizException.class, () -> service.update(99999L,
                request("x", 1, true, "{\"a\":\"b\"}", "MANUAL", null))).getCode());

        lenient().when(ruleMapper.selectCount(any())).thenReturn(1L);
        assertEquals(400, assertThrows(BizException.class, () -> service.update(created.getId(),
                request("dup", 1, true, "{\"a\":\"b\"}", "MANUAL", null))).getCode());
    }

    @Test
    void listSortsByPriorityDescThenIdAscAndDeleteRemovesRule() {
        ExceptionRule low = service.create(request("low", 10, true, "{\"a\":\"b\"}", "MANUAL", null));
        ExceptionRule high = service.create(request("high", 90, true, "{\"a\":\"b\"}", "MANUAL", null));
        ExceptionRule tie = service.create(request("tie", 90, true, "{\"a\":\"b\"}", "MANUAL", null));

        List<ExceptionRule> rules = service.list();
        assertEquals(3, rules.size());
        assertEquals(high.getId(), rules.get(0).getId());
        assertEquals(tie.getId(), rules.get(1).getId());
        assertEquals(low.getId(), rules.get(2).getId());

        service.delete(high.getId());
        assertEquals(2, service.list().size());
        verify(auditService).record(eq("EXCEPTION_RULE_DELETE"), eq("EXCEPTION_RULE"),
                eq(String.valueOf(high.getId())), eq("SUCCESS"), any());
        assertEquals(404, assertThrows(BizException.class, () -> service.delete(high.getId())).getCode());
        assertEquals("tie", service.get(tie.getId()).getName());
    }

    private static void assertBiz(Runnable action, String messagePart) {
        BizException ex = assertThrows(BizException.class, action::run);
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains(messagePart),
                "expected message containing '" + messagePart + "' but was: " + ex.getMessage());
    }
}
