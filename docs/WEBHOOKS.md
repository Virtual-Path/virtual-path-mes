**English** | [简体中文](WEBHOOKS.zh-CN.md)

# Webhooks and Transactional Outbox

Virtual Path MES publishes domain events to external systems through a transactional outbox and signed HTTP webhooks (`#103`).

## Event flow

1. Business services append an event to `sys_outbox_event` in the same database transaction (`OutboxService.publish`, canonical envelope matching `contracts/schemas/event-envelope.schema.json`).
2. `WebhookDeliveryService` fans the event out to every active subscription whose `event_types` contains `*` or the exact event type, creating one `sys_webhook_delivery` row per subscription.
3. The delivery worker POSTs the JSON envelope with HMAC headers, retries failed deliveries with exponential backoff (max 5 attempts by default) and marks exhausted deliveries `DEAD`.
4. Administrators can inspect delivery history and replay any delivery from **System -> Webhooks** (`/webhook`).

Domain events currently emitted include `workorder.created`, `workorder.issued`, `workorder.started`, `workorder.completed`, `workorder.closed` and `workorder.report_submitted`. `webhook.test` is used for the per-subscription test action.

## Subscription admin API

All endpoints require an administrator JWT (`ADMIN` + `user:manage`).

| Method | Path | Description |
| --- | --- | --- |
| GET | `/api/auth/webhook/subscriptions` | List subscriptions (secrets are never returned) |
| POST | `/api/auth/webhook/subscriptions` | Create subscription; `secret` returned once if auto-generated |
| PUT | `/api/auth/webhook/subscriptions/{id}` | Update URL, event types, active flag, secret or description |
| DELETE | `/api/auth/webhook/subscriptions/{id}` | Delete subscription (delivery history retained) |
| POST | `/api/auth/webhook/subscriptions/{id}/rotate-secret` | Rotate signing secret (new secret returned once) |
| POST | `/api/auth/webhook/subscriptions/{id}/test` | Queue a `webhook.test` event for this subscription |
| GET | `/api/auth/webhook/deliveries` | Page delivery history; filters `subscriptionId`, `status`, `eventType` |
| POST | `/api/auth/webhook/deliveries/{id}/replay` | Reset a delivery to `PENDING` for replay |

## Request format and signature verification

Headers sent with every delivery:

| Header | Example | Description |
| --- | --- | --- |
| `X-MES-Event-Id` | `6f0c...` | Event UUID; also present as `eventId` and `idempotencyKey` in the body |
| `X-MES-Event-Type` | `workorder.completed` | Event type |
| `X-MES-Delivery-Id` | `123` | Delivery row ID |
| `X-MES-Timestamp` | `1798012345` | Unix epoch seconds |
| `X-MES-Signature` | `sha256=...` | `sha256=hex(HMAC_SHA256(secret, timestamp + "." + rawBody))` |

Receiver checklist:

1. Read the raw request body bytes without re-serializing JSON.
2. Recompute `sha256=hex(HMAC_SHA256(secret, X-MES-Timestamp + "." + rawBody))` and compare in constant time.
3. Reject timestamps outside an acceptable window (for example 5 minutes) to prevent replay.
4. Deduplicate on `X-MES-Event-Id` / `idempotencyKey`; delivery is at-least-once.
5. Respond with any `2xx` status quickly; non-2xx triggers retry/backoff and eventually `DEAD`.

Example verifier (Python):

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

## Retry and retention behavior

- Delivery statuses: `PENDING`, `SUCCESS`, `FAILED` (retry scheduled), `DEAD` (exhausted attempts).
- Backoff starts at 20 seconds and doubles per attempt up to 300 seconds; `attempt / maxAttempts` is visible in the UI.
- `request_body` keeps the exact canonical envelope for audit/replay; payload contracts should be validated by receivers.
- Outbound delivery uses explicit 5s connect / 10s request timeouts; redirects are not followed. URLs should use HTTPS in production and receivers should protect against SSRF from internal addresses where appropriate.
- The outbox fan-out runs every 2 seconds and delivery polls every 3 seconds by default (`mes.webhook.dispatch-delay-ms`, `mes.webhook.delivery-delay-ms`).

## Operational notes

- Subscription secrets are stored for signing and are never returned by list APIs; use an existing secret manager/encrypted database volume in production and rotate on suspicion of exposure.
- Disable a subscription (`active=false`) to stop new fan-out; queued deliveries can still be replayed after re-enabling.
- Delivery history is bounded by database operations; archive or purge old rows as part of retention policy.
- All subscription changes, test enqueue and replay actions write audit entries (`webhook.subscription.*`, `webhook.delivery.replay`, `webhook.test.enqueue`).
