**English** | [简体中文](OBSERVABILITY.zh-CN.md)

# Observability and Metrics

Virtual Path MES exposes Prometheus metrics and optional OpenTelemetry tracing across the Java services, Spring Cloud Gateway and the Python AI service.

## Metrics endpoints

| Component | Endpoint | Notes |
| --- | --- | --- |
| Java services and gateway | `GET /actuator/prometheus` | Micrometer + Prometheus registry (`http_server_requests_seconds`, `jvm_memory_used_bytes`, `process_cpu_usage`, etc.) |
| AI service | `GET /metrics` | Lightweight Prometheus exposition for request counts, LLM latency, token usage and guardrail rejections |
| All Java services | `GET /actuator/health` | Liveness / readiness probe (already whitelisted) |

`/actuator/prometheus` is added to the default security whitelist so Prometheus can scrape services on the private network; `/actuator/metrics` and other actuator endpoints remain protected. Do not route actuator endpoints through public ingress.

## Local observability stack

```bash
docker compose -f infra/observability/docker-compose.yml up -d
```

- Prometheus: http://localhost:9091 (scrapes Java services on host ports 8081-8085/9090 and AI `/metrics` on 8087, plus the OpenTelemetry Collector)
- Grafana: http://localhost:3001 (`admin` / `GRAFANA_ADMIN_PASSWORD`, default `admin` for local only)
- OpenTelemetry OTLP gRPC/HTTP receivers: `localhost:4317` / `localhost:4318`
- Pre-provisioned dashboard: **Virtual Path MES - Platform Overview** (service up status, HTTP request rate, p95 latency, JVM heap, AI request/token rate, outbound webhook HTTP client metrics)

## OpenTelemetry tracing

The Java services include `micrometer-tracing-bridge-otel` and `opentelemetry-exporter-otlp`. Enable export with environment variables:

```bash
OTEL_SERVICE_NAME=mes-auth
OTEL_EXPORTER_OTLP_ENDPOINT=http://localhost:4317
MANAGEMENT_TRACING_SAMPLING_PROBABILITY=1.0
```

Sample an appropriate fraction in production (for example `0.1`). The collector config (`infra/observability/otel-collector.yaml`) batches spans/metrics and exposes OTLP metrics to Prometheus.

## Production guidance

- Scrape only from a private monitoring network or ServiceMonitor; keep actuator ports off public ingress.
- Use Grafana provisioning or your existing Grafana to import `infra/observability/grafana/dashboards/virtual-path-mes-overview.json`.
- Alert on `up == 0`, 5xx rate, p95 latency, JVM heap pressure, webhook `DEAD` delivery counts and AI guardrail rejections.
- Pair metrics with the structured `AUDIT` logs and the audit log viewer for security investigations.
