package com.mes.dashboard.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mes.common.exception.GlobalExceptionHandler;
import com.mes.common.service.AuditService;
import com.mes.dashboard.entity.ExceptionCase;
import com.mes.dashboard.entity.ExceptionRule;
import com.mes.dashboard.exception.AiSuggestionService;
import com.mes.dashboard.exception.DegradedStateRegistry;
import com.mes.dashboard.exception.ExceptionAiClient;
import com.mes.dashboard.exception.ExceptionNotifier;
import com.mes.dashboard.exception.ExceptionPredicateEvaluator;
import com.mes.dashboard.exception.ExceptionRuleService;
import com.mes.dashboard.exception.ExceptionRuleValidator;
import com.mes.dashboard.exception.ExceptionService;
import com.mes.dashboard.mapper.ExceptionCaseMapper;
import com.mes.dashboard.mapper.ExceptionRuleMapper;
import com.mes.dashboard.mapper.MaintenanceProposalMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MockMvc tests for exception rules and cases. Controller → service → mappers chain with
 * in-memory mapper answers, mocked AI client / notifier / audit.
 */
@ExtendWith(MockitoExtension.class)
class ExceptionControllerTest {

    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule());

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

    private MockMvc mockMvc;
    private final Map<Long, ExceptionRule> rules = new LinkedHashMap<>();
    private final Map<Long, ExceptionCase> cases = new LinkedHashMap<>();
    private final AtomicLong ruleIds = new AtomicLong(1000);
    private final AtomicLong caseIds = new AtomicLong(2000);

    @BeforeEach
    void setUp() {
        rules.clear();
        cases.clear();

        lenient().when(ruleMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(rules.values()));
        lenient().when(ruleMapper.selectById(any())).thenAnswer(inv -> rules.get(((Number) inv.getArgument(0)).longValue()));
        lenient().when(ruleMapper.selectCount(any())).thenReturn(0L);
        lenient().when(ruleMapper.insert(any(ExceptionRule.class))).thenAnswer(inv -> {
            ExceptionRule rule = inv.getArgument(0);
            if (rule.getId() == null) {
                rule.setId(ruleIds.incrementAndGet());
            }
            rules.put(rule.getId(), rule);
            return 1;
        });
        lenient().when(ruleMapper.updateById(any(ExceptionRule.class))).thenAnswer(inv -> {
            ExceptionRule rule = inv.getArgument(0);
            rules.put(rule.getId(), rule);
            return 1;
        });
        lenient().when(ruleMapper.deleteById(any(Long.class))).thenAnswer(inv -> {
            rules.remove(((Number) inv.getArgument(0)).longValue());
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

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        ExceptionRuleService ruleService = new ExceptionRuleService(ruleMapper,
                new ExceptionRuleValidator(mapper), auditService);
        ExceptionService exceptionService = new ExceptionService(ruleMapper, caseMapper, maintenanceProposalMapper,
                new ExceptionPredicateEvaluator(mapper), new AiSuggestionService(aiClient),
                new DegradedStateRegistry(), notifier, auditService, mapper);
        ExceptionController controller = new ExceptionController(ruleService, exceptionService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private JsonNode body(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private String createRule(String name, int priority, String condition, String level, String actionConfig) throws Exception {
        String payload = JSON.writeValueAsString(Map.of(
                "name", name,
                "priority", priority,
                "enabled", true,
                "conditionJson", condition,
                "level", level,
                "actionConfig", actionConfig));
        MvcResult result = mockMvc.perform(post("/dashboard/exception-rules")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk())
                .andReturn();
        return body(result).path("data").path("id").asText();
    }

    private String evaluate(String payload) throws Exception {
        MvcResult result = mockMvc.perform(post("/dashboard/exceptions/evaluate")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk())
                .andReturn();
        return body(result).path("data").path("id").asText();
    }

    @Test
    void ruleCrudEndpointsWork() throws Exception {
        String id = createRule("Critical alarm", 100, "{\"alarmLevel\":\"CRITICAL\"}", "AUTO_RESOLVE",
                "{\"notify\":false}");
        mockMvc.perform(get("/dashboard/exception-rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("Critical alarm"))
                .andExpect(jsonPath("$.data[0].level").value("AUTO_RESOLVE"));

        mockMvc.perform(get("/dashboard/exception-rules/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(id));

        MvcResult updated = mockMvc.perform(put("/dashboard/exception-rules/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Critical alarm v2\",\"priority\":120,\"enabled\":false,"
                                + "\"conditionJson\":\"{\\\"deviceStatus\\\":\\\"FAULT\\\"}\",\"level\":\"DEGRADE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Critical alarm v2"))
                .andExpect(jsonPath("$.data.priority").value(120))
                .andExpect(jsonPath("$.data.enabled").value(0))
                .andExpect(jsonPath("$.data.level").value("DEGRADE"))
                .andReturn();
        assertEquals(id, body(updated).path("data").path("id").asText());

        mockMvc.perform(post("/dashboard/exception-rules")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"bad\",\"conditionJson\":\"{\\\"delayMinutesGt\\\":\\\"soon\\\"}\",\"level\":\"MANUAL\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(delete("/dashboard/exception-rules/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(get("/dashboard/exception-rules/" + id))
                .andExpect(status().isNotFound());
    }

    @Test
    void evaluateCreatesDegradedCaseWithAiSuggestionAndResolveClearsIt() throws Exception {
        createRule("Device fault degrade", 80, "{\"deviceStatus\":\"FAULT\"}", "DEGRADE",
                "{\"notify\":true,\"markDegraded\":true}");
        createRule("Delay manual", 40, "{\"delayMinutesGt\":30}", "MANUAL", "{\"notify\":true}");

        MvcResult result = mockMvc.perform(post("/dashboard/exceptions/evaluate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceType\":\"DEVICE\",\"sourceId\":\"evt-1\",\"deviceId\":\"DEV-77\","
                                + "\"title\":\"Axis fault\",\"detail\":\"servo alarm\",\"facts\":{\"deviceStatus\":\"FAULT\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.level").value("DEGRADE"))
                .andExpect(jsonPath("$.data.action").value("DEGRADE"))
                .andExpect(jsonPath("$.data.status").value("DEGRADED"))
                .andExpect(jsonPath("$.data.deviceId").value("DEV-77"))
                .andExpect(jsonPath("$.data.facts.deviceStatus").value("FAULT"))
                .andExpect(jsonPath("$.data.aiSuggestion").isNotEmpty())
                .andReturn();
        String caseId = body(result).path("data").path("id").asText();
        assertTrue(body(result).path("data").path("aiSuggestion").asText().contains("Device fault degrade"));
        verify(notifier).notify(eq("EXCEPTION_CREATED"), any());

        mockMvc.perform(get("/dashboard/exceptions/degraded"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].deviceId").value("DEV-77"))
                .andExpect(jsonPath("$.data[0].caseId").value(caseId));

        mockMvc.perform(post("/dashboard/exceptions/" + caseId + "/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handledBy\":\"carol\",\"remark\":\"replaced servo\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED"))
                .andExpect(jsonPath("$.data.handledBy").value("carol"));

        mockMvc.perform(get("/dashboard/exceptions/degraded"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        mockMvc.perform(post("/dashboard/exceptions/" + caseId + "/resolve"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void evaluateManualFallbackEscalateAndListFilters() throws Exception {
        createRule("Delay manual", 40, "{\"delayMinutesGt\":30}", "MANUAL", "{\"notify\":true}");

        String openId = evaluate("{\"sourceType\":\"MANUAL\",\"title\":\"Order late\",\"facts\":{\"delayMinutes\":45}}");
        String fallbackId = evaluate("{\"sourceType\":\"QUALITY\",\"title\":\"Minor issue\",\"facts\":{\"qualityDefectRate\":0.01}}");

        mockMvc.perform(get("/dashboard/exceptions/" + fallbackId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.level").value("MANUAL"))
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andExpect(jsonPath("$.data.ruleId").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.aiSuggestion").value(org.hamcrest.Matchers.containsString("未命中规则")));

        mockMvc.perform(post("/dashboard/exceptions/" + openId + "/escalate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"handledBy\":\"dave\",\"remark\":\"needs planner\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ESCALATED"))
                .andExpect(jsonPath("$.data.handledBy").value("dave"));
        verify(notifier).notify(eq("EXCEPTION_ESCALATED"), any());

        // Escalating again is an invalid transition
        mockMvc.perform(post("/dashboard/exceptions/" + openId + "/escalate"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/dashboard/exceptions").param("status", "OPEN").param("level", "MANUAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(fallbackId));

        mockMvc.perform(get("/dashboard/exceptions").param("status", "ESCALATED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(openId));

        mockMvc.perform(get("/dashboard/exceptions").param("level", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void autoResolveRuleAutoClosesCaseAndAiFailureNeverBreaksEvaluate() throws Exception {
        createRule("Critical alarm", 100, "{\"alarmLevel\":\"CRITICAL\",\"source\":\"device\"}", "AUTO_RESOLVE",
                "{\"notify\":false}");
        lenient().when(aiClient.suggest(any(), any())).thenThrow(new RuntimeException("AI unreachable"));

        String caseId = evaluate("{\"sourceType\":\"ALARM\",\"sourceId\":\"alarm-9\",\"deviceId\":\"DEV-01\","
                + "\"title\":\"Temperature critical\",\"facts\":{\"alarmLevel\":\"CRITICAL\",\"source\":\"device\",\"temperature\":91}}");

        mockMvc.perform(get("/dashboard/exceptions/" + caseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AUTO_RESOLVED"))
                .andExpect(jsonPath("$.data.handledBy").value("system"))
                .andExpect(jsonPath("$.data.aiSuggestion").value(org.hamcrest.Matchers.containsString("AUTO_RESOLVE")));

        mockMvc.perform(post("/dashboard/exceptions/" + caseId + "/resolve"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("AUTO_RESOLVED")));

        mockMvc.perform(get("/dashboard/exceptions").param("level", "AUTO_RESOLVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void evaluateValidationErrorsReturn400AndMissingCaseReturns404() throws Exception {
        mockMvc.perform(post("/dashboard/exceptions/evaluate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceType\":\"ALARM\",\"facts\":{}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("title")));

        mockMvc.perform(post("/dashboard/exceptions/evaluate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceType\":\"ROBOT\",\"title\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("sourceType")));

        mockMvc.perform(get("/dashboard/exceptions/424242"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/dashboard/exceptions/424242/escalate"))
                .andExpect(status().isNotFound());
    }
}
