package com.mes.gateway.filter;

import reactor.core.publisher.Mono;

/**
 * Validates scoped API tokens ({@code mes_pat_...}) at the gateway.
 */
public interface ApiTokenAuthenticator {

    Mono<ApiTokenPrincipal> authenticate(String rawToken);

    record ApiTokenPrincipal(String id, String name, String tokenPrefix, String ownerUserId, long expiresAt) {
    }
}
