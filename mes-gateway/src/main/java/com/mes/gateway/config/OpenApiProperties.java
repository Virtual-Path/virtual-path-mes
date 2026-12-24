package com.mes.gateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Targets for unified gateway OpenAPI aggregation ({@code mes.openapi.services}).
 */
@Data
@ConfigurationProperties(prefix = "mes.openapi")
public class OpenApiProperties {

    private String title = "Virtual Path MES API";
    private String version = "1.0.0";
    private List<ServiceTarget> services = new ArrayList<>();

    @Data
    public static class ServiceTarget {
        private String name;
        private String url;
        private String docsPath = "/v3/api-docs";
        private String pathPrefix = "/api";
    }
}
