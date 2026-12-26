package com.mes.auth.controller;

import com.mes.auth.dto.WebhookSubscriptionDTO;
import com.mes.auth.dto.WebhookSubscriptionVO;
import com.mes.auth.service.WebhookDeliveryService;
import com.mes.auth.service.WebhookSubscriptionService;
import com.mes.common.entity.SysWebhookDelivery;
import com.mes.common.result.PageResult;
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
 * Webhook subscription and delivery management (admin only).
 */
@RestController
@RequestMapping("/auth/webhook")
@RequiredArgsConstructor
@Tag(name = "Webhook", description = "Webhook 订阅、投递历史与重放接口（仅管理员）")
@RequireRole("ADMIN")
@RequirePermission("user:manage")
public class WebhookController {

    private final WebhookSubscriptionService subscriptionService;
    private final WebhookDeliveryService deliveryService;

    @GetMapping("/subscriptions")
    @Operation(summary = "获取 Webhook 订阅列表")
    public Result<List<WebhookSubscriptionVO>> listSubscriptions() {
        return Result.ok(subscriptionService.list());
    }

    @PostMapping("/subscriptions")
    @Operation(summary = "创建 Webhook 订阅（密钥仅在创建时返回一次）")
    public Result<WebhookSubscriptionVO> createSubscription(@Valid @RequestBody WebhookSubscriptionDTO dto) {
        return Result.ok(subscriptionService.create(dto));
    }

    @PutMapping("/subscriptions/{id}")
    @Operation(summary = "更新 Webhook 订阅")
    public Result<WebhookSubscriptionVO> updateSubscription(@PathVariable Long id,
                                                            @Valid @RequestBody WebhookSubscriptionDTO dto) {
        return Result.ok(subscriptionService.update(id, dto));
    }

    @DeleteMapping("/subscriptions/{id}")
    @Operation(summary = "删除 Webhook 订阅")
    public Result<Void> deleteSubscription(@PathVariable Long id) {
        subscriptionService.delete(id);
        return Result.ok();
    }

    @PostMapping("/subscriptions/{id}/rotate-secret")
    @Operation(summary = "轮换 Webhook 签名密钥（新密钥仅返回一次）")
    public Result<WebhookSubscriptionVO> rotateSecret(@PathVariable Long id) {
        return Result.ok(subscriptionService.rotateSecret(id));
    }

    @PostMapping("/subscriptions/{id}/test")
    @Operation(summary = "发送一条测试事件到指定订阅")
    public Result<Long> testSubscription(@PathVariable Long id) {
        SysWebhookDelivery delivery = deliveryService.enqueueTest(id);
        return Result.ok(delivery.getId());
    }

    @GetMapping("/deliveries")
    @Operation(summary = "分页查询 Webhook 投递历史")
    public Result<PageResult<SysWebhookDelivery>> deliveries(
            @RequestParam(required = false) Long subscriptionId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String eventType,
            @RequestParam(defaultValue = "1") long current,
            @RequestParam(defaultValue = "20") long size) {
        return Result.ok(deliveryService.pageDeliveries(subscriptionId, status, eventType, current, size));
    }

    @PostMapping("/deliveries/{id}/replay")
    @Operation(summary = "重放一条 Webhook 投递")
    public Result<Void> replayDelivery(@PathVariable Long id) {
        deliveryService.replay(id);
        return Result.ok();
    }
}
