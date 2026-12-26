package com.mes.gateway.controller;

import com.mes.gateway.config.OpenApiProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 网关 OpenAPI 路径映射回归测试：带 RewritePath 的下游服务（sim）需要先去掉文档路径前缀再拼接。
 */
class OpenApiPathMappingTest {

    private OpenApiProperties.ServiceTarget target(String name, String prefix, String stripPrefix) {
        OpenApiProperties.ServiceTarget target = new OpenApiProperties.ServiceTarget();
        target.setName(name);
        target.setUrl("http://localhost:8090");
        target.setDocsPath("/v3/api-docs");
        target.setPathPrefix(prefix);
        target.setStripPathPrefix(stripPrefix);
        return target;
    }

    @Test
    void simPathsAreRewrittenFromApiV1ToApiSimV1() {
        OpenApiProperties.ServiceTarget sim = target("sim", "/api/sim", "/api");
        assertEquals("/api/sim/v1/scenarios", OpenApiController.gatewayPath(sim, "/api/v1/scenarios"));
        assertEquals("/api/sim/v1/sim-runs/{runId}",
                OpenApiController.gatewayPath(sim, "/api/v1/sim-runs/{runId}"));
    }

    @Test
    void servicesWithoutStripPrefixKeepExistingConcatenation() {
        OpenApiProperties.ServiceTarget ai = target("ai", "/api/ai", null);
        assertEquals("/api/ai/api/v1/llm/chat", OpenApiController.gatewayPath(ai, "/api/v1/llm/chat"));

        OpenApiProperties.ServiceTarget workorder = target("workorder", "/api", null);
        assertEquals("/api/workorder/page", OpenApiController.gatewayPath(workorder, "/workorder/page"));
    }

    @Test
    void stripPrefixOnlyAppliesWhenPathIsUnderIt() {
        OpenApiProperties.ServiceTarget sim = target("sim", "/api/sim", "/api");
        assertEquals("/api/sim/v2/other", OpenApiController.gatewayPath(sim, "/v2/other"));
    }

    @Test
    void prefixesAreNormalized() {
        OpenApiProperties.ServiceTarget sim = target("sim", "api/sim/", "/api/");
        assertEquals("/api/sim/v1/health", OpenApiController.gatewayPath(sim, "api/v1/health"));
    }
}
