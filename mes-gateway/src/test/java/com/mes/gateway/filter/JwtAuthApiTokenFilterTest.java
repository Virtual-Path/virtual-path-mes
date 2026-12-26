package com.mes.gateway.filter;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JwtAuthApiTokenFilterTest {

    private static final String SECRET = "GatewayTestJwtSecret-AtLeast-32-Characters!";
    private static final String WHITELIST = "/api/auth/login,/actuator/health";
    private static final String WS_PATH = "/api/ws/**";
    private static final String API_TOKEN = "mes_pat_gateway_test_token_1234567890";

    private ApiTokenAuthenticator authenticator;
    private JwtAuthGlobalFilter filter;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        authenticator = mock(ApiTokenAuthenticator.class);
        ObjectProvider<TokenBlacklistChecker> blacklistProvider = mock(ObjectProvider.class);
        TokenBlacklistChecker blacklistChecker = mock(TokenBlacklistChecker.class);
        when(blacklistChecker.isTokenBlacklisted(anyString())).thenReturn(Mono.just(Boolean.FALSE));
        when(blacklistProvider.getIfAvailable()).thenReturn(blacklistChecker);

        filter = new JwtAuthGlobalFilter(SECRET, WHITELIST, WS_PATH, blacklistProvider, authenticator);
        filter.validateSecret();
    }

    private ServerWebExchange invoke(MockServerHttpRequest.BaseBuilder<?> builder) {
        MockServerWebExchange exchange = MockServerWebExchange.from(builder.build());
        AtomicReference<ServerWebExchange> downstream = new AtomicReference<>();
        filter.filter(exchange, ex -> {
            downstream.set(ex);
            return Mono.empty();
        }).block();
        return downstream.get();
    }

    @Test
    void validApiToken_isForwardedWithTokenIdentity() {
        when(authenticator.authenticate(API_TOKEN)).thenReturn(Mono.just(
                new ApiTokenAuthenticator.ApiTokenPrincipal("7", "erp-sync", "mes_pat_gateway", "42", 9999999999999L)));

        ServerWebExchange downstream = invoke(MockServerHttpRequest.get("http://gw/api/workorder/list")
                .header("Authorization", "Bearer " + API_TOKEN));

        assertNotNull(downstream);
        assertEquals("42", downstream.getRequest().getHeaders().getFirst("X-User-Id"));
        assertEquals("api-token:erp-sync", downstream.getRequest().getHeaders().getFirst("X-User-Name"));
        assertEquals("API_TOKEN", downstream.getRequest().getHeaders().getFirst("X-User-Role"));
        assertEquals("Bearer " + API_TOKEN, downstream.getRequest().getHeaders().getFirst("Authorization"));
    }

    @Test
    void apiToken_isDeniedOnAuthSelfServicePath() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.put("http://gw/api/auth/password")
                        .header("Authorization", "Bearer " + API_TOKEN).build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN, exchange.getResponse().getStatusCode());
        org.mockito.Mockito.verifyNoInteractions(authenticator);
    }

    @Test
    void invalidApiToken_isRejected() {
        when(authenticator.authenticate(API_TOKEN)).thenReturn(Mono.empty());
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/workorder/list")
                        .header("Authorization", "Bearer " + API_TOKEN).build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }

    @Test
    void apiTokenAuthenticatorFailure_failsClosed() {
        when(authenticator.authenticate(API_TOKEN)).thenReturn(Mono.error(new IllegalStateException("redis down")));
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("http://gw/api/workorder/list")
                        .header("Authorization", "Bearer " + API_TOKEN).build());
        filter.filter(exchange, ex -> Mono.empty()).block();
        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
    }
}
