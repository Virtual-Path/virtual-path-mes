package com.mes.workorder.controller;

import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.common.security.RequireRole;
import com.mes.workorder.dto.ShiftDTO;
import com.mes.workorder.dto.WorkCalendarDayDTO;
import com.mes.workorder.entity.Shift;
import com.mes.workorder.entity.WorkCalendarDay;
import com.mes.workorder.service.ShiftCalendarService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 排产班次与工作日历维护接口。
 */
@RestController
@RequestMapping("/workorder")
@RequiredArgsConstructor
@RequirePermission("basic:view")
@Tag(name = "班次与日历", description = "排产班次与工作日历维护")
public class ShiftCalendarController {

    private final ShiftCalendarService shiftCalendarService;

    @GetMapping("/shift/list")
    @Operation(summary = "班次列表")
    public Result<List<Shift>> listShifts() {
        return Result.ok(shiftCalendarService.listShifts());
    }

    @PostMapping("/shift")
    @Operation(summary = "创建班次")
    @RequireRole({"ADMIN", "MANAGER"})
    public Result<Shift> createShift(@Valid @RequestBody ShiftDTO dto) {
        return Result.ok(shiftCalendarService.createShift(dto));
    }

    @PutMapping("/shift/{id}")
    @Operation(summary = "更新班次")
    @RequireRole({"ADMIN", "MANAGER"})
    public Result<Shift> updateShift(@PathVariable Long id, @Valid @RequestBody ShiftDTO dto) {
        return Result.ok(shiftCalendarService.updateShift(id, dto));
    }

    @DeleteMapping("/shift/{id}")
    @Operation(summary = "删除班次")
    @RequireRole({"ADMIN", "MANAGER"})
    public Result<Void> deleteShift(@PathVariable Long id) {
        shiftCalendarService.deleteShift(id);
        return Result.ok();
    }

    @GetMapping("/calendar/list")
    @Operation(summary = "工作日历列表")
    public Result<List<WorkCalendarDay>> listCalendar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate) {
        return Result.ok(shiftCalendarService.listCalendar(startDate, endDate));
    }

    @PostMapping("/calendar")
    @Operation(summary = "创建工作日历记录")
    @RequireRole({"ADMIN", "MANAGER"})
    public Result<WorkCalendarDay> createCalendarDay(@Valid @RequestBody WorkCalendarDayDTO dto) {
        return Result.ok(shiftCalendarService.createCalendarDay(dto));
    }

    @PutMapping("/calendar/{id}")
    @Operation(summary = "更新工作日历记录")
    @RequireRole({"ADMIN", "MANAGER"})
    public Result<WorkCalendarDay> updateCalendarDay(@PathVariable Long id, @Valid @RequestBody WorkCalendarDayDTO dto) {
        return Result.ok(shiftCalendarService.updateCalendarDay(id, dto));
    }

    @DeleteMapping("/calendar/{id}")
    @Operation(summary = "删除工作日历记录")
    @RequireRole({"ADMIN", "MANAGER"})
    public Result<Void> deleteCalendarDay(@PathVariable Long id) {
        shiftCalendarService.deleteCalendarDay(id);
        return Result.ok();
    }
}
