package com.mes.dashboard.dispatch;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mes.common.exception.BizException;
import com.mes.common.service.AuditService;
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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class DispatchServiceTest {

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

    private DispatchService service;
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
    private final Map<Long, DispatchBatch> batches = new LinkedHashMap<>();
    private final Map<Long, DispatchCommand> commands = new LinkedHashMap<>();
    private final List<DispatchWhitelist> whitelist = new ArrayList<>();
    private final List<DeviceCommandRequest> sentRequests = new ArrayList<>();
    private final AtomicLong batchIds = new AtomicLong(100);
    private final AtomicLong commandIds = new AtomicLong(500);

    @BeforeEach
    void setUp() {
        batches.clear();
        commands.clear();
        whitelist.clear();
        sentRequests.clear();
        whitelist.add(whitelist("line-mes-01", "holding:*", "*", 1));
        whitelist.add(whitelist("PLC-01", "holding:400*", "UInt16", 1));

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

        service = new DispatchService(batchMapper, commandMapper, whitelistMapper, gateway,
                new DispatchScenarioCommandGenerator(), auditService, objectMapper);
    }

    private static DispatchWhitelist whitelist(String deviceId, String pattern, String dataType, int enabled) {
        DispatchWhitelist entry = new DispatchWhitelist();
        entry.setDeviceId(deviceId);
        entry.setAddressPattern(pattern);
        entry.setDataType(dataType);
        entry.setEnabled(enabled);
        return entry;
    }

    private CreateBatchRequest request(String scenarioJson, String scenarioId) {
        try {
            CreateBatchRequest request = new CreateBatchRequest();
            request.setScenarioId(scenarioId);
            request.setScenario(objectMapper.readValue(scenarioJson, Map.class));
            request.setNote("unit test");
            return request;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private DispatchBatch newBatch() {
        return service.createBatch(request(SCENARIO, null));
    }

    private DispatchBatch approvedBatch() {
        DispatchBatch batch = newBatch();
        service.dryRun(batch.getId());
        return service.approve(batch.getId(), "alice");
    }

    private void stubGatewaySuccessWithReadback() {
        lenient().when(gateway.send(any(DeviceCommandRequest.class))).thenAnswer(inv -> {
            DeviceCommandRequest request = inv.getArgument(0);
            sentRequests.add(request);
            return DeviceCommandResult.builder()
                    .accepted(true).acked(true)
                    .value(request.getValue()).readbackValue(request.getValue()).build();
        });
    }

    /* ==================== Create ==================== */

    @Test
    void createBatchBuildsDraftWithDeterministicCommands() {
        DispatchBatch batch = newBatch();

        assertEquals(DispatchStatuses.DRAFT, batch.getStatus());
        assertEquals("line-mes-01", batch.getScenarioId());
        assertEquals(1, batch.getVersion());
        assertEquals("system", batch.getCreatedBy());
        assertNotNull(batch.getId());
        assertEquals(8, batch.getCommands().size());
        assertTrue(batch.getCommands().stream().allMatch(c -> DispatchCommand.STATUS_PENDING.equals(c.getStatus())));
        assertTrue(batch.getCommands().stream().allMatch(c -> c.getPreviousValueText() == null));

        Set<String> keys = batch.getCommands().stream().map(DispatchCommand::getIdempotencyKey).collect(Collectors.toSet());
        assertEquals(8, keys.size(), "idempotency keys must be unique");
        assertTrue(keys.contains("dsp-" + batch.getId() + "-001"));
        assertTrue(keys.contains("dsp-" + batch.getId() + "-008"));

        DispatchCommand first = batch.getCommands().get(0);
        assertEquals("line-mes-01", first.getDeviceId());
        assertEquals("holding:40001", first.getAddress());
        assertEquals("50", first.getValueText());
        assertEquals("UInt16", first.getDataType());
        assertEquals("holding:40011", batch.getCommands().get(3).getAddress());
        assertEquals("150", batch.getCommands().get(3).getValueText());
        DispatchCommand plc = batch.getCommands().get(4);
        assertEquals("PLC-01", plc.getDeviceId());
        assertEquals("holding:40021", plc.getAddress());
        assertEquals("666", plc.getValueText());

        assertEquals(1, batch.getEvents().size());
        assertEquals("CREATED", batch.getEvents().get(0).get("type"));
        verify(auditService).record(eq("DISPATCH_BATCH_CREATE"), eq("DISPATCH_BATCH"),
                eq(String.valueOf(batch.getId())), eq("SUCCESS"), any());
        verify(gateway, never()).send(any());
    }

    @Test
    void createBatchRejectsNonWhitelistedAddressesWithoutPersisting() {
        String scenario = """
                {"scenarioId":"s2","zones":[{"id":"z","lines":[{"id":"l","stations":[
                  {"id":"st_1","tags":["device:ROGUE-01"],"process":{"cycleTime":{"dist":"constant","value":1}}}
                ]}]}]}
                """;
        BizException ex = assertThrows(BizException.class, () -> service.createBatch(request(scenario, null)));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("Whitelist violation"));
        assertTrue(ex.getMessage().contains("ROGUE-01"));
        assertTrue(ex.getMessage().contains("holding:40001"));
        assertTrue(batches.isEmpty(), "no batch may be persisted on whitelist violation");
        assertTrue(commands.isEmpty(), "no command may be persisted on whitelist violation");
    }

    @Test
    void createBatchValidatesScenarioAndScenarioId() {
        CreateBatchRequest noScenario = new CreateBatchRequest();
        noScenario.setScenarioId("x");
        BizException ex1 = assertThrows(BizException.class, () -> service.createBatch(noScenario));
        assertEquals(400, ex1.getCode());

        CreateBatchRequest noId = request("""
                {"zones":[{"id":"z","lines":[{"id":"l","stations":[
                  {"id":"st_1","process":{"cycleTime":{"dist":"constant","value":1}}}
                ]}]}]}
                """, null);
        BizException ex2 = assertThrows(BizException.class, () -> service.createBatch(noId));
        assertTrue(ex2.getMessage().contains("scenarioId"));

        // request.scenarioId fills in a missing scenario.scenarioId
        DispatchBatch batch = service.createBatch(request("""
                {"zones":[{"id":"z","lines":[{"id":"l","stations":[
                  {"id":"st_1","tags":["device:PLC-01"],"process":{"cycleTime":{"dist":"constant","value":2}}}
                ]}]}]}
                """, "PLC-01-scenario"));
        assertEquals("PLC-01-scenario", batch.getScenarioId());
    }

    @Test
    void createBatchIncrementsVersionPerScenario() {
        lenient().when(batchMapper.selectCount(any())).thenReturn(2L);
        DispatchBatch batch = newBatch();
        assertEquals(3, batch.getVersion());
    }

    /* ==================== Dry-run / approve ==================== */

    @Test
    void dryRunValidatesWhitelistAndSetsDryRunWithoutContactingGateway() {
        DispatchBatch batch = newBatch();
        DispatchBatch result = service.dryRun(batch.getId());

        assertEquals(DispatchStatuses.DRY_RUN, result.getStatus());
        assertEquals(2, result.getEvents().size());
        Map<String, Object> event = result.getEvents().get(1);
        assertEquals("DRY_RUN", event.get("type"));
        @SuppressWarnings("unchecked")
        Map<String, Object> detail = (Map<String, Object>) event.get("detail");
        assertEquals(8, detail.get("validated"));
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> planned = (List<Map<String, Object>>) detail.get("planned");
        assertEquals(8, planned.size());
        assertEquals("holding:40001", planned.get(0).get("address"));
        assertEquals("50", planned.get(0).get("value"));
        verify(gateway, never()).send(any());

        // Re-running dry-run on a DRY_RUN batch is allowed and idempotent.
        DispatchBatch again = service.dryRun(batch.getId());
        assertEquals(DispatchStatuses.DRY_RUN, again.getStatus());
        assertEquals(3, again.getEvents().size());
    }

    @Test
    void dryRunRejectsWhenWhitelistWasDisabledAfterCreation() {
        DispatchBatch batch = newBatch();
        whitelist.forEach(entry -> entry.setEnabled(0));

        BizException ex = assertThrows(BizException.class, () -> service.dryRun(batch.getId()));
        assertEquals(400, ex.getCode());
        assertTrue(ex.getMessage().contains("Whitelist violation"));
        assertEquals(DispatchStatuses.DRAFT, batches.get(batch.getId()).getStatus());
    }

    @Test
    void approveRequiresApproverAndValidSourceStatus() {
        DispatchBatch batch = newBatch();
        BizException noApprover = assertThrows(BizException.class, () -> service.approve(batch.getId(), "  "));
        assertEquals(400, noApprover.getCode());
        assertTrue(noApprover.getMessage().contains("Approver"));

        DispatchBatch approved = service.approve(batch.getId(), "alice");
        assertEquals(DispatchStatuses.APPROVED, approved.getStatus());
        assertEquals("alice", approved.getApprovedBy());
        assertEquals("APPROVE", approved.getEvents().get(approved.getEvents().size() - 1).get("type"));

        BizException again = assertThrows(BizException.class, () -> service.approve(batch.getId(), "bob"));
        assertEquals(400, again.getCode());
        assertTrue(again.getMessage().contains("APPROVED"));
    }

    @Test
    void approveFromDryRunIsAllowed() {
        DispatchBatch batch = newBatch();
        service.dryRun(batch.getId());
        DispatchBatch approved = service.approve(batch.getId(), "bob");
        assertEquals(DispatchStatuses.APPROVED, approved.getStatus());
        assertEquals("bob", approved.getApprovedBy());
    }

    /* ==================== Dispatch ==================== */

    @Test
    void dispatchIsOnlyAllowedFromApproved() {
        DispatchBatch batch = newBatch();
        BizException fromDraft = assertThrows(BizException.class, () -> service.dispatch(batch.getId()));
        assertEquals(400, fromDraft.getCode());
        assertTrue(fromDraft.getMessage().contains("DRAFT"));

        service.dryRun(batch.getId());
        BizException fromDryRun = assertThrows(BizException.class, () -> service.dispatch(batch.getId()));
        assertEquals(400, fromDryRun.getCode());
        verify(gateway, never()).send(any());
    }

    @Test
    void dispatchMarksCompletedWhenAllCommandsAckedAndReadbackMatches() {
        DispatchBatch batch = approvedBatch();
        stubGatewaySuccessWithReadback();

        DispatchBatch result = service.dispatch(batch.getId());

        assertEquals(DispatchStatuses.COMPLETED, result.getStatus());
        assertEquals(8, result.getCommands().size());
        for (DispatchCommand command : result.getCommands()) {
            assertEquals(DispatchCommand.STATUS_ACKED, command.getStatus());
            assertNotNull(command.getSentAt());
            assertNotNull(command.getAckedAt());
            assertEquals(command.getValueText(), command.getReadbackValue());
            assertNull(command.getErrorMessage());
        }
        assertEquals(8, sentRequests.size());
        assertEquals(8, sentRequests.stream().map(DeviceCommandRequest::getIdempotencyKey).distinct().count());
        assertTrue(sentRequests.stream().allMatch(r -> Boolean.TRUE.equals(r.getReadBack())));
        assertEquals("50", sentRequests.get(0).getValue());
        assertEquals("holding:40001", sentRequests.get(0).getAddress());
        assertEquals("line-mes-01", sentRequests.get(0).getDeviceId());
        assertEquals("UInt16", sentRequests.get(0).getDataType());

        List<String> eventTypes = result.getEvents().stream().map(e -> (String) e.get("type")).collect(Collectors.toList());
        assertEquals(List.of("CREATED", "DRY_RUN", "APPROVE", "DISPATCH_START", "DISPATCH_COMPLETED"), eventTypes);
        verify(auditService).record(eq("DISPATCH_BATCH_DISPATCH"), eq("DISPATCH_BATCH"),
                eq(String.valueOf(batch.getId())), eq("SUCCESS"), any());
    }

    @Test
    void dispatchAcceptsAckedCommandWithoutReadbackValue() {
        DispatchBatch batch = approvedBatch();
        lenient().when(gateway.send(any(DeviceCommandRequest.class))).thenAnswer(inv -> {
            sentRequests.add(inv.getArgument(0));
            return DeviceCommandResult.builder().accepted(true).acked(true).value("x").readbackValue(null).build();
        });

        DispatchBatch result = service.dispatch(batch.getId());
        assertEquals(DispatchStatuses.COMPLETED, result.getStatus());
        assertTrue(result.getCommands().stream().allMatch(c -> c.getStatus().equals(DispatchCommand.STATUS_ACKED)
                && c.getReadbackValue() == null));
    }

    @Test
    void dispatchAcceptsNumericEquivalentReadback() {
        assertTrue(DispatchService.valuesMatch("50", "50.0"));
        assertTrue(DispatchService.valuesMatch("50.0", "50"));
        assertFalse(DispatchService.valuesMatch("50", "51"));
        assertFalse(DispatchService.valuesMatch("RUN", "STOP"));
        assertTrue(DispatchService.valuesMatch("run", "RUN"));
    }

    @Test
    void dispatchMarksBatchFailedOnPartialFailureAndReadbackMismatch() {
        DispatchBatch batch = approvedBatch();
        lenient().when(gateway.send(any(DeviceCommandRequest.class))).thenAnswer(inv -> {
            DeviceCommandRequest request = inv.getArgument(0);
            sentRequests.add(request);
            if ("holding:40002".equals(request.getAddress())) {
                return DeviceCommandResult.builder().accepted(false).acked(false).error("Illegal data address").build();
            }
            if ("holding:40003".equals(request.getAddress())) {
                return DeviceCommandResult.builder().accepted(true).acked(true)
                        .value(request.getValue()).readbackValue("999").build();
            }
            return DeviceCommandResult.builder().accepted(true).acked(true)
                    .value(request.getValue()).readbackValue(request.getValue()).build();
        });

        DispatchBatch result = service.dispatch(batch.getId());

        assertEquals(DispatchStatuses.FAILED, result.getStatus());
        Map<String, DispatchCommand> byAddress = result.getCommands().stream()
                .collect(Collectors.toMap(DispatchCommand::getAddress, c -> c));
        assertEquals(DispatchCommand.STATUS_ACKED, byAddress.get("holding:40001").getStatus());
        assertEquals(DispatchCommand.STATUS_FAILED, byAddress.get("holding:40002").getStatus());
        assertTrue(byAddress.get("holding:40002").getErrorMessage().contains("Illegal data address"));
        assertNull(byAddress.get("holding:40002").getAckedAt());
        assertEquals(DispatchCommand.STATUS_FAILED, byAddress.get("holding:40003").getStatus());
        assertEquals("999", byAddress.get("holding:40003").getReadbackValue());
        assertTrue(byAddress.get("holding:40003").getErrorMessage().contains("Readback mismatch"));
        assertEquals(DispatchCommand.STATUS_ACKED, byAddress.get("holding:40011").getStatus());
        assertEquals("DISPATCH_FAILED", result.getEvents().get(result.getEvents().size() - 1).get("type"));
        verify(auditService).record(eq("DISPATCH_BATCH_DISPATCH"), eq("DISPATCH_BATCH"),
                eq(String.valueOf(batch.getId())), eq("FAILURE"), any());
    }

    @Test
    void dispatchConvertsGatewayExceptionIntoFailedCommand() {
        DispatchBatch batch = approvedBatch();
        lenient().when(gateway.send(any(DeviceCommandRequest.class))).thenThrow(new RuntimeException("connection refused"));

        DispatchBatch result = service.dispatch(batch.getId());
        assertEquals(DispatchStatuses.FAILED, result.getStatus());
        assertTrue(result.getCommands().stream().allMatch(c -> c.getStatus().equals(DispatchCommand.STATUS_FAILED)
                && c.getErrorMessage().contains("connection refused")));
    }

    @Test
    void dispatchIsNotRepeatableAndResendsNoCommands() {
        DispatchBatch batch = approvedBatch();
        stubGatewaySuccessWithReadback();
        service.dispatch(batch.getId());
        int callsAfterFirst = sentRequests.size();

        BizException ex = assertThrows(BizException.class, () -> service.dispatch(batch.getId()));
        assertEquals(400, ex.getCode());
        assertEquals(callsAfterFirst, sentRequests.size(), "no additional gateway call on rejected re-dispatch");

        DispatchBatch failed = approvedBatch();
        lenient().when(gateway.send(any(DeviceCommandRequest.class))).thenReturn(DeviceCommandResult.failure("nope"));
        assertEquals(DispatchStatuses.FAILED, service.dispatch(failed.getId()).getStatus());
        assertThrows(BizException.class, () -> service.dispatch(failed.getId()));
    }

    /* ==================== Rollback ==================== */

    @Test
    void rollbackSendsPreviousOrDefaultValuesWithRollbackKeys() {
        DispatchBatch batch = approvedBatch();
        stubGatewaySuccessWithReadback();
        service.dispatch(batch.getId());
        DispatchCommand first = batch.getCommands().get(0);
        first.setPreviousValueText("120");
        sentRequests.clear();

        DispatchBatch result = service.rollback(batch.getId());

        assertEquals(DispatchStatuses.ROLLED_BACK, result.getStatus());
        assertTrue(result.getCommands().stream().allMatch(c -> DispatchCommand.STATUS_ROLLED_BACK.equals(c.getStatus())));
        assertEquals(8, sentRequests.size());
        assertTrue(sentRequests.stream().allMatch(r -> r.getIdempotencyKey().endsWith("-rb")));
        assertEquals("120", sentRequests.get(0).getValue(), "previous value is restored when captured");
        assertEquals(first.getIdempotencyKey() + "-rb", sentRequests.get(0).getIdempotencyKey());
        assertEquals("0", sentRequests.get(1).getValue(), "defaults to zero when no previous value exists");
        assertEquals("ROLLBACK", result.getEvents().get(result.getEvents().size() - 1).get("type"));
        verify(auditService).record(eq("DISPATCH_BATCH_ROLLBACK"), eq("DISPATCH_BATCH"),
                eq(String.valueOf(batch.getId())), eq("SUCCESS"), any());
    }

    @Test
    void rollbackFromFailedBatchOnlyRewritesAckedCommands() {
        DispatchBatch batch = approvedBatch();
        lenient().when(gateway.send(any(DeviceCommandRequest.class))).thenAnswer(inv -> {
            DeviceCommandRequest request = inv.getArgument(0);
            sentRequests.add(request);
            if ("holding:40021".equals(request.getAddress())) {
                return DeviceCommandResult.failure("timeout");
            }
            return DeviceCommandResult.builder().accepted(true).acked(true)
                    .value(request.getValue()).readbackValue(request.getValue()).build();
        });
        assertEquals(DispatchStatuses.FAILED, service.dispatch(batch.getId()).getStatus());
        sentRequests.clear();

        DispatchBatch result = service.rollback(batch.getId());

        assertEquals(DispatchStatuses.ROLLED_BACK, result.getStatus());
        assertEquals(7, sentRequests.size(), "only the 7 ACKED commands are written back");
        assertTrue(sentRequests.stream().allMatch(r -> r.getIdempotencyKey().endsWith("-rb")));
        assertTrue(result.getCommands().stream().allMatch(c -> DispatchCommand.STATUS_ROLLED_BACK.equals(c.getStatus())));
        DispatchCommand neverApplied = result.getCommands().stream()
                .filter(c -> "holding:40021".equals(c.getAddress())).findFirst().orElseThrow();
        assertTrue(neverApplied.getErrorMessage().contains("timeout"), "original failure message is preserved");
    }

    @Test
    void rollbackFailureKeepsBatchStatusAndRetryOnlyRewritesRemainingCommands() {
        DispatchBatch batch = approvedBatch();
        stubGatewaySuccessWithReadback();
        service.dispatch(batch.getId());
        sentRequests.clear();

        lenient().when(gateway.send(any(DeviceCommandRequest.class))).thenAnswer(inv -> {
            DeviceCommandRequest request = inv.getArgument(0);
            sentRequests.add(request);
            if ("holding:40001".equals(request.getAddress())) {
                return DeviceCommandResult.failure("device busy");
            }
            return DeviceCommandResult.builder().accepted(true).acked(true)
                    .value(request.getValue()).readbackValue(request.getValue()).build();
        });

        DispatchBatch partial = service.rollback(batch.getId());
        assertEquals(DispatchStatuses.COMPLETED, partial.getStatus(), "batch status is unchanged when rollback partially fails");
        DispatchCommand stuck = partial.getCommands().stream()
                .filter(c -> "holding:40001".equals(c.getAddress())).findFirst().orElseThrow();
        assertEquals(DispatchCommand.STATUS_ACKED, stuck.getStatus());
        assertTrue(stuck.getErrorMessage().contains("Rollback failed: device busy"));
        assertEquals("ROLLBACK_FAILED", partial.getEvents().get(partial.getEvents().size() - 1).get("type"));
        verify(auditService).record(eq("DISPATCH_BATCH_ROLLBACK"), eq("DISPATCH_BATCH"),
                eq(String.valueOf(batch.getId())), eq("FAILURE"), any());

        sentRequests.clear();
        stubGatewaySuccessWithReadback();
        DispatchBatch retried = service.rollback(batch.getId());
        assertEquals(DispatchStatuses.ROLLED_BACK, retried.getStatus());
        assertEquals(1, sentRequests.size(), "retry only rewrites the command that failed to roll back");
        assertEquals("holding:40001", sentRequests.get(0).getAddress());
        String firstKey = retried.getCommands().get(0).getIdempotencyKey() + "-rb";
        assertEquals(firstKey, sentRequests.get(0).getIdempotencyKey());
    }

    @Test
    void rollbackIsRejectedBeforeDispatchAndAfterRollback() {
        DispatchBatch batch = approvedBatch();
        BizException beforeDispatch = assertThrows(BizException.class, () -> service.rollback(batch.getId()));
        assertEquals(400, beforeDispatch.getCode());
        assertTrue(beforeDispatch.getMessage().contains("APPROVED"));

        stubGatewaySuccessWithReadback();
        service.dispatch(batch.getId());
        service.rollback(batch.getId());
        BizException terminal = assertThrows(BizException.class, () -> service.rollback(batch.getId()));
        assertEquals(400, terminal.getCode());
        assertTrue(terminal.getMessage().contains("ROLLED_BACK"));
    }

    /* ==================== Queries ==================== */

    @Test
    void getBatchReturnsCommandsAndEventsAndUnknownIdIs404() {
        DispatchBatch batch = newBatch();
        DispatchBatch detail = service.getBatch(batch.getId());
        assertEquals(8, detail.getCommands().size());
        assertEquals(1, detail.getEvents().size());

        BizException notFound = assertThrows(BizException.class, () -> service.getBatch(9999L));
        assertEquals(404, notFound.getCode());
    }

    @Test
    void listBatchesRejectsUnknownStatusFilter() {
        BizException ex = assertThrows(BizException.class, () -> service.listBatches("BOGUS"));
        assertEquals(400, ex.getCode());
        List<DispatchBatch> ok = service.listBatches("DRAFT");
        assertEquals(0, ok.size());
        newBatch();
        assertEquals(1, service.listBatches(null).size());
    }
}
