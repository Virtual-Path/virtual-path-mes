**English** | [简体中文](AI_OPERATIONS.zh-CN.md)

# AI Operations Guide

This guide covers the pluggable LLM providers, predictive maintenance, knowledge base management, runtime guardrails/metrics and evaluation harness (`#76`).

## Pluggable LLM providers

The AI service selects a provider from `config.yaml` (`llm.provider`) or the `LLM_PROVIDER` environment variable:

| Provider | Configuration | Notes |
| --- | --- | --- |
| `auto` (default) | `ZHIPU_API_KEY`, `OPENAI_BASE_URL` + `OPENAI_API_KEY`, or `OLLAMA_BASE_URL` | Picks the first configured provider |
| `zhipu` | `ZHIPU_API_KEY` + `llm.model` | Existing ZhipuAI SDK path |
| `openai` | `OPENAI_API_KEY`, `OPENAI_BASE_URL` (default OpenAI), `OPENAI_MODEL` | Any OpenAI-compatible chat/completions endpoint |
| `ollama` | `OLLAMA_BASE_URL` (default `http://localhost:11434/v1`), `OLLAMA_MODEL` | Local Ollama / vLLM compatible endpoint; API key optional |
| `mock` | none | Deterministic offline response for tests/evaluation |

Guardrails:
- `llm.max_input_chars` (default 4000) rejects oversized chat input (`guardrail: input_too_long`) and increments a guardrail metric.
- Existing per-user rate limiting (Redis or local fallback) remains active.
- AI write tools require a human confirmation token (HMAC-bound, single-use nonce) and emit `ai.write.request` / `ai.write.execute` audit events.

Check current provider availability via `GET /api/ai/api/v1/llm/info` (through gateway) or the **AI Runtime Metrics** tab on the Predictive Maintenance page.

## Anomaly detection and RUL

Endpoints (gateway path prefix `/api/ai` -> service paths):

| Method | Service path | Permission | Description |
| --- | --- | --- | --- |
| POST | `/api/v1/predictive/anomaly` | `device:view` | Robust MAD / z-score outlier detection; configurable `z_threshold` |
| POST | `/api/v1/predictive/rul` | `device:view` | Linear degradation projection to `failure_threshold` with `estimated_rul_hours` and risk level (`LOW/MEDIUM/HIGH/CRITICAL`) |

Thresholds in `config.yaml`:

```yaml
predictive:
  anomaly_z_threshold: 3.0
  min_points: 6
  rul_min_points: 5
  max_rul_hours: 8760
```

## Predictive maintenance workflow

1. Create a maintenance proposal from the **Predictive Maintenance** page (`/maintenance`) or `POST /api/workorder/maintenance-proposal` with device, title, severity and suggested action.
2. Approving a pending proposal (`POST /api/workorder/maintenance-proposal/{id}/approve`) automatically creates a maintenance work order (`wo_work_order`), links `work_order_id` on the proposal, and emits `workorder.created` outbox event.
3. Rejecting records the decision and remark; both actions are audited.
4. Operators can create proposals directly from an RUL result on the UI.

## Knowledge base management

The Knowledge Base page (`/knowledge-base`) lists built-in and custom documents, ingests new plain-text documents and deletes custom documents.

- `POST /api/v1/agent/kb/documents` splits long content into ~1200-character chunks on paragraph boundaries, stores chunks under `doc-custom-*`, persists them to `mes-ai-service/knowledge/custom.json` and rebuilds the TF-IDF index.
- `DELETE /api/v1/agent/kb/documents/{id}` removes custom chunks (built-in documents are protected).
- Ingestion/deletion emit audit events (`ai.kb.ingest`, `ai.kb.delete`).

## Runtime metrics and guardrails

- `GET /metrics` (internal scrape, no auth) exposes Prometheus text: `mes_ai_requests_total`, `mes_ai_llm_calls_total`, `mes_ai_llm_latency_seconds_sum`, `mes_ai_tokens_total`, `mes_ai_guardrail_rejections_total`.
- `GET /api/v1/metrics` returns the same data as JSON for the UI metrics tab.
- Java services/gateway metrics: `/actuator/prometheus` (see [OBSERVABILITY.md](OBSERVABILITY.md)).

## Evaluation harness

```bash
py mes-ai-service/evals/run_eval.py --provider reference
py mes-ai-service/evals/run_eval.py --provider mock
```

The harness measures tool-call accuracy, required keyword coverage and EN/ZH language adherence against the built-in dataset. The `reference` provider is deterministic and should pass 100%; use `mock`/`openai`/`ollama` for regression comparisons. Tests live in `mes-ai-service/tests/test_operations_features.py`.

## Operational recommendations

- Keep `LLM_PROVIDER=mock` only for development/evaluation; production requires an explicit provider and secret.
- Set `llm.max_daily_tokens` in production if you need a cost ceiling (documented for future extension; rate limit is enforced per minute today).
- Configure `ZHIPU_API_KEY` or provider credentials via environment variables or Docker secrets, never in git.
- Monitor guardrail rejection counters and LLM latency; alert on sustained growth.
