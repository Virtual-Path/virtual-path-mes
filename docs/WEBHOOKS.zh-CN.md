[English](WEBHOOKS.md) | **简体中文**

# Webhook 与事务型 Outbox

Virtual Path MES 通过事务型 Outbox 与带签名的 HTTP Webhook 向外部系统推送领域事件（`#103`）。

## 事件流程

1. 业务服务在同一个数据库事务中向 `sys_outbox_event` 追加事件（`OutboxService.publish`，规范信封符合 `contracts/schemas/event-envelope.schema.json`）。
2. `WebhookDeliveryService` 将事件扇出到所有启用的订阅（`event_types` 包含 `*` 或精确事件类型），为每个订阅创建一条 `sys_webhook_delivery` 记录。
3. 投递 Worker 携带 HMAC 签名请求头 POST JSON 信封；失败按指数退避重试（默认最多 5 次），耗尽后标记为 `DEAD`。
4. 管理员可在 **系统管理 → Webhook 订阅**（`/webhook`）查看投递历史并重放任意投递。

当前发射的领域事件包括 `workorder.created`、`workorder.issued`、`workorder.started`、`workorder.completed`、`workorder.closed` 与 `workorder.report_submitted`；`webhook.test` 用于单个订阅的测试操作。

## 订阅管理 API

所有接口都需要管理员 JWT（`ADMIN` + `user:manage`）。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/auth/webhook/subscriptions` | 查询订阅列表（不返回密钥） |
| POST | `/api/auth/webhook/subscriptions` | 创建订阅；自动生成的 `secret` 仅返回一次 |
| PUT | `/api/auth/webhook/subscriptions/{id}` | 更新 URL、事件类型、启用状态、密钥或描述 |
| DELETE | `/api/auth/webhook/subscriptions/{id}` | 删除订阅（保留投递历史） |
| POST | `/api/auth/webhook/subscriptions/{id}/rotate-secret` | 轮换签名密钥（新密钥仅返回一次） |
| POST | `/api/auth/webhook/subscriptions/{id}/test` | 为该订阅排队一条 `webhook.test` 事件 |
| GET | `/api/auth/webhook/deliveries` | 分页查询投递历史，可按 `subscriptionId`、`status`、`eventType` 过滤 |
| POST | `/api/auth/webhook/deliveries/{id}/replay` | 将投递重置为 `PENDING` 以重放 |

## 请求格式与签名校验

每次投递携带的请求头：

| 请求头 | 示例 | 说明 |
| --- | --- | --- |
| `X-MES-Event-Id` | `6f0c...` | 事件 UUID，同时出现在请求体 `eventId` / `idempotencyKey` |
| `X-MES-Event-Type` | `workorder.completed` | 事件类型 |
| `X-MES-Delivery-Id` | `123` | 投递记录 ID |
| `X-MES-Timestamp` | `1798012345` | Unix 秒级时间戳 |
| `X-MES-Signature` | `sha256=...` | `sha256=hex(HMAC_SHA256(secret, timestamp + "." + rawBody))` |

接收端校验清单：

1. 直接读取原始请求体字节，不要重新序列化 JSON。
2. 重算 `sha256=hex(HMAC_SHA256(secret, X-MES-Timestamp + "." + rawBody))` 并做常量时间比较。
3. 拒绝超出时间窗口（例如 5 分钟）的时间戳，防止重放。
4. 使用 `X-MES-Event-Id` / `idempotencyKey` 做幂等去重；投递语义为至少一次。
5. 尽快返回任意 `2xx`；非 2xx 会触发退避重试并最终进入 `DEAD`。

Python 校验示例：

```python
import hashlib, hmac, time

def verify(secret: str, timestamp: str, raw_body: bytes, signature: str) -> bool:
    if abs(int(time.time()) - int(timestamp)) > 300:
        return False
    expected = "sha256=" + hmac.new(
        secret.encode(), timestamp.encode() + b"." + raw_body, hashlib.sha256
    ).hexdigest()
    return hmac.compare_digest(expected, signature)
```

## 重试与保留行为

- 投递状态：`PENDING`、`SUCCESS`、`FAILED`（等待重试）、`DEAD`（重试耗尽）。
- 退避从 20 秒开始按尝试次数指数增长，上限 300 秒；界面展示 `attempt / maxAttempts`。
- `request_body` 保存完整的规范信封用于审计 / 重放；接收方应按契约校验负载。
- 出站投递使用 5 秒连接 / 10 秒请求超时，不跟随重定向；生产环境应使用 HTTPS，并注意内部地址 SSRF 防护。
- Outbox 扇出默认每 2 秒执行、投递轮询每 3 秒执行（`mes.webhook.dispatch-delay-ms`、`mes.webhook.delivery-delay-ms`）。

## 运维说明

- 订阅密钥用于签名，需持久保存且不会在列表接口返回；生产环境建议配合密钥管理或加密数据库卷，并在怀疑泄露时轮换。
- 将订阅设为停用（`active=false`）可停止新的扇出；已排队的投递在重新启用后仍可重放。
- 投递历史需要纳入数据库保留策略，定期归档或清理旧记录。
- 所有订阅变更、测试排队与重放操作都会写入审计日志（`webhook.subscription.*`、`webhook.delivery.replay`、`webhook.test.enqueue`）。
