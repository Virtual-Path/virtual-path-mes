package com.mes.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;

import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 登录限流配置回归测试：KeyResolver 构造与客户端 IP 解析。
 */
class RateLimitConfigTest {

    private final RateLimitConfig config = new RateLimitConfig();

    private String resolve(KeyResolver resolver, MockServerHttpRequest.BaseBuilder<?> builder) {
        ServerWebExchange exchange = MockServerWebExchange.from(builder.build());
        return resolver.resolve(exchange).block();
    }

    @Test
    void ipKeyResolverBeanIsConstructible() {
        KeyResolver resolver = config.ipKeyResolver(false);
        assertNotNull(resolver, "ipKeyResolver Bean 必须能被构造（application.yml 通过 #{@ipKeyResolver} 引用）");
    }

    @Test
    void usesRemoteAddressByDefault() {
        String key = resolve(config.ipKeyResolver(false),
                MockServerHttpRequest.get("http://gw/api/auth/login")
                        .remoteAddress(new InetSocketAddress("10.0.0.7", 54321))
                        .header("X-Forwarded-For", "1.2.3.4"));
        assertEquals("10.0.0.7", key);
    }

    @Test
    void ignoresForwardedForUnlessExplicitlyTrusted() {
        String key = resolve(config.ipKeyResolver(false),
                MockServerHttpRequest.get("http://gw/api/auth/login")
                        .remoteAddress(new InetSocketAddress("10.0.0.7", 1234))
                        .header("X-Forwarded-For", "1.2.3.4, 5.6.7.8"));
        assertEquals("10.0.0.7", key,
                "默认不采信 XFF，否则攻击者伪造该头即可绕过 IP 限流");
    }

    @Test
    void honoursForwardedForWhenTrusted() {
        String key = resolve(config.ipKeyResolver(true),
                MockServerHttpRequest.get("http://gw/api/auth/login")
                        .header("X-Forwarded-For", "1.2.3.4, 5.6.7.8"));
        assertEquals("1.2.3.4", key);
    }

    @Test
    void fallsBackToRealIpHeader() {
        String key = resolve(config.ipKeyResolver(true),
                MockServerHttpRequest.get("http://gw/api/auth/login")
                        .header("X-Real-IP", "9.9.9.9"));
        assertEquals("9.9.9.9", key);
    }

    @Test
    void unknownClientStillGetsAKey() {
        String key = resolve(config.ipKeyResolver(false),
                MockServerHttpRequest.get("http://gw/api/auth/login"));
        assertNotNull(key);
        assertTrue(key.length() > 0);
    }
}