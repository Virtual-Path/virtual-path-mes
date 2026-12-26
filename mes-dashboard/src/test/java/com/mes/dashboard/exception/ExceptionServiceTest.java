package com.mes.dashboard.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mes.common.exception.BizException;
import com.mes.common.service.AuditService;
import com.mes.dashboard.entity.ExceptionCase;
import com.mes.dashboard.entity.ExceptionRule;
import com.mes.dashboard.entity.MaintenanceProposal;
import com.mes.dashboard.mapper.ExceptionCaseMapper;
import com.mes.dashboard.mapper.ExceptionRuleMapper;
import com.mes.dashboard.mapper.MaintenanceProposalMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ExceptionServiceTest {

    @Mock
    private ExceptionRuleMapper ruleMapper;
    @Mock
    private ExceptionCaseMapper caseMapper;
    @Mock
    private MaintenanceProposalMapper maintenanceProposalMapper;
    @Mock
    private ExceptionAiClient aiClient;
    @Mock
    private ExceptionNotifier notifier;
    @Mock
    private AuditService auditService;

    private ExceptionService service;
    private DegradedStateRegistry degradedRegistry;
    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final List<ExceptionRule> rules = new ArrayList<>();
    private final Map<Long, ExceptionCase> cases = new LinkedHashMap<>();
    private final AtomicLong caseIds = new AtomicLong(700);
    private final List<MaintenanceProposal> proposals = new ArrayList<>();
    private final AtomicLong proposalIds = new AtomicLong(900);

    @BeforeEach
    void setUp() {
        rules.clear();
        cases.clear();
        proposals.clear();
        proposalIds.set(900);
        degradedRegistry = new DegradedStateRegistry();
        AiSuggestionService suggestionService = new AiSuggestionService(aiClient);
        service = new ExceptionService(ruleMapper, caseMapper, maintenanceProposalMapper, new ExceptionPredicateEvaluator(mapper),
                suggestionService, degradedRegistry, notifier, auditService, mapper);

        lenient().when(ruleMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(rules));
        lenient().when(maintenanceProposalMapper.selectList(any())).thenReturn(new ArrayList<>());
        lenient().when(maintenanceProposalMapper.insert(any(MaintenanceProposal.class))).thenAnswer(inv -> {
            MaintenanceProposal proposal = inv.getArgument(0);
            if (proposal.getId() == null) {
                proposal.setId(proposalIds.incrementAndGet());
            }
            proposals.add(proposal);
            return 1;
        });
        lenient().when(caseMapper.insert(any(ExceptionCase.class))).thenAnswer(inv -> {
            ExceptionCase entity = inv.getArgument(0);
            if (entity.getId() == null) {
                entity.setId(caseIds.incrementAndGet());
            }
            cases.put(entity.getId(), entity);
            return 1;
        });
        lenient().when(caseMapper.updateById(any(ExceptionCase.class))).thenAnswer(inv -> {
            ExceptionCase entity = inv.getArgument(0);
            cases.put(entity.getId(), entity);
            return 1;
        });
        lenient().when(caseMapper.selectById(any())).thenAnswer(inv -> cases.get(((Number) inv.getArgument(0)).longValue()));
        lenient().when(caseMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(cases.values()));
    }

    private static ExceptionRule rule(long id, String name, int priority, int enabled, String condition,
                                      String level, String actionConfig) {
        ExceptionRule rule = new ExceptionRule();
        rule.setId(id);
        rule.setName(name);
        rule.setPriority(priority);
        rule.setEnabled(enabled);
        rule.setConditionJson(condition);
        rule.setLevel(level);
        rule.setActionConfig(actionConfig);
        return rule;
    }

    private static EvaluateRequest evaluateRequest(String title, String sourceType, String deviceId,
                                                   Map<String, Object> facts) {
        EvaluateRequest request = new EvaluateRequest();
        request.setTitle(title);
        request.setSourceType(sourceType);
        request.setSourceId("src-1");
        request.setDeviceId(deviceId);
        request.setDetail("detail");
        request.setFacts(facts);
        return request;
    }

    /* ==================== Rule selection ==================== */

    @Test
    void highestPriorityEnabledMatchingRuleWinsRegardlessOfMapperOrder() {
        rules.add(rule(5, "low auto", 3, 1, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE", "{}"));
        rules.add(rule(1, "mid auto", 50, 1, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE", "{}"));
        rules.add(rule(4, "disabled top", 200, 0, "{\"alarmLevel\":\"CRITICAL\"}", "DEGRADE", "{}"));
        rules.add(rule(2, "degrade", 90, 1, "{\"alarmLevel\":\"CRITICAL\"}", "DEGRADE", "{\"notify\":true}"));
        rules.add(rule(3, "manual top", 100, 1, "{\"alarmLevel\":\"CRITICAL\",\"source\":\"device\"}", "MANUAL", "{}"));
        rules.add(rule(6, "non matching", 500, 1, "{\"deviceStatus\":\"FAULT\"}", "AUTO_RESOLVE", "{}"));

        ExceptionCase created = service.evaluate(evaluateRequest("Spindle alarm", "ALARM", "DEV-01",
                Map.of("alarmLevel", "CRITICAL", "source", "device")));

        assertEquals(3L, created.getRuleId());
        assertEquals("MANUAL", created.getLevel());
        assertEquals("MANUAL", created.getAction());
        assertEquals(ExceptionCase.STATUS_OPEN, created.getStatus());
        assertNull(created.getHandledBy());
        assertNull(created.getHandledAt());
        assertTrue(created.getAiSuggestion().contains("manual top"));
        verify(notifier).notify(eq("EXCEPTION_CREATED"), any());
    }

    @Test
    void equalPriorityIsBrokenByLowerId() {
        rules.add(rule(9, "second", 100, 1, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE", "{\"notify\":false}"));
        rules.add(rule(7, "first", 100, 1, "{\"alarmLevel\":\"CRITICAL\"}", "DEGRADE", "{\"notify\":false}"));
        ExceptionCase created = service.evaluate(evaluateRequest("tie", "ALARM", "DEV-01",
                Map.of("alarmLevel", "CRITICAL")));
        assertEquals(7L, created.getRuleId());
        assertEquals("DEGRADE", created.getLevel());
    }

    @Test
    void noMatchingOrOnlyDisabledRulesFallBackToManual() {
        rules.add(rule(1, "disabled", 100, 0, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE", "{}"));
        rules.add(rule(2, "other", 90, 1, "{\"deviceStatus\":\"FAULT\"}", "DEGRADE", "{}"));

        ExceptionCase created = service.evaluate(evaluateRequest("unmatched incident", "QUALITY", "DEV-02",
                Map.of("alarmLevel", "CRITICAL", "qualityDefectRate", 0.02)));

        assertNull(created.getRuleId());
        assertEquals("MANUAL", created.getLevel());
        assertEquals("MANUAL", created.getAction());
        assertEquals(ExceptionCase.STATUS_OPEN, created.getStatus());
        assertTrue(created.getAiSuggestion().contains("未命中规则"));
        assertTrue(created.getAiSuggestion().contains("unmatched incident"));
        verify(notifier).notify(eq("EXCEPTION_CREATED"), any());

        rules.clear();
        assertNull(service.findMatchingRule(Map.of("alarmLevel", "CRITICAL")));
    }

    @Test
    void noRuleAtAllStillFallsBackToManual() {
        lenient().when(ruleMapper.selectList(any())).thenReturn(null);
        ExceptionCase created = service.evaluate(evaluateRequest("empty rules", null, null, Map.of("x", 1)));
        assertEquals("MANUAL", created.getLevel());
        assertEquals("MANUAL", created.getSourceType());
        assertNull(created.getRuleId());
        assertNotNull(created.getId());
    }

    /* ==================== Actions ==================== */

    @Test
    void autoResolveRuleAutoHandlesCaseAndHonoursNotifyFlag() {
        rules.add(rule(1, "critical auto", 100, 1, "{\"alarmLevel\":\"CRITICAL\",\"source\":\"device\"}",
                "AUTO_RESOLVE", "{\"notify\":false,\"markDegraded\":false}"));
        ExceptionCase created = service.evaluate(evaluateRequest("Sensor spike", "ALARM", "DEV-01",
                Map.of("alarmLevel", "CRITICAL", "source", "device")));

        assertEquals("AUTO_RESOLVE", created.getLevel());
        assertEquals("AUTO_RESOLVE", created.getAction());
        assertEquals(ExceptionCase.STATUS_AUTO_RESOLVED, created.getStatus());
        assertEquals("system", created.getHandledBy());
        assertNotNull(created.getHandledAt());
        assertFalse(degradedRegistry.isDegraded("DEV-01"));
        verify(notifier, never()).notify(any(), any());
        assertTrue(created.getAiSuggestion().contains("自动处置"));
        assertEquals(Map.of("alarmLevel", "CRITICAL", "source", "device"), created.getFacts());
        verify(auditService).record(eq("EXCEPTION_EVALUATE"), eq("EXCEPTION_CASE"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), any());
    }

    @Test
    void degradeRuleMarksDeviceDegradedAndNotifies() {
        rules.add(rule(2, "fault degrade", 80, 1, "{\"deviceStatus\":\"FAULT\"}",
                "DEGRADE", "{\"notify\":true,\"markDegraded\":true}"));
        ExceptionCase created = service.evaluate(evaluateRequest("Axis fault", "DEVICE", "DEV-09",
                Map.of("deviceStatus", "FAULT")));

        assertEquals("DEGRADE", created.getLevel());
        assertEquals(ExceptionCase.STATUS_DEGRADED, created.getStatus());
        assertEquals("system", created.getHandledBy());
        assertNotNull(created.getHandledAt());
        assertTrue(degradedRegistry.isDegraded("DEV-09"));
        assertEquals(1, degradedRegistry.snapshot().size());
        assertEquals(String.valueOf(created.getId()), degradedRegistry.snapshot().get(0).get("caseId"));
        verify(notifier).notify(eq("EXCEPTION_CREATED"), any());
        assertTrue(created.getAiSuggestion().contains("降级运行"));
        assertTrue(created.getAiSuggestion().contains("DEV-09"));
    }

    @Test
    void degradeRuleRespectsQualityDefectRateThreshold() {
        rules.add(rule(3, "quality degrade", 60, 1, "{\"qualityDefectRateGt\":0.05}",
                "DEGRADE", "{\"notify\":false,\"markDegraded\":true}"));
        ExceptionCase degraded = service.evaluate(evaluateRequest("Defect spike", "QUALITY", "LINE-1",
                Map.of("qualityDefectRate", 0.08)));
        assertEquals(ExceptionCase.STATUS_DEGRADED, degraded.getStatus());
        assertEquals(3L, degraded.getRuleId());

        ExceptionCase notMatched = service.evaluate(evaluateRequest("Minor defects", "QUALITY", "LINE-1",
                Map.of("qualityDefectRate", 0.04)));
        assertNull(notMatched.getRuleId());
        assertEquals("MANUAL", notMatched.getLevel());
    }

    @Test
    void degradeWithMarkDegradedFalseDoesNotRegisterDeviceOrNotify() {
        rules.add(rule(2, "quiet degrade", 80, 1, "{\"deviceStatus\":\"FAULT\"}",
                "DEGRADE", "{\"notify\":false,\"markDegraded\":false}"));
        ExceptionCase created = service.evaluate(evaluateRequest("Fault", "DEVICE", "DEV-10",
                Map.of("deviceStatus", "FAULT")));
        assertEquals(ExceptionCase.STATUS_DEGRADED, created.getStatus());
        assertFalse(degradedRegistry.isDegraded("DEV-10"));
        verify(notifier, never()).notify(any(), any());
    }

    @Test
    void delayRuleFallsToManualAndManualAlwaysNotifiesEvenIfNotifyFlagIsFalse() {
        rules.add(rule(4, "delay manual", 40, 1, "{\"delayMinutesGt\":30}", "MANUAL", "{\"notify\":false}"));
        ExceptionCase created = service.evaluate(evaluateRequest("Order late", "MANUAL", null,
                Map.of("delayMinutes", 45)));
        assertEquals(4L, created.getRuleId());
        assertEquals(ExceptionCase.STATUS_OPEN, created.getStatus());
        verify(notifier).notify(eq("EXCEPTION_CREATED"), any());
    }

    @Test
    void invalidRuleLevelInDatabaseFallsBackToManual() {
        rules.add(rule(1, "broken level", 100, 1, "{\"alarmLevel\":\"CRITICAL\"}", "BOGUS", "{}"));
        ExceptionCase created = service.evaluate(evaluateRequest("x", "ALARM", null, Map.of("alarmLevel", "CRITICAL")));
        assertEquals(1L, created.getRuleId());
        assertEquals("MANUAL", created.getLevel());
        assertEquals(ExceptionCase.STATUS_OPEN, created.getStatus());
    }

    /* ==================== AI suggestions ==================== */

    @Test
    void aiSuggestionUsesExternalClientTextWhenAvailable() {
        rules.add(rule(1, "auto", 100, 1, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE", "{\"notify\":false}"));
        when(aiClient.suggest(any(), any())).thenReturn("AI 诊断：NORMAL（故障概率 12%）");
        ExceptionCase created = service.evaluate(evaluateRequest("t", "ALARM", "DEV-01", Map.of("alarmLevel", "CRITICAL")));
        assertEquals("AI 诊断：NORMAL（故障概率 12%）", created.getAiSuggestion());
    }

    @Test
    void aiSuggestionFallsBackToDeterministicTextWhenClientThrowsOrReturnsBlank() {
        rules.add(rule(1, "auto", 100, 1, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE", "{\"notify\":false}"));
        when(aiClient.suggest(any(), any())).thenThrow(new RuntimeException("ai down"));
        ExceptionCase created = service.evaluate(evaluateRequest("Spike", "ALARM", "DEV-01",
                Map.of("alarmLevel", "CRITICAL", "temperature", 95)));
        assertNotNull(created.getAiSuggestion());
        assertTrue(created.getAiSuggestion().contains("auto"));
        assertTrue(created.getAiSuggestion().contains("AUTO_RESOLVE"));
        assertTrue(created.getAiSuggestion().contains("temperature=95"));
        assertEquals(ExceptionCase.STATUS_AUTO_RESOLVED, created.getStatus(), "AI failure must never fail evaluation");

        org.mockito.Mockito.doReturn("   ").when(aiClient).suggest(any(), any());
        ExceptionCase second = service.evaluate(evaluateRequest("Spike 2", "ALARM", "DEV-01", Map.of("alarmLevel", "CRITICAL")));
        assertTrue(second.getAiSuggestion().contains("auto"));
    }

    @Test
    void suggestionServiceFallbackIsDeterministicAndHandlesNullRule() {
        AiSuggestionService suggestionService = new AiSuggestionService(aiClient);
        ExceptionCase draft = new ExceptionCase();
        draft.setTitle("Case title");
        draft.setLevel("MANUAL");
        String first = suggestionService.fallback(draft, null, Map.of("b", 2, "a", 1));
        String second = suggestionService.fallback(draft, null, Map.of("a", 1, "b", 2));
        assertEquals(first, second);
        assertTrue(first.contains("未命中规则"));
        assertTrue(first.contains("a=1, b=2"));
        assertTrue(first.contains("人工介入"));
    }

    /* ==================== Validation ==================== */

    @Test
    void evaluateValidatesTitleSourceTypeAndFacts() {
        BizException nullBody = assertThrows(BizException.class, () -> service.evaluate(null));
        assertEquals(400, nullBody.getCode());

        BizException noTitle = assertThrows(BizException.class,
                () -> service.evaluate(evaluateRequest("  ", "ALARM", null, Map.of())));
        assertEquals(400, noTitle.getCode());
        assertTrue(noTitle.getMessage().contains("title"));

        BizException badSource = assertThrows(BizException.class,
                () -> service.evaluate(evaluateRequest("t", "ROBOT", null, Map.of())));
        assertEquals(400, badSource.getCode());
        assertTrue(badSource.getMessage().contains("sourceType"));

        ExceptionCase created = service.evaluate(evaluateRequest("t", "quality", null, null));
        assertEquals("QUALITY", created.getSourceType());
        assertEquals(Map.of(), created.getFacts());
    }

    /* ==================== Case transitions ==================== */

    @Test
    void openCaseCanBeEscalatedThenResolved() {
        ExceptionCase created = service.evaluate(evaluateRequest("Needs eyes", "MANUAL", "DEV-03", Map.of()));
        assertEquals(ExceptionCase.STATUS_OPEN, created.getStatus());

        CaseActionRequest escalate = new CaseActionRequest();
        escalate.setHandledBy("bob");
        escalate.setRemark("needs expert");
        ExceptionCase escalated = service.escalate(created.getId(), escalate);
        assertEquals(ExceptionCase.STATUS_ESCALATED, escalated.getStatus());
        assertEquals("bob", escalated.getHandledBy());
        assertNotNull(escalated.getHandledAt());
        verify(notifier).notify(eq("EXCEPTION_ESCALATED"), any());
        verify(auditService).record(eq("EXCEPTION_ESCALATE"), eq("EXCEPTION_CASE"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), any());

        CaseActionRequest resolve = new CaseActionRequest();
        resolve.setHandledBy("carol");
        resolve.setRemark("fixed");
        ExceptionCase resolved = service.resolve(created.getId(), resolve);
        assertEquals(ExceptionCase.STATUS_RESOLVED, resolved.getStatus());
        assertEquals("carol", resolved.getHandledBy());
        verify(auditService).record(eq("EXCEPTION_RESOLVE"), eq("EXCEPTION_CASE"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), any());

        // RESOLVED is terminal for both transitions
        assertThrows(BizException.class, () -> service.resolve(created.getId(), null));
        assertThrows(BizException.class, () -> service.escalate(created.getId(), null));
    }

    @Test
    void resolveDefaultsHandlerToSystemWhenNoUserOrBody() {
        ExceptionCase created = service.evaluate(evaluateRequest("open", "MANUAL", null, Map.of()));
        ExceptionCase resolved = service.resolve(created.getId(), null);
        assertEquals(ExceptionCase.STATUS_RESOLVED, resolved.getStatus());
        assertEquals("system", resolved.getHandledBy());
    }

    @Test
    void resolvingDegradedCaseClearsDeviceDegradedFlag() {
        rules.add(rule(2, "fault degrade", 80, 1, "{\"deviceStatus\":\"FAULT\"}",
                "DEGRADE", "{\"notify\":false,\"markDegraded\":true}"));
        ExceptionCase created = service.evaluate(evaluateRequest("Fault", "DEVICE", "DEV-11",
                Map.of("deviceStatus", "FAULT")));
        assertTrue(degradedRegistry.isDegraded("DEV-11"));

        ExceptionCase resolved = service.resolve(created.getId(), new CaseActionRequest());
        assertEquals(ExceptionCase.STATUS_RESOLVED, resolved.getStatus());
        assertFalse(degradedRegistry.isDegraded("DEV-11"));
        assertTrue(service.listDegraded().isEmpty());
    }

    @Test
    void invalidTransitionsAreRejected() {
        rules.add(rule(1, "auto", 100, 1, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE", "{\"notify\":false}"));
        ExceptionCase autoResolved = service.evaluate(evaluateRequest("auto", "ALARM", null, Map.of("alarmLevel", "CRITICAL")));
        assertEquals(ExceptionCase.STATUS_AUTO_RESOLVED, autoResolved.getStatus());

        BizException resolveAuto = assertThrows(BizException.class, () -> service.resolve(autoResolved.getId(), null));
        assertEquals(400, resolveAuto.getCode());
        assertTrue(resolveAuto.getMessage().contains("AUTO_RESOLVED"));
        BizException escalateAuto = assertThrows(BizException.class, () -> service.escalate(autoResolved.getId(), null));
        assertEquals(400, escalateAuto.getCode());

        ExceptionCase open = service.evaluate(evaluateRequest("open", "MANUAL", null, Map.of()));
        service.escalate(open.getId(), null);
        BizException doubleEscalate = assertThrows(BizException.class, () -> service.escalate(open.getId(), null));
        assertTrue(doubleEscalate.getMessage().contains("OPEN"));

        BizException missing = assertThrows(BizException.class, () -> service.resolve(99999L, null));
        assertEquals(404, missing.getCode());
    }

    /* ==================== Queries ==================== */

    @Test
    void listCasesFiltersByStatusAndLevelAndSortsNewestFirst() {
        rules.add(rule(1, "auto", 100, 1, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE", "{\"notify\":false}"));
        rules.add(rule(2, "degrade", 90, 1, "{\"deviceStatus\":\"FAULT\"}", "DEGRADE", "{\"notify\":false}"));
        ExceptionCase auto = service.evaluate(evaluateRequest("a", "ALARM", null, Map.of("alarmLevel", "CRITICAL")));
        ExceptionCase degraded = service.evaluate(evaluateRequest("d", "DEVICE", "DEV-01", Map.of("deviceStatus", "FAULT")));
        ExceptionCase open = service.evaluate(evaluateRequest("o", "MANUAL", null, Map.of()));

        List<ExceptionCase> all = service.listCases(null, null);
        assertEquals(3, all.size());
        assertEquals(open.getId(), all.get(0).getId(), "newest case first");
        assertEquals(degraded.getId(), all.get(1).getId());
        assertEquals(auto.getId(), all.get(2).getId());

        List<ExceptionCase> openOnly = service.listCases("open", null);
        assertEquals(1, openOnly.size());
        assertEquals(open.getId(), openOnly.get(0).getId());
        assertEquals(Map.of(), openOnly.get(0).getFacts());

        List<ExceptionCase> automated = service.listCases(null, "auto_resolve");
        assertEquals(1, automated.size());
        assertEquals(auto.getId(), automated.get(0).getId());

        List<ExceptionCase> none = service.listCases("DEGRADED", "MANUAL");
        assertTrue(none.isEmpty());

        BizException badStatus = assertThrows(BizException.class, () -> service.listCases("NOPE", null));
        assertEquals(400, badStatus.getCode());
        BizException badLevel = assertThrows(BizException.class, () -> service.listCases(null, "NOPE"));
        assertEquals(400, badLevel.getCode());
    }

    /* ==================== createMaintenanceProposal action ==================== */

    @Test
    @SuppressWarnings("unchecked")
    void createMaintenanceProposalActionInsertsPendingProposalAndReferencesIt() {
        rules.add(rule(4, "Order delay above 30 min", 40, 1, "{\"delayMinutesGt\":30}", "MANUAL",
                "{\"notify\":true,\"markDegraded\":false,\"createMaintenanceProposal\":true}"));

        ExceptionCase created = service.evaluate(evaluateRequest("Order late", "MANUAL", "DEV-42",
                Map.of("delayMinutes", 45)));

        assertEquals(1, proposals.size());
        MaintenanceProposal proposal = proposals.get(0);
        assertEquals("DEV-42", proposal.getDeviceCode());
        assertEquals("PENDING", proposal.getStatus());
        assertEquals("MEDIUM", proposal.getSeverity());
        assertEquals("异常分级维护建议: Order late", proposal.getTitle());
        assertNotNull(proposal.getDescription());
        assertTrue(proposal.getDescription().contains("source=exception"), proposal.getDescription());
        assertTrue(proposal.getDescription().contains("Order late"));
        assertTrue(proposal.getDescription().contains("MANUAL"));
        assertTrue(proposal.getDescription().contains("delayMinutes"));
        assertEquals(created.getAiSuggestion(), proposal.getSuggestedAction());
        assertEquals(0, proposal.getDeleted());
        assertNotNull(proposal.getCreateTime());
        assertNotNull(proposal.getUpdateTime());

        assertNotNull(created.getMaintenanceProposalId());
        assertEquals(proposal.getId(), created.getMaintenanceProposalId());
        assertTrue(created.getDetail().contains("maintenanceProposalId=" + proposal.getId()));
        verify(caseMapper).updateById(created);

        ArgumentCaptor<Map<String, Object>> auditCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq("EXCEPTION_EVALUATE"), eq("EXCEPTION_CASE"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), auditCaptor.capture());
        Map<String, Object> detail = auditCaptor.getValue();
        assertEquals(true, detail.get("createMaintenanceProposal"));
        assertEquals("CREATED", detail.get("maintenanceProposalResult"));
        assertEquals(true, detail.get("maintenanceProposalCreated"));
        assertEquals(String.valueOf(proposal.getId()), detail.get("maintenanceProposalId"));
        verify(auditService, never()).record(eq("EXCEPTION_MAINTENANCE_PROPOSAL"), any(), any(), any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void createMaintenanceProposalReusesExistingOpenProposalForSameDevice() {
        MaintenanceProposal existing = new MaintenanceProposal();
        existing.setId(77L);
        existing.setDeviceCode("DEV-42");
        existing.setStatus("PENDING");
        existing.setDeleted(0);
        when(maintenanceProposalMapper.selectList(any())).thenReturn(List.of(existing));
        rules.add(rule(4, "Order delay above 30 min", 40, 1, "{\"delayMinutesGt\":30}", "MANUAL",
                "{\"notify\":false,\"createMaintenanceProposal\":true}"));

        ExceptionCase created = service.evaluate(evaluateRequest("Order late", "MANUAL", "DEV-42",
                Map.of("delayMinutes", 45)));

        assertTrue(proposals.isEmpty());
        verify(maintenanceProposalMapper, never()).insert(any(MaintenanceProposal.class));
        assertEquals(77L, created.getMaintenanceProposalId());
        assertTrue(created.getDetail().contains("maintenanceProposalId=77"));
        verify(caseMapper).updateById(created);

        ArgumentCaptor<Map<String, Object>> auditCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq("EXCEPTION_EVALUATE"), eq("EXCEPTION_CASE"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), auditCaptor.capture());
        assertEquals("DUPLICATE", auditCaptor.getValue().get("maintenanceProposalResult"));
        assertEquals(false, auditCaptor.getValue().get("maintenanceProposalCreated"));
        assertEquals("77", auditCaptor.getValue().get("maintenanceProposalId"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void createMaintenanceProposalFailureIsLoggedAuditedAndDoesNotFailEvaluate() {
        when(maintenanceProposalMapper.selectList(any())).thenThrow(new RuntimeException("proposal table unavailable"));
        rules.add(rule(5, "Quality defect degrade", 60, 1, "{\"qualityDefectRateGt\":0.05}", "DEGRADE",
                "{\"notify\":false,\"markDegraded\":true,\"createMaintenanceProposal\":true}"));

        ExceptionCase created = service.evaluate(evaluateRequest("Defect spike", "QUALITY", "DEV-55",
                Map.of("qualityDefectRate", 0.08)));

        assertNotNull(created.getId());
        assertEquals(ExceptionCase.STATUS_DEGRADED, created.getStatus());
        assertEquals("DEGRADE", created.getLevel());
        assertTrue(degradedRegistry.isDegraded("DEV-55"));
        assertNull(created.getMaintenanceProposalId());
        assertFalse(created.getDetail().contains("maintenanceProposalId="));
        assertTrue(proposals.isEmpty());
        verify(caseMapper, never()).updateById(any(ExceptionCase.class));

        ArgumentCaptor<Map<String, Object>> evaluateAudit = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq("EXCEPTION_EVALUATE"), eq("EXCEPTION_CASE"),
                eq(String.valueOf(created.getId())), eq("SUCCESS"), evaluateAudit.capture());
        assertEquals("FAILED", evaluateAudit.getValue().get("maintenanceProposalResult"));
        assertEquals(false, evaluateAudit.getValue().get("maintenanceProposalCreated"));
        assertTrue(String.valueOf(evaluateAudit.getValue().get("maintenanceProposalError")).contains("proposal table unavailable"));
        assertFalse(evaluateAudit.getValue().containsKey("maintenanceProposalId"));

        ArgumentCaptor<Map<String, Object>> failureAudit = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq("EXCEPTION_MAINTENANCE_PROPOSAL"), eq("EXCEPTION_CASE"),
                eq(String.valueOf(created.getId())), eq("FAILURE"), failureAudit.capture());
        assertEquals("DEV-55", failureAudit.getValue().get("deviceId"));
        assertTrue(String.valueOf(failureAudit.getValue().get("error")).contains("proposal table unavailable"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void createMaintenanceProposalInsertFailureAlsoDoesNotFailEvaluate() {
        when(maintenanceProposalMapper.insert(any(MaintenanceProposal.class))).thenThrow(new RuntimeException("duplicate key"));
        rules.add(rule(6, "Fault degrade with proposal", 80, 1, "{\"deviceStatus\":\"FAULT\"}", "DEGRADE",
                "{\"notify\":false,\"markDegraded\":false,\"createMaintenanceProposal\":true}"));

        ExceptionCase created = service.evaluate(evaluateRequest("Axis fault", "DEVICE", "DEV-77",
                Map.of("deviceStatus", "FAULT")));

        assertEquals(ExceptionCase.STATUS_DEGRADED, created.getStatus());
        assertNull(created.getMaintenanceProposalId());
        assertEquals("FAILED", auditDetail(created).get("maintenanceProposalResult"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void createMaintenanceProposalSkipsWithoutDeviceAndWhenFlagIsFalse() {
        rules.add(rule(6, "Order delay manual", 40, 1, "{\"delayMinutesGt\":30}", "MANUAL",
                "{\"notify\":false,\"createMaintenanceProposal\":true}"));
        ExceptionCase noDevice = service.evaluate(evaluateRequest("Order late", "MANUAL", null,
                Map.of("delayMinutes", 45)));

        assertTrue(proposals.isEmpty());
        verify(maintenanceProposalMapper, never()).insert(any(MaintenanceProposal.class));
        assertNull(noDevice.getMaintenanceProposalId());
        assertEquals("SKIPPED", auditDetail(noDevice).get("maintenanceProposalResult"));
        assertNull(auditDetail(noDevice).get("maintenanceProposalId"));

        rules.clear();
        rules.add(rule(1, "critical auto", 100, 1, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE",
                "{\"notify\":false,\"createMaintenanceProposal\":false}"));
        ExceptionCase auto = service.evaluate(evaluateRequest("a", "ALARM", "DEV-01", Map.of("alarmLevel", "CRITICAL")));

        assertNull(auto.getMaintenanceProposalId());
        verify(maintenanceProposalMapper, never()).insert(any(MaintenanceProposal.class));
        Map<String, Object> autoAudit = auditDetail(auto);
        assertEquals(false, autoAudit.get("createMaintenanceProposal"));
        assertFalse(autoAudit.containsKey("maintenanceProposalResult"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> auditDetail(ExceptionCase exceptionCase) {
        ArgumentCaptor<Map<String, Object>> auditCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditService).record(eq("EXCEPTION_EVALUATE"), eq("EXCEPTION_CASE"),
                eq(String.valueOf(exceptionCase.getId())), eq("SUCCESS"), auditCaptor.capture());
        return auditCaptor.getValue();
    }

    @Test
    void getCaseReturnsFactsAndMissingIdIs404() {
        ExceptionCase created = service.evaluate(evaluateRequest("x", "MANUAL", "DEV-01", Map.of("k", "v")));
        ExceptionCase loaded = service.getCase(created.getId());
        assertEquals("v", loaded.getFacts().get("k"));
        assertEquals(List.of("k"), loaded.getFacts().keySet().stream().collect(Collectors.toList()));
        assertEquals(404, assertThrows(BizException.class, () -> service.getCase(123456L)).getCode());
        assertEquals(400, assertThrows(BizException.class, () -> service.getCase(null)).getCode());
    }
}
