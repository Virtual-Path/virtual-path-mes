package com.mes.auth.controller;

import com.mes.auth.dto.ApiTokenCreateDTO;
import com.mes.auth.dto.ApiTokenVO;
import com.mes.auth.service.ApiTokenService;
import com.mes.common.result.Result;
import com.mes.common.security.RequirePermission;
import com.mes.common.security.RequireRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Scoped API Token management (admin only).
 */
@RestController
@RequestMapping("/auth/api-token")
@RequiredArgsConstructor
@Tag(name = "API 令牌", description = "限定权限范围的 API 访问令牌管理（仅管理员）")
@RequireRole("ADMIN")
@RequirePermission("user:manage")
public class ApiTokenController {

    private final ApiTokenService apiTokenService;

    @GetMapping("/list")
    @Operation(summary = "获取 API 令牌列表")
    public Result<List<ApiTokenVO>> list() {
        return Result.ok(apiTokenService.list());
    }

    @PostMapping
    @Operation(summary = "创建 API 令牌（明文仅在创建响应中返回一次）")
    public Result<ApiTokenVO> create(@Valid @RequestBody ApiTokenCreateDTO dto) {
        return Result.ok(apiTokenService.create(dto));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "吊销 API 令牌")
    public Result<Void> revoke(@PathVariable Long id) {
        apiTokenService.revoke(id);
        return Result.ok();
    }
}
