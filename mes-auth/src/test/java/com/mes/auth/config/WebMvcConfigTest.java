package com.mes.auth.config;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link WebMvcConfig} 回归测试：可信来源白名单，裸通配符必须被拒绝。
 */
class WebMvcConfigTest {

    private WebMvcConfig config(String configured) {
        WebMvcConfig c = new WebMvcConfig();
        ReflectionTestUtils.setField(c, "allowedOriginsConfig", configured);
        c.resolveOrigins();
        return c;
    }

    @Test
    void defaultDevOriginsAreTrusted() {
        List<String> origins = config("http://localhost:3000,http://localhost:5173").effectiveOrigins();
        assertEquals(List.of("http://localhost:3000", "http://localhost:5173"), origins);
    }

    @Test
    void wildcardDomainIsAcceptedAsPattern() {
        List<String> origins =
                config("https://*.reality-blog.asia,https://virtual-path-mes.reality-blog.asia")
                        .effectiveOrigins();
        assertEquals(2, origins.size());
        assertTrue(origins.contains("https://*.reality-blog.asia"));
    }

    @Test
    void bareWildcardIsRejected() {
        // 关键回归点：allowedOriginPatterns("*") + allowCredentials(true) 等于任意来源可带凭证访问
        List<String> origins = config("*").effectiveOrigins();
        assertTrue(origins.isEmpty(), "裸通配符必须被拒绝");

        List<String> mixed = config("*,http://localhost:5173").effectiveOrigins();
        assertEquals(List.of("http://localhost:5173"), mixed);
        assertFalse(mixed.contains("*"));
    }

    @Test
    void blankEntriesAreIgnored() {
        assertEquals(List.of("http://localhost:3000"),
                config(" http://localhost:3000 , , ").effectiveOrigins());
    }
}