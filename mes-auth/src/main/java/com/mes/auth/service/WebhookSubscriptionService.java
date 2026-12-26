package com.mes.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mes.auth.dto.WebhookSubscriptionDTO;
import com.mes.auth.dto.WebhookSubscriptionVO;
import com.mes.common.entity.SysWebhookSubscription;
import com.mes.common.exception.BizException;
import com.mes.common.mapper.SysWebhookSubscriptionMapper;
import com.mes.common.security.UserContext;
import com.mes.common.service.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Webhook subscription lifecycle management.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookSubscriptionService {

    private static final Pattern EVENT_TYPE_PATTERN = Pattern.compile("^\\*$|^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_EVENT_TYPES = 50;

    private final SysWebhookSubscriptionMapper subscriptionMapper;
    private final AuditService auditService;

    public List<WebhookSubscriptionVO> list() {
        return subscriptionMapper.selectList(
                        new LambdaQueryWrapper<SysWebhookSubscription>()
                                .eq(SysWebhookSubscription::getDeleted, 0)
                                .orderByDesc(SysWebhookSubscription::getCreateTime))
                .stream().map(item -> toVO(item, null)).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public WebhookSubscriptionVO create(WebhookSubscriptionDTO dto) {
        if (dto == null) {
            throw new BizException(400, "订阅参数不能为空");
        }
        String name = normalizeName(dto.getName());
        String url = normalizeUrl(dto.getUrl());
        List<String> eventTypes = normalizeEventTypes(dto.getEventTypes());
        String secret = StringUtils.hasText(dto.getSecret()) ? validateSecret(dto.getSecret()) : generateSecret();

        SysWebhookSubscription entity = new SysWebhookSubscription();
        entity.setName(name);
        entity.setUrl(url);
        entity.setEventTypes(String.join(",", eventTypes));
        entity.setSecret(secret);
        entity.setActive(dto.getActive() == null || dto.getActive() ? 1 : 0);
        entity.setDescription(trimToNull(dto.getDescription()));
        entity.setCreateBy(UserContext.getUserId());
        entity.setDeleted(0);
        LocalDateTime now = LocalDateTime.now();
        entity.setCreateTime(now);
        entity.setUpdateTime(now);
        subscriptionMapper.insert(entity);

        auditService.record("webhook.subscription.create", "webhook_subscription", String.valueOf(entity.getId()),
                "SUCCESS", Map.of("name", name, "url", url, "eventTypes", String.join(",", eventTypes),
                        "active", String.valueOf(entity.getActive() == 1)));
        return toVO(entity, secret);
    }

    @Transactional(rollbackFor = Exception.class)
    public WebhookSubscriptionVO update(Long id, WebhookSubscriptionDTO dto) {
        if (dto == null) {
            throw new BizException(400, "订阅参数不能为空");
        }
        SysWebhookSubscription entity = requireSubscription(id);
        if (StringUtils.hasText(dto.getName())) {
            entity.setName(normalizeName(dto.getName()));
        }
        if (StringUtils.hasText(dto.getUrl())) {
            entity.setUrl(normalizeUrl(dto.getUrl()));
        }
        if (dto.getEventTypes() != null && !dto.getEventTypes().isEmpty()) {
            entity.setEventTypes(String.join(",", normalizeEventTypes(dto.getEventTypes())));
        }
        if (StringUtils.hasText(dto.getSecret())) {
            entity.setSecret(validateSecret(dto.getSecret()));
        }
        if (dto.getActive() != null) {
            entity.setActive(dto.getActive() ? 1 : 0);
        }
        if (dto.getDescription() != null) {
            entity.setDescription(trimToNull(dto.getDescription()));
        }
        entity.setUpdateTime(LocalDateTime.now());
        subscriptionMapper.updateById(entity);
        auditService.record("webhook.subscription.update", "webhook_subscription", String.valueOf(id), "SUCCESS",
                Map.of("name", entity.getName(), "active", String.valueOf(entity.getActive() == 1)));
        return toVO(entity, null);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        SysWebhookSubscription entity = requireSubscription(id);
        entity.setDeleted(1);
        entity.setActive(0);
        entity.setUpdateTime(LocalDateTime.now());
        subscriptionMapper.updateById(entity);
        auditService.record("webhook.subscription.delete", "webhook_subscription", String.valueOf(id), "SUCCESS",
                Map.of("name", entity.getName()));
    }

    @Transactional(rollbackFor = Exception.class)
    public WebhookSubscriptionVO rotateSecret(Long id) {
        SysWebhookSubscription entity = requireSubscription(id);
        String secret = generateSecret();
        entity.setSecret(secret);
        entity.setUpdateTime(LocalDateTime.now());
        subscriptionMapper.updateById(entity);
        auditService.record("webhook.subscription.rotate_secret", "webhook_subscription", String.valueOf(id),
                "SUCCESS", Map.of("name", entity.getName()));
        return toVO(entity, secret);
    }

    public SysWebhookSubscription requireSubscription(Long id) {
        SysWebhookSubscription entity = id == null ? null : subscriptionMapper.selectById(id);
        if (entity == null || (entity.getDeleted() != null && entity.getDeleted() != 0)) {
            throw new BizException(404, "Webhook 订阅不存在");
        }
        return entity;
    }

    public List<String> parseEventTypes(String csv) {
        if (!StringUtils.hasText(csv)) {
            return List.of("*");
        }
        List<String> result = new ArrayList<>();
        for (String part : csv.split(",")) {
            if (StringUtils.hasText(part)) {
                result.add(part.trim());
            }
        }
        return result.isEmpty() ? List.of("*") : result;
    }

    private List<String> normalizeEventTypes(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return List.of("*");
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String raw : requested) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String value = raw.trim().toLowerCase();
            if (!EVENT_TYPE_PATTERN.matcher(value).matches()) {
                throw new BizException(400, "无效的事件类型: " + raw);
            }
            unique.add(value);
        }
        if (unique.isEmpty()) {
            return List.of("*");
        }
        if (unique.size() > MAX_EVENT_TYPES) {
            throw new BizException(400, "事件类型最多选择 " + MAX_EVENT_TYPES + " 个");
        }
        return new ArrayList<>(unique);
    }

    private String normalizeName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty()) {
            throw new BizException(400, "订阅名称不能为空");
        }
        if (name.length() > 100) {
            throw new BizException(400, "订阅名称不能超过100个字符");
        }
        return name;
    }

    private String normalizeUrl(String raw) {
        String url = raw == null ? "" : raw.trim();
        if (url.isEmpty()) {
            throw new BizException(400, "Webhook URL 不能为空");
        }
        if (url.length() > 500) {
            throw new BizException(400, "Webhook URL 不能超过500个字符");
        }
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (!scheme.equals("http") && !scheme.equals("https")) {
                throw new BizException(400, "Webhook URL 仅支持 http/https");
            }
            if (uri.getHost() == null || uri.getHost().isBlank()) {
                throw new BizException(400, "Webhook URL 缺少主机名");
            }
        } catch (BizException e) {
            throw e;
        } catch (Exception e) {
            throw new BizException(400, "Webhook URL 格式无效");
        }
        return url;
    }

    private String validateSecret(String raw) {
        String secret = raw == null ? "" : raw.trim();
        if (secret.length() < 16) {
            throw new BizException(400, "Webhook 密钥长度不能少于16个字符");
        }
        if (secret.length() > 255) {
            throw new BizException(400, "Webhook 密钥长度不能超过255个字符");
        }
        return secret;
    }

    private String generateSecret() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return "whsec_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private WebhookSubscriptionVO toVO(SysWebhookSubscription entity, String secret) {
        WebhookSubscriptionVO vo = new WebhookSubscriptionVO();
        vo.setId(entity.getId());
        vo.setName(entity.getName());
        vo.setUrl(entity.getUrl());
        vo.setEventTypes(parseEventTypes(entity.getEventTypes()));
        vo.setActive(entity.getActive() != null && entity.getActive() == 1);
        vo.setDescription(entity.getDescription());
        vo.setSecretConfigured(StringUtils.hasText(entity.getSecret()));
        vo.setCreateBy(entity.getCreateBy());
        vo.setCreateTime(entity.getCreateTime());
        vo.setUpdateTime(entity.getUpdateTime());
        vo.setSecret(secret);
        return vo;
    }
}
