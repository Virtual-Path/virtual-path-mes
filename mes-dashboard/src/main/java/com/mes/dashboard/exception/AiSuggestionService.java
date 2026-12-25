package com.mes.dashboard.exception;

import com.mes.dashboard.entity.ExceptionCase;
import com.mes.dashboard.entity.ExceptionRule;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Produces the {@code aiSuggestion} attached to every exception case.
 *
 * <p>Tries the optional external AI client first and falls back to deterministic rule-based
 * text whenever the AI service is not configured, unreachable, slow or returns nothing.
 * The fallback depends only on the matched rule, the case fields and the facts map, so it is
 * stable for tests.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiSuggestionService {

    private static final int MAX_LENGTH = 2000;
    public static final String FALLBACK_RULE_NAME = "默认策略（未命中规则）";

    private final ExceptionAiClient aiClient;

    public String suggest(ExceptionCase draft, ExceptionRule rule, Map<String, Object> facts) {
        try {
            String external = aiClient.suggest(draft, facts == null ? Map.of() : facts);
            if (StringUtils.hasText(external)) {
                return truncate(external.trim());
            }
        } catch (Exception e) {
            log.warn("AI suggestion failed, using rule-based fallback: {}", e.getMessage());
        }
        return fallback(draft, rule, facts);
    }

    /** Deterministic rule-based suggestion text. */
    public String fallback(ExceptionCase draft, ExceptionRule rule, Map<String, Object> facts) {
        String ruleName = rule != null && StringUtils.hasText(rule.getName())
                ? rule.getName().trim() : FALLBACK_RULE_NAME;
        String level = draft.getLevel() == null ? ExceptionLevel.MANUAL.name() : draft.getLevel();
        String title = StringUtils.hasText(draft.getTitle()) ? draft.getTitle().trim() : "未命名异常";
        String deviceSuffix = StringUtils.hasText(draft.getDeviceId()) ? "（设备 " + draft.getDeviceId().trim() + "）" : "";
        StringBuilder text = new StringBuilder();
        switch (level) {
            case "AUTO_RESOLVE" -> text.append("规则「").append(ruleName).append("」判定为自动处置（AUTO_RESOLVE）：")
                    .append(title).append(deviceSuffix)
                    .append("。系统已自动闭环，无需人工介入；建议持续观察同源指标是否复发。");
            case "DEGRADE" -> text.append("规则「").append(ruleName).append("」判定为降级运行（DEGRADE）：")
                    .append(title).append(deviceSuffix)
                    .append("。已标记降级状态，建议降低生产节拍、加强点检并尽快排查异常源。");
            default -> text.append("规则「").append(ruleName).append("」判定需人工介入（MANUAL）：")
                    .append(title).append(deviceSuffix)
                    .append("。建议核对异常事实后人工处置，必要时升级处理。");
        }
        String summary = summarizeFacts(facts);
        if (!summary.isEmpty()) {
            text.append(" 关键事实：").append(summary);
        }
        return truncate(text.toString());
    }

    private static String summarizeFacts(Map<String, Object> facts) {
        if (facts == null || facts.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, Object> entry : new TreeMap<>(facts).entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            parts.add(entry.getKey() + "=" + entry.getValue());
            if (parts.size() >= 5) {
                break;
            }
        }
        return String.join(", ", parts);
    }

    private static String truncate(String value) {
        return value.length() <= MAX_LENGTH ? value : value.substring(0, MAX_LENGTH);
    }
}
