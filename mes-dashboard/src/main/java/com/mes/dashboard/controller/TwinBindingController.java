package com.mes.dashboard.controller;

import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.dashboard.dto.TwinBindingTestRequest;
import com.mes.dashboard.dto.TwinBindingTestResponse;
import com.mes.dashboard.dto.TwinPointBindingDTO;
import com.mes.dashboard.dto.TwinPointBindingVO;
import com.mes.dashboard.service.TwinPointBindingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

/**
 * M5: PLC / telemetry point → 3D twin model property bindings.
 *
 * <p>Gateway path: {@code /api/dashboard/twin/bindings} (gateway strips {@code /api}).</p>
 */
@Slf4j
@Tag(name = "数字孪生点位绑定", description = "PLC/遥测点位 → 3D 模型实例属性映射 CRUD 与试算")
@RestController
@RequestMapping("/dashboard/twin/bindings")
@RequiredArgsConstructor
@RequirePermission("planning:view")
public class TwinBindingController {

    private final TwinPointBindingService bindingService;

    @Operation(summary = "查询点位绑定列表（可按设备/模型实例过滤）")
    @GetMapping
    public Result<List<TwinPointBindingVO>> list(@RequestParam(required = false) String deviceId,
                                                 @RequestParam(required = false) String modelInstanceId) {
        return Result.ok(bindingService.list(deviceId, modelInstanceId));
    }

    @Operation(summary = "创建点位绑定")
    @PostMapping
    @RequirePermission("planning:edit")
    public Result<TwinPointBindingVO> create(@RequestBody TwinPointBindingDTO dto) {
        return Result.ok(bindingService.create(dto));
    }

    @Operation(summary = "更新点位绑定")
    @PutMapping("/{id}")
    @RequirePermission("planning:edit")
    public Result<TwinPointBindingVO> update(@PathVariable Long id, @RequestBody TwinPointBindingDTO dto) {
        return Result.ok(bindingService.update(id, dto));
    }

    @Operation(summary = "删除点位绑定")
    @DeleteMapping("/{id}")
    @RequirePermission("planning:edit")
    public Result<Void> delete(@PathVariable Long id) {
        bindingService.delete(id);
        return Result.ok();
    }

    @Operation(summary = "映射试算（dry-run）：样例原始值 → 映射输出")
    @PostMapping("/test")
    public Result<TwinBindingTestResponse> test(@RequestBody TwinBindingTestRequest request) {
        return Result.ok(bindingService.test(request));
    }
}
