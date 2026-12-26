[English](HA_DEPLOYMENT.md) | **简体中文**

# 高可用生产部署参考

本文描述 Virtual Path MES 在 Kubernetes 上的生产参考拓扑。Helm Chart 位于 [`deploy/helm/virtual-path-mes`](../deploy/helm/virtual-path-mes)，用于渲染无状态应用层；有状态基础设施建议由托管服务或 Kubernetes Operator 提供。

## 拓扑

| 层级 | 参考实现 | 说明 |
| --- | --- | --- |
| 入口 | Ingress Controller（nginx / 云负载均衡）并启用 TLS | `/` 转发到 `mes-frontend`，`/api`、`/ai` 转发到 `mes-gateway`；开启 WebSocket 升级 |
| 应用层 | `mes-gateway`（2+）、`mes-auth`（2+）、`mes-workorder`、`mes-process`、`mes-quality`、`mes-dashboard`、`mes-ai`（各 2+）、`mes-frontend`（2+） | 无状态多副本、滚动更新、就绪/存活探针、PDB 与可选 HPA |
| MySQL | 托管 MySQL 8.0 高可用（InnoDB Cluster / Group Replication） | 一主至少一从；每日全量备份 + binlog / PITR |
| Redis | 托管 Redis / Sentinel / Cluster | 保存 Token 黑名单、权限缓存、API 令牌缓存、限流、LLM 缓存与限流；开启 AOF 持久化 |
| Kafka | 托管 Kafka 3.x（3 Broker） | 主题 `mes-device-data`、`mes-alarm-event`；生产副本因子 >= 2 |
| InfluxDB | 托管 InfluxDB 2.x / 兼容集群端点 | 设备遥测时序数据；配置 Bucket 保留策略与备份 |
| EMQX | EMQX 5.x 三节点集群 | MQTT 设备接入；启用 TLS 与内置数据库/外部认证；1883 仅内网访问 |
| 设备网关 | 边缘站点部署 `mes-device-gateway` | 可部署在 Kubernetes 之外靠近设备；容忍广域网中断，通过 MQTT/Kafka 上报遥测 |
| 可观测性 | OpenTelemetry Collector -> Prometheus / Grafana / Loki | 仓库内 `infra/observability/` 提供 Compose Profile 示例管道与仪表盘 |

应用服务不保存本地状态，可水平扩展。会话吊销基于共享 Redis 与数据库 `token_version`，API 令牌在 Java / AI 服务中始终回查数据库。

## Helm 部署

```bash
# 推荐通过已有的 Secret 注入密钥
kubectl create secret generic mes-secrets --from-literal=JWT_SECRET='...' --from-literal=MYSQL_PASSWORD='...' ...

helm upgrade --install mes deploy/helm/virtual-path-mes \
  --namespace mes --create-namespace \
  --set existingSecret=mes-secrets \
  --set globalEnv.MYSQL_HOST=mysql-ha.default.svc.cluster.local \
  --set globalEnv.REDIS_HOST=redis-ha.default.svc.cluster.local \
  --set ingress.hosts[0].host=mes.example.com
```

关键 Values：

- `globalEnv`：共享的数据库 / Redis / Kafka / InfluxDB / MQTT 地址。
- `existingSecret` + `secretValues`：注入 `JWT_SECRET`、`MYSQL_PASSWORD`、`REDIS_PASSWORD`、`INFLUXDB_TOKEN`、MQTT 凭据与 `ZHIPU_API_KEY`；切勿把真实密钥提交到 `values.yaml`。
- `apps.<name>.replicas`：各服务副本数；无状态服务默认 2 副本。
- `autoscaling.enabled`、`podDisruptionBudget.enabled`：生产集群建议开启。
- `ingress`：TLS 终止；根据前端 nginx 镜像选择全部转发到 `mes-gateway` 或按 `/` 与 API 路径分别转发。

## 数据库迁移

空库执行 `sql/init.sql`；已有库按自然版本顺序执行 `sql/V*.sql`（全部脚本幂等）。在 Kubernetes 中，建议通过一次性 Job / init 容器对 MySQL 主库执行迁移后再滚动发布新副本；不要对生产数据执行 `sql/init.sql`。

## 可靠性实践

- 滚动发布使用 `maxUnavailable: 0` 与就绪探针；Chart 为多副本服务配置 PodDisruptionBudget。
- 应用层与数据存储跨可用区使用反亲和或拓扑分布约束。
- 固定镜像 Tag（禁止 `latest`）；Chart `image.tag` 默认跟随发布版本。
- 定期备份 MySQL（全量 + PITR）、Redis（RDB/AOF）、InfluxDB Bucket 与 EMQX 配置/ACL，并定期演练恢复。
- MQTT、Kafka、MySQL、Redis 仅走内网；只暴露必要的 Ingress TLS 入口。
- 配置 `JWT_SECRET`（>= 32 字节），轮换时配合计划内重新登录窗口。
- 将日志与审计记录集中收集；审计默认保留 180 天（`mes.audit.retention-days`），Webhook 投递受重试策略限制。

## 扩展说明

- `mes-gateway`、`mes-auth`、`mes-dashboard`、`mes-workorder`、`mes-ai` 可水平扩展；WebSocket 会话可由 Ingress 负载均衡。
- `WebhookDeliveryService` 提供至少一次扇出与有界重试；多副本部署时建议通过投递历史排查，并在接收端使用 `X-MES-Event-Id` 做幂等去重。
- AI 推理默认使用 CPU；大型工厂可扩展 `mes-ai` 副本或将 ONNX 推理迁移到专用节点。

## 可观测性

仓库提供可选的观测 Compose Profile（`infra/observability/`），包含 Prometheus、Grafana、OpenTelemetry Collector 与预置仪表盘。各服务通过 Actuator `/actuator/health` 提供 Kubernetes 探针；可设置 `MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,prometheus` 并通过内网抓取 `/actuator/prometheus`。禁止通过公网 Ingress 暴露 Actuator 端点。
