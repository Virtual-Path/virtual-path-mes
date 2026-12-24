**English** | [简体中文](HA_DEPLOYMENT.zh-CN.md)

# High-Availability Production Reference

This document describes the reference production topology for Virtual Path MES on Kubernetes. The Helm chart lives in [`deploy/helm/virtual-path-mes`](../deploy/helm/virtual-path-mes) and renders the stateless application tier; stateful infrastructure is expected to be provided by managed services or Kubernetes operators.

## Topology

| Layer | Reference implementation | Notes |
| --- | --- | --- |
| Edge | Ingress Controller (nginx / cloud LB) with TLS | Routes `/` to `mes-frontend` and `/api`, `/ai` to `mes-gateway`; WebSocket upgrade enabled |
| Application tier | `mes-gateway` (2+), `mes-auth` (2+), `mes-workorder`, `mes-process`, `mes-quality`, `mes-dashboard`, `mes-ai` (2+ each), `mes-frontend` (2+) | Stateless replicas with rolling updates, readiness/liveness probes, PodDisruptionBudget and optional HPA |
| MySQL | Managed MySQL 8.0 HA / InnoDB Cluster / Group Replication | Primary + at least one synchronous or asynchronous replica; daily full backup + binlog/PITR |
| Redis | Managed Redis / Sentinel / Cluster | Stores token blacklist, permission cache, API token cache, rate limits, LLM cache and LLM rate limits; enable AOF persistence |
| Kafka | Managed Kafka 3.x with 3 brokers | Topics `mes-device-data` and `mes-alarm-event`; replication factor >= 2 in production |
| InfluxDB | Managed InfluxDB 2.x / clustered-compatible endpoint | Device telemetry time-series; schedule bucket retention and backups |
| EMQX | EMQX 5.x cluster with 3 nodes | MQTT device ingress; TLS listener and built-in database / external auth; keep 1883 internal-only |
| Device gateway | `mes-device-gateway` on edge site(s) | Can run outside Kubernetes near devices; tolerates WAN interruption, sends telemetry via MQTT/Kafka |
| Observability | OpenTelemetry Collector -> Prometheus / Grafana / Loki | See `infra/observability/` in the repository (compose profile) for example pipeline and dashboards |

The application services hold no local state and can be scaled horizontally. Session revocation relies on shared Redis plus database `token_version`, and API token validation always verifies the database row in Java/AI services.

## Helm deployment

```bash
# Provide secrets via an existing Secret (recommended)
kubectl create secret generic mes-secrets --from-literal=JWT_SECRET='...' --from-literal=MYSQL_PASSWORD='...' ...

helm upgrade --install mes deploy/helm/virtual-path-mes \
  --namespace mes --create-namespace \
  --set existingSecret=mes-secrets \
  --set globalEnv.MYSQL_HOST=mysql-ha.default.svc.cluster.local \
  --set globalEnv.REDIS_HOST=redis-ha.default.svc.cluster.local \
  --set ingress.hosts[0].host=mes.example.com
```

Key values:

- `globalEnv`: shared database / Redis / Kafka / InfluxDB / MQTT endpoints.
- `existingSecret` + `secretValues`: inject `JWT_SECRET`, `MYSQL_PASSWORD`, `REDIS_PASSWORD`, `INFLUXDB_TOKEN`, MQTT credentials and `ZHIPU_API_KEY`; never commit real secrets in `values.yaml`.
- `apps.<name>.replicas`: per-service replica count; default 2 for stateless services.
- `autoscaling.enabled` and `podDisruptionBudget.enabled`: enabled for production clusters.
- `ingress`: TLS termination; routes everything to `mes-gateway` or split `/` to `mes-frontend` and API paths to `mes-gateway` depending on your frontend nginx image.

## Database migrations

Run `sql/init.sql` on an empty primary database, or apply `sql/V*.sql` in natural version order on existing databases (all scripts are idempotent). In Kubernetes, run migrations as a dedicated one-off Job/init container against the MySQL primary before rolling out new service replicas; avoid running `sql/init.sql` against production data.

## Reliability practices

- Roll deployments with `maxUnavailable: 0` and readiness probes; the chart enforces PodDisruptionBudgets for multi-replica services.
- Use anti-affinity or topology spread constraints across zones for the application tier and data stores.
- Pin image tags (never `latest`); the chart `image.tag` defaults to the release version.
- Back up MySQL (full + PITR), Redis (RDB/AOF snapshots), InfluxDB buckets and EMQX config/ACL; test restore procedures regularly.
- Keep MQTT, Kafka, MySQL and Redis on private networks; expose only ingress TLS endpoints.
- Configure `JWT_SECRET` (>= 32 bytes) and rotate it together with a planned re-login window.
- Export logs and audit records to centralized storage; audit retention defaults to 180 days (`mes.audit.retention-days`) and webhook deliveries are bounded by retry policies.

## Scaling notes

- Scale `mes-gateway`, `mes-auth`, `mes-dashboard`, `mes-workorder` and `mes-ai` horizontally; WebSocket sessions can be load-balanced by the ingress.
- `WebhookDeliveryService` provides at-least-once fan-out and bounded retries; in multi-replica deployments, inspect delivery history and deduplicate by `eventId` on the receiver using the `X-MES-Event-Id` header.
- AI inference runs on CPU by default; scale `mes-ai` replicas or move ONNX inference to dedicated nodes for larger plants.

## Observability

The repository includes an optional observability compose profile (`infra/observability/`) with Prometheus, Grafana, OpenTelemetry Collector and pre-provisioned dashboards. Each service exposes Actuator `/actuator/health` for Kubernetes probes; set `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,prometheus` and scrape `/actuator/prometheus` internally for metrics. Never expose Actuator endpoints through public ingress.
