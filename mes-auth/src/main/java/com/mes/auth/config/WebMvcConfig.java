package com.mes.auth.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Web MVC 跨域配置。
 *
 * <p><b>修复</b>：此前是 {@code allowedOriginPatterns("*").allowCredentials(true)}，
 * 等于把任意来源的 Origin 原样反射回给携带凭证的请求，浏览器侧等价于「任意站点可带着用户 Cookie 调本服务」。
 * 现在改为<b>显式可信来源清单</b>，与网关共用同一个配置项 {@code CORS_ALLOWED_ORIGINS}。</p>
 *
 * <p>清单中：</p>
 * <ul>
 *     <li>不含通配符的项走 {@code allowedOrigins(...)}（精确匹配）；</li>
 *     <li>含通配符的项（如 {@code https://*.example.com}）走 {@code allowedOriginPatterns(...)}，
 *         否则精确白名单会把通配域名全部挡掉；</li>
 *     <li>裸 {@code *} 会被<b>拒绝</b>并输出 ERROR 日志——带凭证的跨域不允许任意来源。</li>
 * </ul>
 */
@Slf4j
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    /** 与 mes-gateway 的 CORS_ALLOWED_ORIGINS 使用同一份可信来源清单 */
    @Value("${cors.allowed-origins:http://localhost:3000,http://localhost:5173}")
    private String allowedOriginsConfig;

    private List<String> exactOrigins = List.of();
    private List<String> originPatterns = List.of();

    @PostConstruct
    void resolveOrigins() {
        List<String> exact = new ArrayList<>();
        List<String> patterns = new ArrayList<>();
        for (String raw : allowedOriginsConfig.split(",")) {
            String origin = raw.trim();
            if (!StringUtils.hasText(origin)) {
                continue;
            }
            if ("*".equals(origin)) {
                log.error("CORS 配置中存在裸通配符 \"*\"，已忽略：带凭证的跨域不允许任意来源，"
                        + "请在 CORS_ALLOWED_ORIGINS 中显式列出可信前端地址");
                continue;
            }
            if (origin.contains("*")) {
                patterns.add(origin);
            } else {
                exact.add(origin);
            }
        }
        this.exactOrigins = List.copyOf(exact);
        this.originPatterns = List.copyOf(patterns);
        log.info("CORS 可信来源已加载: exact={}, patterns={}", exactOrigins, originPatterns);
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        var registration = registry.addMapping("/**")
                .allowedMethods("*")
                .allowedHeaders("*")
                .allowCredentials(true)
                .maxAge(3600);
        if (!exactOrigins.isEmpty()) {
            registration.allowedOrigins(exactOrigins.toArray(new String[0]));
        }
        if (!originPatterns.isEmpty()) {
            registration.allowedOriginPatterns(originPatterns.toArray(new String[0]));
        }
    }

    /** 供测试与运维查看当前生效的可信来源 */
    public List<String> effectiveOrigins() {
        if (originPatterns.isEmpty()) {
            return exactOrigins;
        }
        String[] merged = new String[exactOrigins.size() + originPatterns.size()];
        int i = 0;
        for (String s : exactOrigins) {
            merged[i++] = s;
        }
        for (String s : originPatterns) {
            merged[i++] = s;
        }
        return Arrays.asList(merged);
    }
}