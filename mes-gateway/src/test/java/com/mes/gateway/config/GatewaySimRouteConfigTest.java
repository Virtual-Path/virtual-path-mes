package com.mes.gateway.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.yaml.snakeyaml.Yaml;

import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 配置回归测试：仿真服务（virtual-path-sim）网关路由与 OpenAPI 聚合配置。
 *
 * <p>路由把 `/api/sim/v1/**` 重写为 sim 原生的 `/api/v1/**`。YAML 中
 * `RewritePath=..., /api/$\{segment}` 的 `$\{` 转义是 Spring Cloud Gateway 文档要求的写法，
 * 用于躲过 Spring 属性占位符解析；网关过滤器随后会把 `$\{` 还原为 `${`。
 * 这里直接读取 YAML 并用同样的规则模拟重写，确保配置不会被误改。</p>
 */
class GatewaySimRouteConfigTest {

    private static final String REWRITE_PREFIX = "RewritePath=";

    private Map<String, Object> loadYaml(String resource) throws Exception {
        try (InputStream in = new ClassPathResource(resource).getInputStream()) {
            Object loaded = new Yaml().load(in);
            assertTrue(loaded instanceof Map, resource + " 顶层应为 mapping");
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) loaded;
            return map;
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> mapAt(Map<String, Object> root, String... path) {
        Object current = root;
        for (String key : path) {
            assertTrue(current instanceof Map, "缺少配置节点: " + key);
            current = ((Map<String, Object>) current).get(key);
        }
        assertNotNull(current, "配置节点为空: " + String.join(".", path));
        return (Map<String, Object>) current;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> routes(Map<String, Object> root) {
        Map<String, Object> gateway = mapAt(root, "spring", "cloud", "gateway");
        List<Map<String, Object>> routes = (List<Map<String, Object>>) gateway.get("routes");
        assertNotNull(routes, "spring.cloud.gateway.routes 缺失");
        return routes;
    }

    private Map<String, Object> route(Map<String, Object> root, String id) {
        return routes(root).stream()
                .filter(r -> id.equals(r.get("id")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("未找到网关路由: " + id));
    }

    @SuppressWarnings("unchecked")
    private void assertSimRoute(Map<String, Object> root, String expectedUri) {
        Map<String, Object> sim = route(root, "mes-sim");
        assertEquals(expectedUri, sim.get("uri"));
        assertEquals(List.of("Path=/api/sim/v1/**"), sim.get("predicates"));
        List<String> filters = (List<String>) sim.get("filters");
        assertNotNull(filters, "mes-sim 路由必须声明 filters");
        assertEquals(1, filters.size());
        assertEquals("RewritePath=/api/sim/(?<segment>.*), /api/$\\{segment}", filters.get(0),
                "YAML 中 $ 后必须写 \\{ 以躲过 Spring 属性占位符解析");
    }

    /** 按 Spring Cloud Gateway RewritePathGatewayFilterFactory 的规则解析并应用快捷配置。 */
    private String applyRewrite(String filter, String path) {
        assertTrue(filter.startsWith(REWRITE_PREFIX), "不是 RewritePath 过滤器: " + filter);
        String[] parts = filter.substring(REWRITE_PREFIX.length()).split(", ", 2);
        assertEquals(2, parts.length, "RewritePath 需要 regexp, replacement 两个参数");
        // SCG: String unescapedReplacement = config.getReplacement().replace("$\\", "$");
        String replacement = parts[1].replace("$\\", "$");
        Matcher matcher = Pattern.compile(parts[0]).matcher(path);
        assertTrue(matcher.matches(), "predicate 片段应能匹配重写正则: " + path);
        return matcher.replaceAll(replacement);
    }

    @Test
    void applicationYmlDefinesSimRouteRewritingToV1() throws Exception {
        Map<String, Object> root = loadYaml("application.yml");
        assertSimRoute(root, "${SIM_SERVICE_URI:http://localhost:8090}");

        @SuppressWarnings("unchecked")
        String filter = ((List<String>) route(root, "mes-sim").get("filters")).get(0);
        assertEquals("/api/v1/scenarios", applyRewrite(filter, "/api/sim/v1/scenarios"));
        assertEquals("/api/v1/scenarios/scn_1/validate",
                applyRewrite(filter, "/api/sim/v1/scenarios/scn_1/validate"));
        assertEquals("/api/v1/sim-runs", applyRewrite(filter, "/api/sim/v1/sim-runs"));
    }

    @Test
    void dockerProfileDefinesSimRouteWithContainerHost() throws Exception {
        Map<String, Object> root = loadYaml("application-docker.yml");
        assertSimRoute(root, "${SIM_SERVICE_URI:http://mes-sim:8090}");
    }

    @Test
    void existingRoutesArePreservedAlongsideSim() throws Exception {
        for (String resource : List.of("application.yml", "application-docker.yml")) {
            Map<String, Object> root = loadYaml(resource);
            List<String> ids = routes(root).stream().map(r -> String.valueOf(r.get("id"))).toList();
            assertTrue(ids.containsAll(List.of("mes-auth-login", "mes-auth-register", "mes-auth",
                    "mes-workorder", "mes-process", "mes-quality", "mes-dashboard", "mes-alarm",
                    "mes-ai", "mes-sim", "mes-dashboard-ws")), resource + " 路由不完整: " + ids);
            assertTrue(ids.indexOf("mes-auth-login") < ids.indexOf("mes-auth"), "登录限流路由必须排在通用认证路由之前");
            @SuppressWarnings("unchecked")
            List<String> aiFilters = (List<String>) route(root, "mes-ai").get("filters");
            assertEquals(List.of("StripPrefix=2"), aiFilters, "AI 服务仍应为 StripPrefix=2");
        }
    }

    @Test
    void rewritePathFilterFactoryIsOnClasspath() throws Exception {
        // 用项目实际依赖验证 RewritePath 快捷过滤器存在（Spring Cloud Gateway 4.1.x）
        assertNotNull(Class.forName("org.springframework.cloud.gateway.filter.factory.RewritePathGatewayFilterFactory"));
        assertNotNull(Class.forName("org.springframework.cloud.gateway.filter.factory.StripPrefixGatewayFilterFactory"));
        assertNotNull(Class.forName("org.springframework.cloud.gateway.handler.predicate.PathRoutePredicateFactory"));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> openApiService(Map<String, Object> root, String name) {
        Map<String, Object> openapi = mapAt(root, "mes", "openapi");
        List<Map<String, Object>> services = (List<Map<String, Object>>) openapi.get("services");
        assertNotNull(services, "mes.openapi.services 缺失");
        return services.stream()
                .filter(s -> name.equals(s.get("name")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("mes.openapi.services 缺少 " + name));
    }

    @Test
    void openApiAggregationDeclaresOptionalSimService() throws Exception {
        Map<String, Object> local = loadYaml("application.yml");
        Map<String, Object> simLocal = openApiService(local, "sim");
        assertEquals("${SIM_OPENAPI_URL:http://localhost:8090}", simLocal.get("url"));
        assertEquals("/v3/api-docs", simLocal.get("docsPath"));
        assertEquals("/api/sim", simLocal.get("pathPrefix"));
        assertEquals("/api", simLocal.get("stripPathPrefix"));

        Map<String, Object> docker = loadYaml("application-docker.yml");
        Map<String, Object> simDocker = openApiService(docker, "sim");
        assertEquals("${SIM_OPENAPI_URL:http://mes-sim:8090}", simDocker.get("url"));
        assertEquals("/api/sim", simDocker.get("pathPrefix"));
        assertEquals("/api", simDocker.get("stripPathPrefix"));
    }
}
