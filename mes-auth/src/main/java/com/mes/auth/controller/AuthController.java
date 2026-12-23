package com.mes.auth.controller;

import com.mes.auth.dto.LoginDTO;
import com.mes.auth.dto.RegisterDTO;
import com.mes.auth.dto.UpdatePasswordDTO;
import com.mes.auth.dto.UpdateUserDTO;
import com.mes.auth.service.AuthService;
import com.mes.common.result.Result;
import com.mes.common.security.PermissionService;
import com.mes.common.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
@Tag(name = "认证管理", description = "登录、注册、Token管理接口")
public class AuthController {

    private final AuthService authService;
    private final PermissionService permissionService;

    /** 公开注册开关：默认关闭，避免任意访客自助注册进入系统；需要时通过 AUTH_REGISTRATION_ENABLED=true 显式开启 */
    @org.springframework.beans.factory.annotation.Value("${mes.security.registration.enabled:false}")
    private boolean registrationEnabled;

    @PostMapping("/login")
    @Operation(summary = "用户登录")
    public Result<Map<String, Object>> login(@Valid @RequestBody LoginDTO dto) {
        return authService.login(dto);
    }

    @PostMapping("/logout")
    @Operation(summary = "用户登出（Token加入黑名单立即失效）")
    public Result<Void> logout(HttpServletRequest request) {
        String token = resolveToken(request);
        authService.logout(token);
        return Result.ok();
    }

    @PostMapping("/register")
    @Operation(summary = "用户注册")
    public Result<Void> register(@Valid @RequestBody RegisterDTO dto) {
        if (!registrationEnabled) {
            throw new com.mes.common.exception.BizException(
                    com.mes.common.exception.ErrorCode.FORBIDDEN.getCode(),
                    "公开注册已关闭，请联系管理员创建账号");
        }
        // 用户名是否已占用不会体现在响应里，避免该接口被用于枚举系统内已有账号
        authService.register(dto);
        return Result.ok("注册成功", null);
    }

    @GetMapping("/info")
    @Operation(summary = "获取当前用户信息")
    public Result<Object> info(HttpServletRequest request) {
        String token = resolveToken(request);
        return Result.ok(authService.getUserInfoFromToken(token));
    }

    @PutMapping("/profile")
    @Operation(summary = "更新个人资料")
    public Result<Void> updateProfile(HttpServletRequest request,
                                     @Valid @RequestBody UpdateUserDTO dto) {
        String token = resolveToken(request);
        authService.updateUserProfile(token, dto);
        return Result.ok();
    }

    @PutMapping("/password")
    @Operation(summary = "修改密码")
    public Result<Void> changePassword(HttpServletRequest request,
                                       @Valid @RequestBody UpdatePasswordDTO dto) {
        String token = resolveToken(request);
        authService.changePassword(token, dto);
        return Result.ok();
    }

    @GetMapping("/settings")
    @Operation(summary = "获取用户设置")
    public Result<Map<String, Object>> getSettings(HttpServletRequest request) {
        String token = resolveToken(request);
        return Result.ok(authService.getSettings(token));
    }

    @PutMapping("/settings")
    @Operation(summary = "保存用户设置")
    public Result<Void> saveSettings(HttpServletRequest request,
                                     @RequestBody Map<String, Object> settings) {
        String token = resolveToken(request);
        authService.saveSettings(token, settings);
        return Result.ok();
    }

    @GetMapping("/user/permissions")
    @Operation(summary = "获取当前用户权限码列表")
    public Result<List<String>> userPermissions() {
        com.mes.common.security.CurrentUser current = UserContext.get();
        if (current != null && current.isApiToken()) {
            return Result.ok(new java.util.ArrayList<>(current.getScopes()));
        }
        return Result.ok(new java.util.ArrayList<>(
                permissionService.permissionsOf(UserContext.getUserId())));
    }

    private String resolveToken(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || authHeader.isEmpty()) {
            throw new com.mes.common.exception.BizException(401, "请先登录");
        }
        // 与 TokenAuthFilter 使用同一套大小写不敏感 + trim 的 Bearer 解析
        String token = com.mes.common.security.WebSocketTokenSupport.extractBearer(authHeader);
        if (token == null) {
            throw new com.mes.common.exception.BizException(401, "请先登录");
        }
        return token;
    }
}
