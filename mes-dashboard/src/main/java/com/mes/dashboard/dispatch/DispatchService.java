package com.mes.dashboard.dispatch;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mes.common.exception.BizException;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import com.mes.dashboard.entity.DispatchBatch;
import com.mes.dashboard.entity.DispatchCommand;
import com.mes.dashboard.entity.DispatchWhitelist;
import com.mes.dashboard.mapper.DispatchBatchMapper;
import com.mes.dashboard.mapper.DispatchCommandMapper;
import com.mes.dashboard.mapper.DispatchWhitelistMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Parameter dispatch batch lifecycle: create (DRAFT) → dry-run → approve → dispatch → rollback.
 *
 * <p>Safety rails: every generated command must be covered by an enabled whitelist entry
 * (checked on create and again on dry-run); dispatch is only allowed from APPROVED; each
 * command carries a deterministic unique idempotency key forwarded to the device gateway
 * (rollback reuses the same key with a {@code -rb} suffix); read-back values are verified
 * against the requested value when the gateway reports one; every transition is appended to
 * the batch event log, the application log and the shared audit log.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DispatchService {

    private static final String AUDIT_RESOURCE = "DISPATCH_BATCH";
    private static final String SYSTEM_ACTOR = "system";

    private final DispatchBatchMapper batchMapper;
    private final DispatchCommandMapper commandMapper;
    private final DispatchWhitelistMapper whitelistMapper;
    private final DeviceCommandClient deviceCommandClient;
    private final DispatchScenarioCommandGenerator generator;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    /* ==================== Create / query ==================== */

    public DispatchBatch createBatch(CreateBatchRequest request) {
        if (request == null) {
            throw new BizException(400, "Request body is required");
        }
        Map<String, Object> scenario = request.getScenario();
        if (scenario == null) {
            throw new BizException(400, "scenario document is required (Scenario v1 JSON)");
        }
        String scenarioId = firstText(request.getScenarioId(), text(scenario.get("scenarioId")));
        if (scenarioId == null) {
            throw new BizException(400, "scenarioId is required (request.scenarioId or scenario.scenarioId)");
        }

        List<DispatchCommandPlan> plans = generator.generate(scenario, scenarioId);

        List<String> violations = DispatchWhitelistMatcher.findViolations(plans, loadWhitelist());
        if (!violations.isEmpty()) {
            throw new BizException(400, "Whitelist violation: " + String.join("; ", violations));
        }

        Long existing = batchMapper.selectCount(new LambdaQueryWrapper<DispatchBatch>()
                .eq(DispatchBatch::getScenarioId, scenarioId));
        int version = (int) ((existing == null ? 0L : existing) + 1L);

        LocalDateTime now = LocalDateTime.now();
        String actor = currentActor();
        DispatchBatch batch = new DispatchBatch();
        batch.setScenarioId(scenarioId);
        batch.setScenarioJson(toJson(scenario));
        batch.setSnapshotId(trimToNull(request.getSnapshotId()));
        batch.setVersion(version);
        batch.setStatus(DispatchStatuses.DRAFT);
        batch.setCreatedBy(actor);
        batch.setNote(truncate(request.getNote(), 500));
        batch.setCreatedAt(now);
        batch.setUpdatedAt(now);
        List<Map<String, Object>> events = new ArrayList<>();
        Map<String, Object> createdDetail = new LinkedHashMap<>();
        createdDetail.put("commands", plans.size());
        createdDetail.put("version", version);
        events.add(event("CREATED", actor, createdDetail));
        batch.setEventsJson(toJson(events));
        batch.setEvents(events);
        batchMapper.insert(batch);
        if (batch.getId() == null) {
            throw new BizException(500, "Failed to persist dispatch batch");
        }

        List<DispatchCommand> commands = new ArrayList<>();
        int seq = 1;
        for (DispatchCommandPlan plan : plans) {
            DispatchCommand command = new DispatchCommand();
            command.setBatchId(batch.getId());
            command.setDeviceId(plan.deviceId());
            command.setAddress(plan.address());
            command.setDataType(plan.dataType());
            command.setValueText(plan.valueText());
            command.setPreviousValueText(null);
            command.setStatus(DispatchCommand.STATUS_PENDING);
            command.setIdempotencyKey("dsp-" + batch.getId() + "-" + String.format("%03d", seq));
            command.setCreatedAt(now);
            command.setUpdatedAt(now);
            commandMapper.insert(command);
            commands.add(command);
            seq++;
        }
        batch.setCommands(commands);
        log.info("Dispatch batch {} created: scenario={}, version={}, commands={}",
                batch.getId(), scenarioId, version, commands.size());
        audit("DISPATCH_BATCH_CREATE", batch.getId(), "SUCCESS", createdDetail);
        return batch;
    }

    public List<DispatchBatch> listBatches(String status) {
        String filter = null;
        LambdaQueryWrapper<DispatchBatch> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(status)) {
            filter = status.trim().toUpperCase(Locale.ROOT);
            if (!DispatchStatuses.ALL.contains(filter)) {
                throw new BizException(400, "Unknown dispatch status: " + status);
            }
            wrapper.eq(DispatchBatch::getStatus, filter);
        }
        wrapper.orderByDesc(DispatchBatch::getCreatedAt).orderByDesc(DispatchBatch::getId);
        List<DispatchBatch> batches = batchMapper.selectList(wrapper);
        if (batches == null) {
            return List.of();
        }
        List<DispatchBatch> result = new ArrayList<>();
        for (DispatchBatch batch : batches) {
            if (batch == null) {
                continue;
            }
            if (filter != null && !filter.equalsIgnoreCase(batch.getStatus())) {
                continue;
            }
            batch.setEvents(parseEvents(batch.getEventsJson()));
            result.add(batch);
        }
        result.sort(java.util.Comparator
                .comparing(DispatchBatch::getCreatedAt, java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder()))
                .thenComparing(DispatchBatch::getId, java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())));
        return result;
    }

    public DispatchBatch getBatch(Long id) {
        DispatchBatch batch = requireBatch(id);
        batch.setCommands(commandsOf(id));
        batch.setEvents(parseEvents(batch.getEventsJson()));
        return batch;
    }

    /* ==================== Transitions ==================== */

    public DispatchBatch dryRun(Long id) {
        DispatchBatch batch = requireBatch(id);
        DispatchStatuses.requireTransition(batch.getStatus(), DispatchStatuses.DRY_RUN, "dry-run");

        List<DispatchCommand> commands = commandsOf(id);
        if (commands.isEmpty()) {
            throw new BizException(400, "Dispatch batch has no commands");
        }
        List<String> violations = DispatchWhitelistMatcher.findCommandViolations(commands, loadWhitelist());
        if (!violations.isEmpty()) {
            throw new BizException(400, "Whitelist violation: " + String.join("; ", violations));
        }

        List<Map<String, Object>> planned = new ArrayList<>();
        for (DispatchCommand command : commands) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("deviceId", command.getDeviceId());
            item.put("address", command.getAddress());
            item.put("dataType", command.getDataType());
            item.put("value", command.getValueText());
            planned.add(item);
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("validated", commands.size());
        detail.put("planned", planned);

        LocalDateTime now = LocalDateTime.now();
        String actor = currentActor();
        batch.setStatus(DispatchStatuses.DRY_RUN);
        batch.setUpdatedAt(now);
        appendEvent(batch, "DRY_RUN", actor, detail);
        batchMapper.updateById(batch);
        log.info("Dispatch batch {} dry-run validated {} command(s)", id, commands.size());
        audit("DISPATCH_BATCH_DRY_RUN", id, "SUCCESS", detail);
        batch.setCommands(commands);
        return batch;
    }

    public DispatchBatch approve(Long id, String approvedByHeader) {
        DispatchBatch batch = requireBatch(id);
        String approver = firstText(approvedByHeader, UserContext.getUsername());
        if (approver == null) {
            throw new BizException(400, "Approver is required: send X-Approved-By header or authenticate");
        }
        DispatchStatuses.requireTransition(batch.getStatus(), DispatchStatuses.APPROVED, "approve");

        LocalDateTime now = LocalDateTime.now();
        batch.setStatus(DispatchStatuses.APPROVED);
        batch.setApprovedBy(truncate(approver, 100));
        batch.setUpdatedAt(now);
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("approvedBy", approver);
        appendEvent(batch, "APPROVE", approver, detail);
        batchMapper.updateById(batch);
        log.info("Dispatch batch {} approved by {}", id, approver);
        audit("DISPATCH_BATCH_APPROVE", id, "SUCCESS", detail);
        batch.setCommands(commandsOf(id));
        return batch;
    }

    public DispatchBatch dispatch(Long id) {
        DispatchBatch batch = requireBatch(id);
        DispatchStatuses.requireTransition(batch.getStatus(), DispatchStatuses.DISPATCHING, "dispatch");

        List<DispatchCommand> commands = commandsOf(id);
        if (commands.isEmpty()) {
            throw new BizException(400, "Dispatch batch has no commands");
        }

        String actor = currentActor();
        LocalDateTime startAt = LocalDateTime.now();
        batch.setStatus(DispatchStatuses.DISPATCHING);
        batch.setUpdatedAt(startAt);
        Map<String, Object> startDetail = new LinkedHashMap<>();
        startDetail.put("commands", commands.size());
        appendEvent(batch, "DISPATCH_START", actor, startDetail);
        batchMapper.updateById(batch);

        int acked = 0;
        int failed = 0;
        List<String> failures = new ArrayList<>();
        for (DispatchCommand command : commands) {
            if (DispatchCommand.STATUS_ACKED.equals(command.getStatus())) {
                acked++;
                continue;
            }
            LocalDateTime sentAt = LocalDateTime.now();
            command.setStatus(DispatchCommand.STATUS_SENT);
            command.setSentAt(sentAt);
            command.setUpdatedAt(sentAt);
            command.setErrorMessage(null);
            commandMapper.updateById(command);

            DeviceCommandRequest request = DeviceCommandRequest.builder()
                    .idempotencyKey(command.getIdempotencyKey())
                    .deviceId(command.getDeviceId())
                    .address(command.getAddress())
                    .dataType(command.getDataType())
                    .value(command.getValueText())
                    .readBack(true)
                    .build();
            DeviceCommandResult result = sendToGateway(request);
            LocalDateTime doneAt = LocalDateTime.now();
            command.setUpdatedAt(doneAt);

            if (result.isAcked()) {
                String readback = trimToNull(result.getReadbackValue());
                command.setReadbackValue(readback);
                if (readback != null && !valuesMatch(command.getValueText(), readback)) {
                    command.setStatus(DispatchCommand.STATUS_FAILED);
                    command.setErrorMessage(truncate(
                            "Readback mismatch: expected " + command.getValueText() + ", got " + readback, 500));
                    failed++;
                    failures.add(command.getDeviceId() + " " + command.getAddress());
                } else {
                    command.setStatus(DispatchCommand.STATUS_ACKED);
                    command.setAckedAt(doneAt);
                    command.setErrorMessage(null);
                    acked++;
                }
            } else {
                command.setStatus(DispatchCommand.STATUS_FAILED);
                command.setReadbackValue(trimToNull(result.getReadbackValue()));
                String error = trimToNull(result.getError());
                command.setErrorMessage(truncate(error == null ? "Device gateway rejected command" : error, 500));
                failed++;
                failures.add(command.getDeviceId() + " " + command.getAddress());
            }
            commandMapper.updateById(command);
        }

        LocalDateTime finishedAt = LocalDateTime.now();
        boolean completed = failed == 0 && acked == commands.size();
        batch.setStatus(completed ? DispatchStatuses.COMPLETED : DispatchStatuses.FAILED);
        batch.setUpdatedAt(finishedAt);
        Map<String, Object> resultDetail = new LinkedHashMap<>();
        resultDetail.put("total", commands.size());
        resultDetail.put("acked", acked);
        resultDetail.put("failed", failed);
        if (!failures.isEmpty()) {
            resultDetail.put("failedCommands", failures);
        }
        appendEvent(batch, completed ? "DISPATCH_COMPLETED" : "DISPATCH_FAILED", actor, resultDetail);
        batchMapper.updateById(batch);
        log.info("Dispatch batch {} finished: status={}, acked={}, failed={}",
                id, batch.getStatus(), acked, failed);
        audit("DISPATCH_BATCH_DISPATCH", id, completed ? "SUCCESS" : "FAILURE", resultDetail);
        batch.setCommands(commands);
        return batch;
    }

    public DispatchBatch rollback(Long id) {
        DispatchBatch batch = requireBatch(id);
        DispatchStatuses.requireTransition(batch.getStatus(), DispatchStatuses.ROLLED_BACK, "rollback");

        String actor = currentActor();
        List<DispatchCommand> commands = commandsOf(id);
        int rolledBack = 0;
        int skipped = 0;
        int failed = 0;
        List<String> failures = new ArrayList<>();

        for (DispatchCommand command : commands) {
            LocalDateTime now = LocalDateTime.now();
            String status = command.getStatus();
            if (DispatchCommand.STATUS_ACKED.equals(status)) {
                String rollbackValue = StringUtils.hasText(command.getPreviousValueText())
                        ? command.getPreviousValueText().trim()
                        : DispatchScenarioCommandGenerator.defaultValueFor(command.getDataType());
                DeviceCommandRequest request = DeviceCommandRequest.builder()
                        .idempotencyKey(command.getIdempotencyKey() + "-rb")
                        .deviceId(command.getDeviceId())
                        .address(command.getAddress())
                        .dataType(command.getDataType())
                        .value(rollbackValue)
                        .readBack(true)
                        .build();
                DeviceCommandResult result = sendToGateway(request);
                String readback = trimToNull(result.getReadbackValue());
                command.setUpdatedAt(now);
                if (result.isAcked() && (readback == null || valuesMatch(rollbackValue, readback))) {
                    command.setStatus(DispatchCommand.STATUS_ROLLED_BACK);
                    command.setReadbackValue(readback);
                    command.setAckedAt(now);
                    command.setErrorMessage(null);
                    rolledBack++;
                } else {
                    String error = trimToNull(result.getError());
                    if (error == null && result.isAcked() && readback != null) {
                        error = "Readback mismatch: expected " + rollbackValue + ", got " + readback;
                    }
                    command.setErrorMessage(truncate("Rollback failed: "
                            + (error == null ? "Device gateway rejected command" : error), 500));
                    failed++;
                    failures.add(command.getDeviceId() + " " + command.getAddress());
                }
                commandMapper.updateById(command);
            } else if (DispatchCommand.STATUS_ROLLED_BACK.equals(status)) {
                skipped++;
            } else {
                // PENDING / SENT / FAILED were never acknowledged as applied, so there is nothing to undo.
                command.setStatus(DispatchCommand.STATUS_ROLLED_BACK);
                command.setUpdatedAt(now);
                commandMapper.updateById(command);
                skipped++;
            }
        }

        LocalDateTime finishedAt = LocalDateTime.now();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("rolledBack", rolledBack);
        detail.put("skipped", skipped);
        detail.put("failed", failed);
        if (!failures.isEmpty()) {
            detail.put("failedCommands", failures);
        }
        batch.setUpdatedAt(finishedAt);
        boolean ok = failed == 0;
        if (ok) {
            batch.setStatus(DispatchStatuses.ROLLED_BACK);
            appendEvent(batch, "ROLLBACK", actor, detail);
        } else {
            appendEvent(batch, "ROLLBACK_FAILED", actor, detail);
        }
        batchMapper.updateById(batch);
        log.info("Dispatch batch {} rollback: rolledBack={}, skipped={}, failed={}", id, rolledBack, skipped, failed);
        audit("DISPATCH_BATCH_ROLLBACK", id, ok ? "SUCCESS" : "FAILURE", detail);
        batch.setCommands(commands);
        return batch;
    }

    /* ==================== Helpers ==================== */

    private DispatchBatch requireBatch(Long id) {
        if (id == null) {
            throw new BizException(400, "Batch id is required");
        }
        DispatchBatch batch = batchMapper.selectById(id);
        if (batch == null) {
            throw new BizException(404, "Dispatch batch not found: " + id);
        }
        return batch;
    }

    private List<DispatchCommand> commandsOf(Long batchId) {
        List<DispatchCommand> commands = commandMapper.selectList(new LambdaQueryWrapper<DispatchCommand>()
                .eq(DispatchCommand::getBatchId, batchId)
                .orderByAsc(DispatchCommand::getId));
        return commands == null ? new ArrayList<>() : new ArrayList<>(commands);
    }

    private List<DispatchWhitelist> loadWhitelist() {
        List<DispatchWhitelist> entries = whitelistMapper.selectList(null);
        return entries == null ? List.of() : entries;
    }

    private DeviceCommandResult sendToGateway(DeviceCommandRequest request) {
        try {
            DeviceCommandResult result = deviceCommandClient.send(request);
            return result == null ? DeviceCommandResult.failure("Device gateway returned no result") : result;
        } catch (Exception e) {
            log.warn("Device gateway client error for {} {}: {}", request.getDeviceId(), request.getAddress(), e.getMessage());
            return DeviceCommandResult.failure("Device gateway error: " + e.getMessage());
        }
    }

    /** Numeric-aware comparison used for read-back verification. */
    static boolean valuesMatch(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        String left = expected.trim();
        String right = actual.trim();
        if (left.equalsIgnoreCase(right)) {
            return true;
        }
        try {
            return new BigDecimal(left).compareTo(new BigDecimal(right)) == 0;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private void appendEvent(DispatchBatch batch, String type, String actor, Object detail) {
        List<Map<String, Object>> events = parseEvents(batch.getEventsJson());
        events.add(event(type, actor, detail));
        batch.setEventsJson(toJson(events));
        batch.setEvents(events);
    }

    private Map<String, Object> event(String type, String actor, Object detail) {
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("at", LocalDateTime.now().toString());
        event.put("type", type);
        event.put("actor", actor);
        event.put("detail", detail);
        return event;
    }

    private List<Map<String, Object>> parseEvents(String json) {
        if (!StringUtils.hasText(json)) {
            return new ArrayList<>();
        }
        try {
            List<Map<String, Object>> parsed = objectMapper.readValue(json, new TypeReference<>() {
            });
            return parsed == null ? new ArrayList<>() : new ArrayList<>(parsed);
        } catch (Exception e) {
            log.warn("Corrupt dispatch events JSON ignored: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new BizException(500, "Failed to serialize dispatch payload");
        }
    }

    private void audit(String action, Long batchId, String result, Map<String, ?> detail) {
        try {
            auditService.record(action, AUDIT_RESOURCE, batchId == null ? null : String.valueOf(batchId), result, detail);
        } catch (Exception e) {
            log.warn("Audit failed for {}: {}", action, e.getMessage());
        }
    }

    private static String currentActor() {
        String username = UserContext.getUsername();
        return StringUtils.hasText(username) ? username : SYSTEM_ACTOR;
    }

    private static String firstText(String first, String second) {
        String value = trimToNull(first);
        return value != null ? value : trimToNull(second);
    }

    private static String text(Object raw) {
        return raw instanceof String str ? trimToNull(str) : null;
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String truncate(String value, int max) {
        String trimmed = trimToNull(value);
        if (trimmed == null) {
            return null;
        }
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }
}
