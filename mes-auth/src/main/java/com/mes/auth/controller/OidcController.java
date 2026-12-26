package com.mes.auth.controller;

import com.mes.auth.service.OidcAuthService;
import com.mes.common.exception.BizException;
import com.mes.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Public OIDC login endpoints: config, authorize redirect and callback.
 */
@Slf4j
@RestController
@RequestMapping("/auth/oidc")
@RequiredArgsConstructor
@Tag(name = "OIDC 登录", description = "OIDC 单点登录配置与回调")
public class OidcController {

    private final OidcAuthService oidcAuthService;

    @Value("${mes.oidc.frontend-callback-url:http://localhost:3000/oidc/callback}")
    private String frontendCallbackUrl;

    @GetMapping("/config")
    @Operation(summary = "获取 OIDC 登录公开配置")
    public Result<Map<String, Object>> config() {
        return Result.ok(oidcAuthService.publicConfig());
    }

    @GetMapping("/authorize")
    @Operation(summary = "跳转到 OIDC 提供方登录页")
    public void authorize(HttpServletResponse response) throws IOException {
        try {
            response.sendRedirect(oidcAuthService.buildAuthorizeUrl());
        } catch (BizException e) {
            redirectError(response, e.getMessage());
        }
    }

    @GetMapping("/callback")
    @Operation(summary = "OIDC 登录回调")
    public void callback(@RequestParam(required = false) String code,
                         @RequestParam(required = false) String state,
                         @RequestParam(required = false) String error,
                         @RequestParam(required = false) String error_description,
                         HttpServletResponse response) throws IOException {
        if (error != null) {
            redirectError(response, error_description != null ? error_description : error);
            return;
        }
        try {
            Map<String, Object> result = oidcAuthService.handleCallback(code, state);
            String token = String.valueOf(result.getOrDefault("token", ""));
            response.sendRedirect(frontendCallbackUrl + "#token=" + URLEncoder.encode(token, StandardCharsets.UTF_8));
        } catch (BizException e) {
            log.warn("OIDC callback failed: {}", e.getMessage());
            redirectError(response, e.getMessage());
        } catch (Exception e) {
            log.error("OIDC callback failed unexpectedly", e);
            redirectError(response, "OIDC 登录失败，请稍后重试");
        }
    }

    private void redirectError(HttpServletResponse response, String message) throws IOException {
        String encoded = URLEncoder.encode(message == null ? "OIDC 登录失败" : message, StandardCharsets.UTF_8);
        String base = frontendCallbackUrl == null ? "" : frontendCallbackUrl;
        response.sendRedirect(base + "#error=" + encoded);
    }
}
