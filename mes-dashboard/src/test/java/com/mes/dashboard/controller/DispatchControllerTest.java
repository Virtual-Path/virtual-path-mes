package com.mes.dashboard.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mes.common.exception.GlobalExceptionHandler;
import com.mes.common.service.AuditService;
import com.mes.dashboard.dispatch.DeviceCommandClient;
import com.mes.dashboard.dispatch.DeviceCommandRequest;
import com.mes.dashboard.dispatch.DeviceCommandResult;
import com.mes.dashboard.dispatch.DispatchScenarioCommandGenerator;
import com.mes.dashboard.dispatch.DispatchService;
import com.mes.dashboard.dispatch.DispatchWhitelistService;
import com.mes.dashboard.entity.DispatchBatch;
import com.mes.dashboard.entity.DispatchCommand;
import com.mes.dashboard.entity.DispatchWhitelist;
import com.mes.dashboard.mapper.DispatchBatchMapper;
import com.mes.dashboard.mapper.DispatchCommandMapper;
import com.mes.dashboard.mapper.DispatchWhitelistMapper;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MockMvc controller tests for the dispatch API. The full controller → service → mappers chain is
 * exercised with in-memory mapper answers and a mocked device gateway client.
 */
@ExtendWith(MockitoExtension.class)
class DispatchControllerTest {

