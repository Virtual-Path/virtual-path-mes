[English](OBSERVABILITY.md) | **简体中文**

# 可观测性与指标

Virtual Path MES 在 Java 服务、Spring Cloud Gateway 与 Python AI 服务上暴露 Prometheus 指标，并支持可选的 OpenTelemetry 链路追踪。

## 指标端点

| 组件 | 端点 | 说明 |
| --- | --- | --- |
| Java 服务与网关 | `GET /actuator/prometheus` | Micrometer + Prometheus Registry（`http_server_requests_seconds`、`jvm_memory_used_bytes`、`process_cpu_usage` 等） |
| AI 服务 | `GET /metrics` | 轻量 Prometheus 输出：请求计数、LLM 延迟、Token 用量与护栏拒绝次数 |
| 所有 Java 服务 | `GET /actuator/health` | 存活 / 就绪探针（已加入白名单） |

`/actuator/prometheus` 默认加入安全白名单，便于 Prometheus 在内网抓取；`/actuator/metrics` 等其他 Actuator 端点仍受保护。禁止通过公网 Ingress 暴露 Actuator 端点。

## 本地观测栈

```bash
docker compose -f infra/observability/docker-compose.yml up -d
```

- Prometheus：http://localhost:9091（抓取宿主机 8081-8085/9090 的 Java 服务、8087 的 AI `/metrics` 以及 OpenTelemetry Collector）
- Grafana：http://localhost:3001（`admin` / `GRAFANA_ADMIN_PASSWORD`，本地默认 `admin`）
- OpenTelemetry OTLP gRPC/HTTP 接收端：`localhost:4317` / `localhost:4318`
- 预置仪表盘：**Virtual Path MES - Platform Overview**（服务存活、HTTP 请求速率、p95 延迟、JVM 堆内存、AI 请求/Token 速率、Webhook 出站 HTTP 客户端指标）

## OpenTelemetry 链路追踪

Java 服务已包含 `micrometer-tracing-bridge-otel` 与 `opentelemetry-exporter-otlp`，通过环境变量开启导出：

```bash
OTEL_SERVICE_NAME=mes-auth
OTEL_EXPORTER_OTLP_ENDPOINT=http://localhost:4317
MANAGEMENT_TRACING_SAMPLING_PROBABILITY=1.0
```

生产环境请设置合理采样率（例如 `0.1`）。Collector 配置（`infra/observability/otel-collector.yaml`）负责批量处理并将 OTLP 指标暴露给 Prometheus。

## 生产建议

- 仅在私有监控网络或 ServiceMonitor 中抓取指标，禁止将 Actuator 暴露到公网 Ingress。
- 使用 Grafana Provisioning 或现有 Grafana 导入 `infra/observability/grafana/dashboards/virtual-path-mes-overview.json`。
- 对 `up == 0`、5xx 比例、p95 延迟、JVM 堆压力、Webhook `DEAD` 投递数量与 AI 护栏拒绝次数设置告警。
- 指标与结构化 `AUDIT` 日志、审计日志查看器配合用于安全审计与排障。
