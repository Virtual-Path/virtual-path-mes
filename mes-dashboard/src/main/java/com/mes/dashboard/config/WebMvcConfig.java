package com.mes.dashboard.config;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.ArrayList;
import java.util.List;

/**
 * Web MVC配置 - 跨域白名单（与网关共用 CORS_ALLOWED_ORIGINS，禁止裸 "*"）。
 */
@Slf4j
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    @Value("${CORS_ALLOWED_ORIGINS:http://localhost:3000,http://localhost:5173}")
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
                log.error("CORS 配置中存在裸通配符 \"*\"，已忽略");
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
}