    private static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule());

    private static final String SCENARIO = """
            {
              "scenarioId": "line-mes-01",
              "zones": [{"id": "z1", "lines": [{"id": "l1", "stations": [
                {"id": "st_10", "process": {"cycleTime": {"dist": "constant", "value": 5}, "setup": 420, "scrapRate": 0.01}},
                {"id": "st_20", "tags": ["device:PLC-01"], "process": {"cycleTime": {"dist": "triangular", "min": 55, "mode": 65, "max": 80}}}
              ]}]}],
              "products": [{"id": "p1", "route": ["st_10", "st_20"]}],
              "orders": [{"id": "o1", "productId": "p1", "qty": 150}]
            }
            """;

    @Mock
    private DispatchBatchMapper batchMapper;
    @Mock
    private DispatchCommandMapper commandMapper;
    @Mock
    private DispatchWhitelistMapper whitelistMapper;
    @Mock
    private DeviceCommandClient gateway;
    @Mock
    private AuditService auditService;

    private MockMvc mockMvc;
    private final Map<Long, DispatchBatch> batches = new LinkedHashMap<>();
    private final Map<Long, DispatchCommand> commands = new LinkedHashMap<>();
    private final List<DispatchWhitelist> whitelist = new ArrayList<>();
    private final List<DeviceCommandRequest> sent = new ArrayList<>();
    private final AtomicLong batchIds = new AtomicLong(200);
    private final AtomicLong commandIds = new AtomicLong(600);
    private final AtomicLong whitelistIds = new AtomicLong(300);
    private final AtomicReference<Function<DeviceCommandRequest, DeviceCommandResult>> gatewayBehavior =
            new AtomicReference<>(request -> DeviceCommandResult.builder()
                    .accepted(true).acked(true).value(request.getValue()).readbackValue(request.getValue()).build());

    @BeforeEach
    void setUp() {
        batches.clear();
        commands.clear();
        whitelist.clear();
        sent.clear();
        whitelist.add(entry(1L, "line-mes-01", "holding:*", "*", 1));
        whitelist.add(entry(2L, "PLC-01", "holding:400*", "UInt16", 1));

        lenient().when(batchMapper.insert(any(DispatchBatch.class))).thenAnswer(inv -> {
            DispatchBatch batch = inv.getArgument(0);
            if (batch.getId() == null) {
                batch.setId(batchIds.incrementAndGet());
            }
            batches.put(batch.getId(), batch);
            return 1;
        });
        lenient().when(batchMapper.updateById(any(DispatchBatch.class))).thenAnswer(inv -> {
            DispatchBatch batch = inv.getArgument(0);
            batches.put(batch.getId(), batch);
            return 1;
        });
        lenient().when(batchMapper.selectById(any())).thenAnswer(inv -> batches.get(((Number) inv.getArgument(0)).longValue()));
        lenient().when(batchMapper.selectCount(any())).thenReturn(0L);
        lenient().when(batchMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(batches.values()));

        lenient().when(commandMapper.insert(any(DispatchCommand.class))).thenAnswer(inv -> {
            DispatchCommand command = inv.getArgument(0);
            if (command.getId() == null) {
                command.setId(commandIds.incrementAndGet());
            }
            commands.put(command.getId(), command);
            return 1;
        });
        lenient().when(commandMapper.updateById(any(DispatchCommand.class))).thenAnswer(inv -> {
            DispatchCommand command = inv.getArgument(0);
            commands.put(command.getId(), command);
            return 1;
        });
        lenient().when(commandMapper.selectList(any())).thenAnswer(inv -> commands.values().stream()
                .sorted((a, b) -> Long.compare(a.getId(), b.getId()))
                .collect(Collectors.toList()));

        lenient().when(whitelistMapper.selectList(any())).thenAnswer(inv -> new ArrayList<>(whitelist));
        lenient().when(whitelistMapper.insert(any(DispatchWhitelist.class))).thenAnswer(inv -> {
            DispatchWhitelist item = inv.getArgument(0);
            if (item.getId() == null) {
                item.setId(whitelistIds.incrementAndGet());
            }
            whitelist.add(item);
            return 1;
        });
        lenient().when(whitelistMapper.updateById(any(DispatchWhitelist.class))).thenReturn(1);
        lenient().when(whitelistMapper.deleteById(any(Long.class))).thenAnswer(inv -> {
            whitelist.removeIf(item -> item.getId().equals(((Number) inv.getArgument(0)).longValue()));
            return 1;
        });
        lenient().when(whitelistMapper.selectById(any())).thenAnswer(inv -> {
            Long id = ((Number) inv.getArgument(0)).longValue();
            return whitelist.stream().filter(item -> id.equals(item.getId())).findFirst().orElse(null);
        });
        lenient().when(whitelistMapper.selectCount(any())).thenReturn(0L);

        lenient().when(gateway.send(any(DeviceCommandRequest.class))).thenAnswer(inv -> {
            DeviceCommandRequest request = inv.getArgument(0);
            sent.add(request);
            return gatewayBehavior.get().apply(request);
        });

        ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        DispatchService dispatchService = new DispatchService(batchMapper, commandMapper, whitelistMapper, gateway,
                new DispatchScenarioCommandGenerator(), auditService, mapper);
        DispatchWhitelistService whitelistService = new DispatchWhitelistService(whitelistMapper, auditService);
        DispatchController controller = new DispatchController(dispatchService, whitelistService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static DispatchWhitelist entry(Long id, String deviceId, String pattern, String dataType, int enabled) {
        DispatchWhitelist entry = new DispatchWhitelist();
        entry.setId(id);
        entry.setDeviceId(deviceId);
        entry.setAddressPattern(pattern);
        entry.setDataType(dataType);
        entry.setEnabled(enabled);
        return entry;
    }

    private String createBody(String scenario, String scenarioId) {
        return "{\"scenarioId\":" + (scenarioId == null ? "null" : "\"" + scenarioId + "\"")
                + ",\"note\":\"mvc test\",\"scenario\":" + scenario + "}";
    }

    private String createBatch() throws Exception {
        MvcResult result = mockMvc.perform(post("/dashboard/dispatch/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(SCENARIO, null)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode root = JSON.readTree(result.getResponse().getContentAsString());
        return root.path("data").path("id").asText();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void createDryRunApproveDispatchRollbackFlowSucceeds() throws Exception {
        MvcResult created = mockMvc.perform(post("/dashboard/dispatch/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(SCENARIO, null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.scenarioId").value("line-mes-01"))
                .andExpect(jsonPath("$.data.commands.length()").value(8))
                .andExpect(jsonPath("$.data.commands[0].address").value("holding:40001"))
                .andExpect(jsonPath("$.data.commands[0].valueText").value("50"))
                .andExpect(jsonPath("$.data.commands[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data.events[0].type").value("CREATED"))
                .andReturn();
        String id = json(created).path("data").path("id").asText();

        mockMvc.perform(get("/dashboard/dispatch/batches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/dry-run"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRY_RUN"));
        assertTrue(sent.isEmpty(), "dry-run must not contact the gateway");

        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/approve")
                        .header("X-Approved-By", "alice"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.approvedBy").value("alice"));

        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/dispatch"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.commands[0].status").value("ACKED"))
                .andExpect(jsonPath("$.data.commands[0].readbackValue").value("50"));
        assertEquals(8, sent.size());

        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/rollback"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ROLLED_BACK"))
                .andExpect(jsonPath("$.data.commands[7].status").value("ROLLED_BACK"));
        assertEquals(16, sent.size());
        assertTrue(sent.get(8).getIdempotencyKey().endsWith("-rb"));
        assertEquals("0", sent.get(8).getValue());

        mockMvc.perform(get("/dashboard/dispatch/batches/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ROLLED_BACK"))
                .andExpect(jsonPath("$.data.commands.length()").value(8));
        verify(gateway, org.mockito.Mockito.times(16)).send(any());
    }

    @Test
    void dispatchPartialFailureAndRollbackThroughHttp() throws Exception {
        gatewayBehavior.set(request -> {
            if ("holding:40002".equals(request.getAddress()) && !request.getIdempotencyKey().endsWith("-rb")) {
                return DeviceCommandResult.failure("Illegal data address");
            }
            return DeviceCommandResult.builder().accepted(true).acked(true)
                    .value(request.getValue()).readbackValue(request.getValue()).build();
        });
        String id = createBatch();
        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/approve").header("X-Approved-By", "bob"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/dispatch"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.commands[1].status").value("FAILED"))
                .andExpect(jsonPath("$.data.commands[1].errorMessage").value("Illegal data address"))
                .andExpect(jsonPath("$.data.commands[0].status").value("ACKED"));

        int callsBeforeRollback = sent.size();
        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/rollback"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ROLLED_BACK"))
                .andExpect(jsonPath("$.data.commands[1].status").value("ROLLED_BACK"))
                .andExpect(jsonPath("$.data.commands[0].status").value("ROLLED_BACK"));
        assertEquals(7, sent.size() - callsBeforeRollback, "only the 7 ACKED commands are rolled back");
    }

    @Test
    void gatewayRollbackFailureLeavesBatchFailedStateVisible() throws Exception {
        String id = createBatch();
        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/approve").header("X-Approved-By", "bob"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/dispatch"))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        gatewayBehavior.set(request -> request.getIdempotencyKey().endsWith("-rb") && "holding:40001".equals(request.getAddress())
                ? DeviceCommandResult.failure("device busy")
                : DeviceCommandResult.builder().accepted(true).acked(true)
                        .value(request.getValue()).readbackValue(request.getValue()).build());

        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/rollback"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.commands[0].status").value("ACKED"))
                .andExpect(jsonPath("$.data.commands[0].errorMessage").value("Rollback failed: device busy"))
                .andExpect(jsonPath("$.data.commands[1].status").value("ROLLED_BACK"));
    }

    @Test
    void createRejectsWhitelistViolationsWith400AndListsAddresses() throws Exception {
        String rogue = """
                {"scenarioId":"rogue","zones":[{"id":"z","lines":[{"id":"l","stations":[
                  {"id":"st_1","tags":["device:ROGUE-01"],"process":{"cycleTime":{"dist":"constant","value":1}}}
                ]}]}]}
                """;
        mockMvc.perform(post("/dashboard/dispatch/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(rogue, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Whitelist violation")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("ROGUE-01 holding:40001")))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("holding:40011")));
        assertTrue(batches.isEmpty());
        verify(gateway, never()).send(any());
    }

    @Test
    void approveWithoutApproverIs400AndInvalidTransitionsAre400() throws Exception {
        String id = createBatch();
        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/approve"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Approver")));

        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/dispatch"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("DRAFT")));

        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/rollback"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/dashboard/dispatch/batches/99999/dry-run"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(404));
        verify(gateway, never()).send(any());
    }

    @Test
    void dryRunRejectsAfterWhitelistDisabled() throws Exception {
        String id = createBatch();
        whitelist.forEach(item -> item.setEnabled(0));
        mockMvc.perform(post("/dashboard/dispatch/batches/" + id + "/dry-run"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Whitelist violation")));
    }

    @Test
    void whitelistCrudEndpointsWork() throws Exception {
        mockMvc.perform(get("/dashboard/dispatch/whitelist"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        MvcResult created = mockMvc.perform(post("/dashboard/dispatch/whitelist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"line-mes-01\",\"addressPattern\":\"HOLDING:4001*\",\"dataType\":\"uint16\",\"remark\":\"new\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.addressPattern").value("holding:4001*"))
                .andExpect(jsonPath("$.data.enabled").value(1))
                .andReturn();
        String id = json(created).path("data").path("id").asText();

        mockMvc.perform(patch("/dashboard/dispatch/whitelist/" + id + "/enabled").param("enabled", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(0));

        mockMvc.perform(post("/dashboard/dispatch/whitelist")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceId\":\"line-mes-01\",\"addressPattern\":\"bad pattern!\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(delete("/dashboard/dispatch/whitelist/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
        mockMvc.perform(delete("/dashboard/dispatch/whitelist/" + id))
                .andExpect(status().isNotFound());
    }
}
