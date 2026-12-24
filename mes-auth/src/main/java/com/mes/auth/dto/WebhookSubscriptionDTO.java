package com.mes.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

@Data
public class WebhookSubscriptionDTO {

    @NotBlank(message = "订阅名称不能为空")
    @Size(max = 100, message = "订阅名称不能超过100个字符")
    private String name;

    @NotBlank(message = "Webhook URL 不能为空")
    @Size(max = 500, message = "Webhook URL 不能超过500个字符")
    @Schema(description = "Target URL (http/https)", example = "https://example.com/mes/webhook")
    private String url;

    @Schema(description = "Subscribed event types; empty or [\"*\"] means all events",
            example = "[\"workorder.created\", \"workorder.status_changed\"]")
    private List<String> eventTypes;

    @Schema(description = "HMAC signing secret; generated automatically on create when omitted")
    @Size(max = 255, message = "密钥长度不能超过255个字符")
    private String secret;

    private Boolean active;

    @Size(max = 255, message = "描述不能超过255个字符")
    private String description;
}
