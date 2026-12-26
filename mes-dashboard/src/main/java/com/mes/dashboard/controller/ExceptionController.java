package com.mes.dashboard.controller;

import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.dashboard.entity.ExceptionCase;
import com.mes.dashboard.entity.ExceptionRule;
import com.mes.dashboard.exception.CaseActionRequest;
import com.mes.dashboard.exception.EvaluateRequest;
import com.mes.dashboard.exception.ExceptionRuleService;
import com.mes.dashboard.exception.ExceptionService;
import com.mes.dashboard.exception.RuleRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Exception grading rules and cases (M6): rule CRUD, fact evaluation, case resolution/escalation
 * and degraded device inspection.
 */
@RestController
@RequestMapping("/dashboard")
@RequiredArgsConstructor
@Tag(name = "异常分级决策", description = "异常分级规则、自动处置/降级/人工介入、AI 诊断建议")
@RequirePermission("device:view")
public class ExceptionController {

    private final ExceptionRuleService ruleService;
    private final ExceptionService exceptionService;

    /* ==================== Rules ==================== */

    @GetMapping("/exception-rules")
    @Operation(summary = "List exception rules ordered by priority (desc)")
    public Result<List<ExceptionRule>> listRules() {
        return Result.ok(ruleService.list());
    }

    @GetMapping("/exception-rules/{id}")
    @Operation(summary = "Get an exception rule")
    public Result<ExceptionRule> getRule(@PathVariable Long id) {
        return Result.ok(ruleService.get(id));
    }

    @PostMapping("/exception-rules")
    @RequirePermission("device:control")
    @Operation(summary = "Create an exception rule")
    public Result<ExceptionRule> createRule(@RequestBody RuleRequest request) {
        return Result.ok(ruleService.create(request));
    }

    @PutMapping("/exception-rules/{id}")
    @RequirePermission("device:control")
    @Operation(summary = "Update an exception rule")
    public Result<ExceptionRule> updateRule(@PathVariable Long id, @RequestBody RuleRequest request) {
        return Result.ok(ruleService.update(id, request));
    }

    @DeleteMapping("/exception-rules/{id}")
    @RequirePermission("device:control")
    @Operation(summary = "Delete an exception rule")
    public Result<Void> deleteRule(@PathVariable Long id) {
        ruleService.delete(id);
        return Result.ok();
    }

    /* ==================== Cases ==================== */

    @PostMapping("/exceptions/evaluate")
    @RequirePermission("device:control")
    @Operation(summary = "Evaluate exception facts against rules and execute the graded action")
    public Result<ExceptionCase> evaluate(@RequestBody EvaluateRequest request) {
        return Result.ok(exceptionService.evaluate(request));
    }

    @GetMapping("/exceptions")
    @Operation(summary = "List exception cases (optional status / level filters)")
    public Result<List<ExceptionCase>> listCases(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String level) {
        return Result.ok(exceptionService.listCases(status, level));
    }

    @GetMapping("/exceptions/degraded")
    @Operation(summary = "List devices currently marked as degraded")
    public Result<List<Map<String, Object>>> listDegraded() {
        return Result.ok(exceptionService.listDegraded());
    }

    @GetMapping("/exceptions/{id}")
    @Operation(summary = "Get an exception case")
    public Result<ExceptionCase> getCase(@PathVariable Long id) {
        return Result.ok(exceptionService.getCase(id));
    }

    @PostMapping("/exceptions/{id}/resolve")
    @RequirePermission("device:control")
    @Operation(summary = "Resolve an OPEN / ESCALATED / DEGRADED exception case")
    public Result<ExceptionCase> resolve(@PathVariable Long id,
                                         @RequestBody(required = false) CaseActionRequest request) {
        return Result.ok(exceptionService.resolve(id, request));
    }

    @PostMapping("/exceptions/{id}/escalate")
    @RequirePermission("device:control")
    @Operation(summary = "Escalate an OPEN exception case to manual handling")
    public Result<ExceptionCase> escalate(@PathVariable Long id,
                                          @RequestBody(required = false) CaseActionRequest request) {
        return Result.ok(exceptionService.escalate(id, request));
    }
}
