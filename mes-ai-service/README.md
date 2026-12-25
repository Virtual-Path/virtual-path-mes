**English** | [简体中文](README.zh-CN.md)

# MES AI Service

AI service module for the Virtual Path MES system, providing quality prediction, output prediction, equipment fault prediction, process parameter recommendation, anomaly detection, LLM-powered intelligent analysis and other AI capabilities.

## Features

### Prediction Module
- **Quality Prediction**: LightGBM binary classification model that predicts the product pass rate
- **Output Prediction**: XGBoost regression model that predicts future output trends
- **Equipment Fault Prediction**: Predicts equipment failure risk based on historical data analysis
- **Process Parameter Recommendation**: Recommends optimal process parameters based on product type
- **Anomaly Detection**: Detects sensor data anomalies in real time
- **ONNX Inference**: Supports loading ONNX-format models with high-performance inference

### LLM Module
- **Intelligent Chat**: Zhipu AI GLM-4 LLM support (1h result cache + 60 calls/minute rate limit)
- **AI Agent**: Intelligent Production Assistant — an autonomous agent with six complete capabilities:
  - **Task Understanding**: Rule + entity extraction intent recognition (device monitoring / health overview / alarm diagnosis / work orders / knowledge / analysis / inventory), automatically extracting key entities such as device codes
  - **Flow Orchestration**: Four-stage pipeline (task understanding → plan execution → knowledge augmentation → result delivery), with execution plan injection + tool deduplication to prevent duplicate calls
  - **Tool Calling**: 19 MES tools (device / work order / process / quality / material / knowledge base / digital twin / trends), with a unified executor featuring timeout protection, error normalization, and automatic knowledge-base fallback on failure
  - **Knowledge Augmentation**: TF-IDF Chinese retrieval (bigram term weighting + title re-ranking), built-in `knowledge/device_cnc_manual.json` manual document + custom document extensions via the `knowledge/` directory
  - **Multi-turn Interaction**: Conversation focus memory (Redis, 30 minutes); references such as "that device" automatically inherit the device code from the previous turn
  - **Result Delivery**: Structured report (summary / key conclusions / data tables / recommended actions / follow-up questions); automatically falls back to rules if LLM generation fails
- **Human Confirmation for Mutations**: `create_work_order` is never executed directly; `/api/v1/agent/run` returns `pending_confirmation` with HMAC tokens bound to the tool name and arguments, and execution only happens after the client explicitly resubmits `confirmed_actions`; `confirmed_tools` is deprecated
- **Conversation History**: Persisted in MySQL, multi-turn conversation record management
- **Analysis History**: MySQL persistence (`ai_analysis_history`) + Redis cache of the latest 50 entries, isolated per user/device, supports deletion
- **Production Analysis**: AI-powered analysis of production data
- **Root Cause Analysis**: AI-assisted fault root cause analysis
- **Energy Optimization**: Enterprise-grade multi-dimensional energy-saving plan (real telemetry + parameter / peak-shaving and valley-filling / standby / maintenance + financial calculation + roadmap)
- **SPC Statistical Process Control**: 8 Western Electric rules + full process capability + 5M1E recommendations
- **Capacity Prediction**: AI-predicted capacity trends

### Data Processing
- **Batch Prediction**: Supports batch prediction for multiple work orders

## Quick Start

### Environment Configuration

Create a `.env.local` file to configure sensitive information:

```bash
# Zhipu AI API Key (required; otherwise LLM features are unavailable)
ZHIPU_API_KEY=your-api-key-here

# JWT secret (required, must match the Java backend, >= 32 characters; used for authentication on all business endpoints)
JWT_SECRET=your-jwt-secret-at-least-32-chars-long-change-me
```

> **Authentication notes**: Except for `/api/v1/health`, all endpoints must carry `Authorization: Bearer <JWT>` (shared `JWT_SECRET` with the Java backend, HS256 verification, implemented in `src/security.py`); the logout blacklist shares Redis DB 0 with Java under `auth:blacklist:<sha256(token)>`. Agent tool calls automatically forward the user's token when calling backend APIs.

### Docker Deployment

**Option 1 (recommended): compose orchestration** (from the repository root, starts alongside the Java services):

```bash
# Environment variables: JWT_SECRET, MYSQL_PASSWORD, REDIS_PASSWORD are required; MYSQL_*, REDIS_* can be overridden as needed
docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod.yml up -d --build
```

**Option 2: standalone build** (you must inject environment variables yourself, otherwise MySQL/Redis cannot be reached):

```bash
docker build -t mes-ai-service .
docker run -p 127.0.0.1:8087:8087 \
  -e MYSQL_HOST=mysql -e MYSQL_USERNAME=root -e MYSQL_PASSWORD='<your-database-password>' \
  -e REDIS_HOST=redis -e REDIS_PASSWORD='<your-redis-password>' -e REDIS_DB=0 \
  -e JWT_SECRET='<random-string-at-least-32-chars>' -e ZHIPU_API_KEY='<your-zhipu-api-key>' \
  mes-ai-service
```

> Notes: The image uses the official PyPI source by default; builds in mainland China can use `--build-arg PIP_INDEX=https://pypi.tuna.tsinghua.edu.cn/simple`.
> Tables are created automatically inside the container (`CREATE TABLE IF NOT EXISTS`); no manual SQL import is required.
> Model files are located in `src/models/saved_models/`: ONNX is loaded first; the legacy Pickle fallback is disabled by default and can only be enabled explicitly with `AI_ALLOW_PICKLE_MODEL=true` (not recommended; Pickle files are no longer committed).
> **Scenario orchestrator in Docker**: the image build context is `./mes-ai-service`, so the Scenario v1 contract is not baked into the image. `docker-compose.prod.yml` mounts `./contracts/sim:/app/contracts/sim:ro` and sets `SIM_CONTRACTS_DIR=/app/contracts/sim` + `SIM_SERVICE_URL` (`http://mes-sim:8090` by default). For a standalone container, mount the same directory read-only and pass `-e SIM_CONTRACTS_DIR=/app/contracts/sim -e SIM_SERVICE_URL=http://<sim-host>:8090`.

### Local Development
```bash
cd mes-ai-service

# A virtual environment is recommended (Python 3.12; in mainland China add -i https://pypi.tuna.tsinghua.edu.cn/simple for faster installs)
py -3.12 -m venv .venv
.venv\Scripts\pip install -r requirements.txt

# Run (automatically loads JWT_SECRET / ZHIPU_API_KEY etc. from the .env in the project root)
.venv\Scripts\python -m src.main
```

## Authentication and Permissions

Except for `GET /api/v1/health`, every endpoint requires `Authorization: Bearer <JWT>` signed with the shared `JWT_SECRET`. The AI service validates the signature, expiry, issuer/audience (when configured), Redis logout blacklist (fail-closed when Redis is enabled but unavailable), live account status/deletion flag, `tokenVersion` (must match `sys_user.token_version`) and backend RBAC permission codes resolved from `sys_role_permission` / `sys_permission` (ADMIN bypasses permission checks).

| Permission | Endpoints |
|------------|-----------|
| `dashboard` | `/api/v1/agent/**` (including conversations and analysis history), `/api/v1/llm/chat`, `/api/v1/llm/analyze`, `/orchestrator/**` (AI scenario orchestrator) |
| `quality:view` | `/api/v1/predict/quality`, `/api/v1/predict/batch`, `/api/v1/analysis/root-cause/analyze` |
| `device:view` | `/api/v1/predict/device/fault`, `/api/v1/predict/anomaly`, `/api/v1/analysis/energy/optimize` |
| `process:view` | `/api/v1/predict/process/recommend`, `/api/v1/llm/recommend`, `/api/v1/analysis/spc/analyze` |
| `planning:view` | `/api/v1/analysis/capacity/predict` |
| `workorder:view` | `/api/v1/analysis/delivery/predict` |
| `basic:view` | `/api/v1/form-check/run` |
| Authentication only | `/api/v1/model/status`, `/api/v1/predict/model/info`, `/api/v1/llm/info`, optional `/docs` / `/openapi.json` when `AI_ENABLE_DOCS=true` |

- Energy optimization and SPC read device/process data through backend APIs with the caller's JWT instead of querying business tables directly, so backend RBAC applies.
- Error responses are sanitized; raw upstream or exception details are written to logs only.

## API Endpoints

### Prediction API

| Method | Path | Description |
|------|------|------|
| POST | `/api/v1/predict/quality` | Quality prediction |
| POST | `/api/v1/predict/batch` | Batch prediction |
| GET | `/api/v1/predict/model/info` | Model info |
| POST | `/api/v1/predict/device/fault` | Equipment fault prediction |
| POST | `/api/v1/predict/process/recommend` | Process parameter recommendation |
| POST | `/api/v1/predict/anomaly` | Anomaly detection |
| GET | `/api/v1/model/status` | Model status (authentication required) |

### LLM API

| Method | Path | Description |
|------|------|------|
| POST | `/api/v1/llm/chat` | Intelligent chat |
| POST | `/api/v1/llm/analyze` | Production data analysis |
| POST | `/api/v1/llm/recommend` | Process parameter recommendation |
| GET | `/api/v1/llm/info` | LLM provider / capability info |
| POST | `/api/v1/form-check/run` | Basic-data edit form validation (deterministic rules + optional LLM review; entities: `material`, `bom`, `bomItem`, `productionLine`, `workstation`, `inventoryInit`, `inventoryAdjust`) |

### Agent API

| Method | Path | Description |
|------|------|------|
| POST | `/api/v1/agent/run` | Agent execution (multi-tool orchestration) |
| GET | `/api/v1/agent/tools` | List of available tools |
| GET | `/api/v1/agent/kb/categories` | Knowledge base categories and document count |
| POST | `/api/v1/agent/kb/search` | Knowledge base search |
| POST | `/api/v1/agent/conversations` | Create conversation |
| GET | `/api/v1/agent/conversations` | List (user_id taken from JWT, not a query parameter) |
| GET | `/api/v1/agent/conversations/{id}` | Details (including messages; owner only; 404 for others) |
| POST | `/api/v1/agent/conversations/{id}/messages` | Save message (owner only) |
| DELETE | `/api/v1/agent/conversations/{id}` | Delete conversation (logical delete, owner only) |
| POST | `/api/v1/agent/analysis` | Save analysis history (returns record id; user_id taken from JWT) |
| GET | `/api/v1/agent/analysis` | Analysis history list (filtered by user_id / type / device_code) |
| DELETE | `/api/v1/agent/analysis/{id}` | Delete analysis history (hard delete, verifies user_id) |

> **Mutating tools require explicit confirmation**: For tools such as `create_work_order`, `POST /api/v1/agent/run` returns `pending_confirmation` entries with confirmation tokens. Each token is HMAC-bound to the caller user, tool name, arguments and expiry (default 300 seconds, `AI_CONFIRM_TTL_SECONDS`) and is single-use (nonce consumed in Redis or an in-process bounded fallback when Redis is unavailable) to prevent replay. Resubmit `confirmed_actions` (with the token and arguments) after the user approves; `confirmed_tools` is accepted for compatibility but deprecated and cannot bypass token validation.

### Intelligent Analysis API

> Capacity prediction / root cause analysis / delivery prediction rely on **real historical data**. When no historical series is provided,
> `data.data_source` in the response is `unavailable` with `unavailable_reason`, and the
> service **will not** return any synthetic values.
> SPC returns HTTP 422 when there are fewer than 5 data points.

| Method | Path | Description |
|------|------|------|
| POST | `/api/v1/analysis/energy/optimize` | Energy optimization (enterprise-grade multi-dimensional strategy) |
| POST | `/api/v1/analysis/spc/analyze` | SPC statistical process control analysis |
| POST | `/api/v1/analysis/capacity/predict` | Capacity prediction (optional `historical_outputs`) |
| POST | `/api/v1/analysis/root-cause/analyze` | Quality root cause analysis (optional `parameters`) |
| POST | `/api/v1/analysis/delivery/predict` | Delivery prediction (optional `historical_lead_times`) |

> **OpenAPI docs**: Swagger UI (`/docs`), ReDoc (`/redoc`) and `/openapi.json` are disabled by default; set `AI_ENABLE_DOCS=true` to enable them behind JWT authentication. Routes include request/response examples.

### Health Check

| Method | Path | Description |
|------|------|------|
| GET | `/api/v1/health` | Health check (no authentication required) |

## Request Examples

> Except for the health check, all requests must carry `Authorization: Bearer <token>` (obtained from the login endpoint, e.g. `POST /api/auth/login`).

### Quality Prediction
```bash
curl -X POST http://localhost:8087/api/v1/predict/quality \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <token>" \
  -d '{
    "work_order_id": 12345,
    "product_name": "Product A",
    "device_code": "DEV001",
    "temperature": 80.0,
    "speed": 50.0,
    "pressure": 10.0,
    "raw_material": "PET"
  }'
```

### Equipment Fault Prediction
```bash
curl -X POST http://localhost:8087/api/v1/predict/device/fault \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <token>" \
  -d '{
    "device_code": "DEV001",
    "history_data": [
      {"temperature": 80, "speed": 50},
      {"temperature": 82, "speed": 52},
      {"temperature": 85, "speed": 55}
    ],
    "hours_ahead": 24
  }'
```

### Intelligent Chat
```bash
curl -X POST http://localhost:8087/api/v1/llm/chat \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <token>" \
  -d '{
    "message": "Analyze this morning's production status",
    "context": {"date": "2026-05-05"}
  }'
```

### Production Data Analysis
```bash
curl -X POST http://localhost:8087/api/v1/llm/analyze \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <token>" \
  -d '{
    "data_type": "quality",
    "time_range": "24h"
  }'
```

## Configuration

The `config.yaml` configuration file provides defaults such as model paths, MySQL/Redis connections, and LLM parameters; `server.port/host` can be overridden with the environment variables `AI_PORT`/`AI_HOST`, and database connections can be overridden with `MYSQL_HOST`/`MYSQL_PORT`/`MYSQL_USERNAME`/`MYSQL_PASSWORD`/`MYSQL_DATABASE`.

```yaml
server:
  host: "127.0.0.1"        # Loopback by default; container image sets AI_HOST=0.0.0.0
  port: 8087

model:
  quality:
    onnx_path: "src/models/saved_models/quality_predict.onnx"    # Pickle fallback disabled unless AI_ALLOW_PICKLE_MODEL=true
    version: "1.0.0"
  production:
    onnx_path: "src/models/saved_models/output_predict.onnx"
    version: "1.0.0"

# LLM configuration (the key is read only from the ZHIPU_API_KEY environment variable; the placeholder here has no effect)
llm:
  api_key: ""
  model: "glm-4-flash"
  rate_limit: 60          # LLM call rate limit (calls/minute); returns a "service busy" error when exceeded

database:
  host: "localhost"       # Overridable with MYSQL_HOST / MYSQL_PORT / MYSQL_USERNAME / MYSQL_PASSWORD
  port: 3306
  username: "root"
  password: ""            # Do not write a password here; injected via the MYSQL_PASSWORD environment variable (fail fast if missing)
  database: "mes_db"

redis:
  host: "localhost"       # Overridable with REDIS_HOST / REDIS_PORT / REDIS_PASSWORD
  port: 6379
  db: 0

feature:
  sliding_window_size: 60
  aggregation_interval: 10
```

### Environment Variables

| Variable | Required | Default | Purpose |
|----------|:---:|---------|---------|
| `JWT_SECRET` | Yes | - | Shared with the Java backend (≥ 32 characters) |
| `MYSQL_PASSWORD` | Yes | - | MySQL password for conversation/analysis history and live account/permission checks (never stored in `config.yaml`) |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_USERNAME` / `MYSQL_DATABASE` | No | `localhost` / `3306` / `root` / `mes_db` | MySQL connection overrides |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` / `REDIS_DB` | No | `localhost` / `6379` / empty / `0` | Shared logout blacklist, caches, LLM rate limit, confirmation replay protection |
| `AI_HOST` / `AI_PORT` | No | `127.0.0.1` / `8087` | Listen overrides; the Docker image and production compose explicitly set `AI_HOST=0.0.0.0` inside the container |
| `AI_CONFIRM_TTL_SECONDS` | No | `300` | Mutating-tool confirmation token lifetime in seconds |
| `AI_ALLOW_PICKLE_MODEL` | No | `false` | Enable legacy Pickle model fallback when ONNX is unavailable (not recommended) |
| `ZHIPU_API_KEY` | No | - | Zhipu AI key; LLM features degrade when empty |
| `CORS_ALLOWED_ORIGINS` | No | `http://localhost:3000,http://localhost:5173` | Allowed browser origins |
| `AI_ENABLE_DOCS` | No | `false` | Expose JWT-protected `/docs`, `/redoc` and `/openapi.json` |
| `LLM_PROVIDER` | No | `auto` | LLM provider: `auto` / `zhipu` / `openai` / `ollama` / `mock` (orchestrator demo & tests use `mock`) |
| `SIM_SERVICE_URL` | No | `http://localhost:8090` | virtual-path-sim base URL used by the orchestrator (`http://mes-sim:8090` in `docker-compose.prod.yml`) |
| `SIM_CONTRACTS_DIR` | No | `<repo>/contracts/sim` | Scenario v1 contract directory containing `schemas/scenario.v1.schema.json` and `examples/` (derived from `src/orchestrator/schema_gate.py`; in Docker point it to `/app/contracts/sim`) |
| `ORCHESTRATOR_DATA_DIR` | No | `data/orchestrator` under `mes-ai-service/` | Orchestrator data root; traces are written to `<root>/runs/<runId>.json` (gitignored) |
| `SIM_RUN_TIMEOUT_SECONDS` / `SIM_POLL_INTERVAL_SECONDS` | No | `60` / `0.5` | Maximum wait and poll interval when an async sim run returns without KPIs |

**Redis cache notes** (business caches and rate limits degrade automatically when Redis is unavailable; auth blacklist checks fail closed while Redis is enabled but unreachable):

| Purpose | Key | Description |
|------|-----|------|
| Analysis history cache | `analysis:recent:{user}:{device}` | zset with the latest 50 entries, TTL 300s, dual-write synchronized on save/delete |
| LLM result cache | `llm:cache:{hash}` | Content-addressed (message + context + history + model); reused directly on hit, TTL 1h |
| LLM rate limiting | `ratelimit:llm` | INCR+TTL 60s sliding window; returns a "service busy" error when exceeded |
| Confirmation replay protection | `ai:confirm:used:{sha256(nonce)}` | Single-use nonce with TTL until token expiry; falls back to an in-process bounded set if Redis fails |

## AI Scenario Orchestrator (M4)

`src/orchestrator/` turns a natural-language goal into validated, simulated and ranked Scenario v1 candidates for `virtual-path-sim`. The LLM only ever produces configuration JSON (a full Scenario v1 object or an RFC 6902 JSON Patch); no generated code is executed, and every candidate must pass the Scenario v1 JSON Schema gate before it is sent to sim.

### Workflow

1. Optional `baseScenarioId` is loaded from sim (`GET /api/v1/scenarios/{id}`); otherwise a full scenario is generated from scratch. When a base is given, the LLM outputs a JSON Patch (`add` / `replace` / `remove` only) that is applied atomically to a copy of the base.
2. Each candidate is validated by the schema gate (`contracts/sim/schemas/scenario.v1.schema.json`, Draft 2020-12) and then by sim rule validation (`POST /api/v1/validate`). Failures (schema errors or sim `violations` with `fixHint`) are fed back to the LLM for up to `maxRounds` repair calls per candidate.
3. `variants` candidates are produced (1 primary + `variants - 1` LLM variants, validated the same way). If a variant is still invalid after its repair budget it falls back to the primary candidate (or the base in patch mode) with different seeds.
4. Valid candidates are stored in sim under a unique `scenarioId` suffix (`<id>-<run8>`, variants add `-v2`, `-v3`, …) and simulated via `POST /api/v1/sim-runs` with seeds `[s + 1009 * index for s in baseSeeds]` (the primary keeps `seeds`, or the scenario's `simulation.seeds`).
5. KPIs are collected for every run, compared via `POST /api/v1/comparisons`, deterministically scored and ranked; the rank-1 candidate is `recommended`.
6. With `saveSnapshot=true`, a snapshot labelled `AI <goal>` is created for the recommended scenario/run (a snapshot failure is reported in `snapshotError` and the step trace, but does not discard the result).
7. The full trace is kept in memory and persisted to `data/orchestrator/runs/<runId>.json` (gitignored; override the root with `ORCHESTRATOR_DATA_DIR`). Traces start with `approved: false`, `approvedAt: null` and `approvedBy: null`.
8. Approval is a separate explicit step (`POST /orchestrator/runs/{runId}/approve`): it marks the trace `approved: true` with a UTC ISO-8601 `approvedAt` and `approvedBy` from the authenticated caller (JWT `username` first, then `sub`, else `unknown`), rewrites the trace JSON atomically and returns the updated run summary. Re-approving is idempotent (the first approver and timestamp are kept); unknown runs return `404`. Every approval emits a best-effort `ai.orchestrator.approve` audit record through `services/audit_store.py` (an `AUDIT ...` log line plus an insert into `sys_audit_log` when MySQL is reachable; audit failures never block the approval).

### Endpoints

| Method | Path (direct) | Via gateway | Description |
|--------|---------------|-------------|-------------|
| POST | `/orchestrator/scenarios:generate` | `POST /api/ai/orchestrator/scenarios:generate` | Run the orchestration loop. Requires `dashboard`. |
| GET | `/orchestrator/runs` | `GET /api/ai/orchestrator/runs` | List run summaries (`{success, runs, total}`), newest first. Requires `dashboard`. |
| GET | `/orchestrator/runs/{runId}` | `GET /api/ai/orchestrator/runs/{runId}` | Full run record (steps, candidates, KPIs, score, rank, recommended, approval fields, traceRef); 404 if unknown. Requires `dashboard`. |
| POST | `/orchestrator/runs/{runId}/approve` | `POST /api/ai/orchestrator/runs/{runId}/approve` | Approve a run: writes `approved: true`, `approvedAt` (UTC ISO-8601) and `approvedBy` into the persisted trace, emits an audit event and returns `{success, run}` with the updated summary; 404 if unknown. Requires `dashboard`. |

Request body for `POST /orchestrator/scenarios:generate`:

```json
{
  "goal": "为年产 10 万件传动轴设计一条机加线，两班制，交期 8 小时",
  "baseScenarioId": "scn_machining_cell",
  "variants": 2,
  "maxRounds": 3,
  "seeds": [101, 102, 103],
  "saveSnapshot": true
}
```

- `goal` (required, 1–2000 chars), `baseScenarioId` (optional, ≤ 128 chars), `variants` (1–5, default 2), `maxRounds` (1–5, default 3), `seeds` (optional non-negative ints), `saveSnapshot` (default `false`; the snapshot label is always `AI <goal>`).
- Response (also stored as the trace): `runId`, `goal`, `baseScenarioId`, `timestamp`, `llm`, `params`, `steps[]` (`step`, `stepName`, `tool`, `inputSummary`, `outputSummary`, `ok`, `error?`), `candidates[]` (`index`, `scenarioId`, `name`, `valid`, `violations[]`, `runId`, `kpis`, `score`, `rank`, `seeds[]`, `notes[]` (list of strings), `fallback`, plus `schemaErrors[]`/`patchErrors[]` for invalid candidates), `recommended` (copy of the rank-1 candidate or `null`), `recommendedScenarioId`, `recommendedRunId`, `comparison`, `snapshot`, `approved`, `approvedAt`, `approvedBy`, `traceRef`.
- Candidate `kpis` carry the scalar real-sim aggregate metrics (`throughputUnits`, `leadTimeAvgSec`, `leadTimeP95Sec`, `onTimeRate`, `ordersCompleted`, `ordersOnTime`, `scrapUnits`, `averageUtilization`, `maximumUtilization`, `seedCount`); the heavy `stations[]`/`warnings[]` details stay in the trace's `comparison`/`snapshot` objects.
- `POST /orchestrator/runs/{runId}/approve` takes no request body and returns `{ "success": true, "run": { ...summary } }`. The summary shape (`GET /orchestrator/runs` uses the same fields per item) is: `runId`, `goal`, `baseScenarioId`, `timestamp`, `candidateCount`, `validCandidateCount`, `recommendedScenarioId`, `recommendedRunId`, `recommendedScore`, `traceRef`, `approved`, `approvedAt`, `approvedBy`. `approvedBy` is the JWT `username` claim when present, otherwise `sub`, otherwise `unknown`; API tokens use `api-token:<name>`. After approval, `GET /orchestrator/runs/{runId}` returns the same record with `approved: true`, `approvedAt` and `approvedBy` filled in, and the trace JSON on disk is updated atomically.
- Error mapping: sim unreachable/timeout/5xx → `503`; unknown `baseScenarioId` or run → `404`; invalid body or sim rejecting a candidate → `422` (sim violations are returned under `detail.violations`); LLM provider unavailable → `503`; other sim 4xx → `502`.

### Approval flow and audit

- Only a run that reached the end of the orchestration loop has a persisted trace; `POST /orchestrator/runs/{runId}/approve` loads it (memory or disk), stamps `approved: true`, `approvedAt` (UTC, `YYYY-MM-DDTHH:MM:SSZ`) and `approvedBy`, and saves it back atomically to `<ORCHESTRATOR_DATA_DIR>/runs/<runId>.json`.
- Approval requires a valid JWT (or API token) with the `dashboard` permission, like every other orchestrator route.
- Re-approving an already approved run is a no-op for `approvedAt`/`approvedBy` (the first approval is kept) and still returns `200` with the current summary, so the endpoint is safe to retry.
- After a successful approval the router calls `services/audit_store.write_audit_event("ai.orchestrator.approve", "SUCCESS", resource_type="orchestrator_run", resource_id=runId, actor_user_id=<sub>, actor_name=<approvedBy>, detail={runId, goal, recommendedScenarioId, approvedAt, approvedBy, client})`. That helper emits an `AUDIT action=ai.orchestrator.approve ...` record through the `audit_store` logger (visible when INFO logging is enabled), then best-effort inserts into `sys_audit_log` using the same MySQL configuration as the Java services; if MySQL is unavailable the insert fails soft and the approval still succeeds. A failed trace write emits a `FAILURE` audit record and returns `500`.

### Tool Registry, Schema Gate and SimClient

- `src/orchestrator/tools.py` exposes 8 LLM function-calling tools with handlers backed by `SimClient`: `get_scenario`, `validate_scenario`, `propose_scenario`, `propose_patch`, `run_simulation`, `get_run_kpis`, `compare_runs`, `create_snapshot`. `execute(name, args)` never raises (normalised `{success, errorType?, ...}` for LLM tool calls); `invoke(name, args)` propagates typed errors for the workflow. Proposal tools never write to sim.
- `src/orchestrator/schema_gate.py` loads the Scenario v1 schema from `$SIM_CONTRACTS_DIR` or `<repo>/contracts/sim/schemas/scenario.v1.schema.json` (path derived from `__file__`). Patches are restricted to `add` / `replace` / `remove` with JSON Pointer paths; `move` / `copy` / `test` and unknown fields are rejected (`jsonpatch` is not required — a small built-in applier is used).
- `src/orchestrator/sim_client.py` is an `httpx` client for `SIM_SERVICE_URL` (`/api/v1/scenarios`, `/validate`, `/sim-runs`, `/comparisons`, `/snapshots`, `/health`). A real sim `SimRunRecord` has a per-seed `kpis` list plus a scalar `aggregate` object; the client exposes that `aggregate` as the run's KPI bag (`kpis`), so real synchronous runs and async polling both yield usable KPIs. Sim `422 SCENARIO_INVALID` responses carry their `ValidationResult` under `validation.violations`, which is mapped to `SimValidationFailed.violations`. Async run submissions without KPIs are polled until terminal or `SIM_RUN_TIMEOUT_SECONDS`. Errors map to `SimUnavailable` (503), `SimNotFound` (404), `SimValidationFailed` (422, carries `violations`), `SimRequestError` (502).
- Stored candidate scenarios always get a run-unique `scenarioId` suffix (`<id>-<run8>`, variants add `-v2`, …), so re-running the orchestrator against the same base scenario never triggers sim's `409 SCENARIO_ALREADY_EXISTS`; a duplicate `POST /api/v1/scenarios` with the same id is still a `409` from sim by contract.

### Deterministic scoring

Scores are computed locally (no LLM) from each valid candidate's run KPIs (0–100):

| KPI (aliases accepted) | Weight | Component score |
|------------------------|--------|-----------------|
| `throughput` (`throughputUnits`, `throughputPerHour`, `output`, …) | 0.35 | `throughput_i / max_j(throughput_j)` |
| `onTimeDeliveryRate` (`onTimeRate`, `dueDateCompliance`, `deliveryRate`, …) | 0.25 | `clip(rate, 0, 1)` |
| `oee` (`averageOee`, or `availability * performance * quality`, or the mean of `stations[].oee`) | 0.20 | `clip(oee, 0, 1)` |
| `avgLeadTime` (`leadTimeAvgSec`, `meanLeadTime`, `leadTime`, …, seconds) | 0.10 | `min_j(leadTime_j) / leadTime_i` (≤ 0 counts as 1.0) |
| `scrapRate` (`defectRate`, `scrap`, …; derived from `scrapUnits / (throughputUnits + scrapUnits)`) | 0.10 | `1 - clip(scrap, 0, 1)` |

`score = 100 * Σ(weight × component) / Σ(weight)`; missing metrics are dropped and the remaining weights are renormalised; 0–1 ratios given as percentages (1 < v ≤ 100) are divided by 100. Ties are broken by candidate index; candidates with no recognised KPI score `0.0`. With all five metrics present the weights sum to 100. Native `virtual-path-sim` aggregates only provide scalar `throughputUnits`, `leadTimeAvgSec`, `onTimeRate`, `scrapUnits`, `averageUtilization`, … plus `stations[]`; the orchestrator therefore derives `oee` as the arithmetic mean of `stations[].oee` (falling back to `averageUtilization` is intentionally not done) and `scrapRate` from `scrapUnits / (throughputUnits + scrapUnits)` when both are present, while explicit scalar `oee`/`scrapRate` values always win.

### Mock / demo behaviour

Set `LLM_PROVIDER=mock` (tests construct `LLmService({"llm": {"provider": "mock"}})`) to run the whole loop with deterministic candidates and no LLM network calls: the mock generator uses `contracts/sim/examples/scenario-inspection-line.json` (falling back to an embedded valid template) and derives `scenarioId`/`name` from the goal; in patch mode it emits `replace`/`add` operations for `/name` and `/description`; variants scale the first station's `cycleTime` by `1 + 0.1 × variantIndex`. The sim service is still real (or faked in tests); without a reachable sim the endpoint returns 503.

### Live end-to-end verification (no Docker)

`scripts/e2e_sim_orchestrator.py` (repository root) drives the real loop against a real `virtual-path-sim` process:

```bash
# from the repository root (Python 3.12 with mes-ai-service requirements, Java 17+ on PATH)
py -3 scripts/e2e_sim_orchestrator.py
# optional: fixed ports, keep the temp dir, or re-capture the frontend fixtures
py -3 scripts/e2e_sim_orchestrator.py --sim-port 18095 --ai-port 18096
py -3 scripts/e2e_sim_orchestrator.py --keep-temp
py -3 scripts/e2e_sim_orchestrator.py --dump-fixtures mes-frontend/src/api/__fixtures__
```

What it does:

1. Starts `java -jar ../virtual-path-sim/target/virtual-path-sim-0.1.0-SNAPSHOT.jar` on a free port with temporary `SIM_SCENARIO_DIR`, `SIM_RUN_DIR` and `SIM_SNAPSHOT_DIR` and waits for `/api/v1/health`. If the jar is missing it builds it once (`mvn -B -q -DskipTests package` in the sibling sim repo; `--no-build` disables this, `--sim-jar` points at a specific jar).
2. Starts `mes-ai-service` on another free port with `SIM_SERVICE_URL=http://127.0.0.1:<sim-port>`, `LLM_PROVIDER=mock`, a generated `JWT_SECRET` (≥ 32 chars), a temporary `ORCHESTRATOR_DATA_DIR` and `SIM_CONTRACTS_DIR=<repo>/contracts/sim`. The child process runs the real FastAPI app and the real JWT verification chain (HS256 signature, `exp`, `tokenVersion`, `dashboard` RBAC); only the MySQL/Redis lookups (`sys_user` / logout blacklist) are replaced in memory by the script's internal `--serve-ai` launcher so no Docker, MySQL or Redis is required. `JWT_ISSUER`/`JWT_AUDIENCE` inherited from the shell are removed for the child.
3. Creates the base scenario `scn_inspection_line` from `contracts/sim/examples/scenario-inspection-line.json` (and checks that re-creating it returns `409 SCENARIO_ALREADY_EXISTS`), then calls `POST /orchestrator/scenarios:generate` with `goal`, `baseScenarioId`, `variants: 2`, `maxRounds: 3`, `seeds: [101, 102]`, `saveSnapshot: true`.
4. Asserts HTTP 200, ≥ 2 `valid: true` candidates with distinct stored `scenarioId`s, sim runIds, non-empty real-sim KPI aggregates, deterministic rank-1 `recommended` with a positive score, snapshot existence via `GET /api/v1/scenarios/{id}/snapshots`, trace retrieval via `GET /orchestrator/runs/{runId}` and `GET /orchestrator/runs`, and the approval flow: initial `approved: false`, `POST /orchestrator/runs/{runId}/approve` → 200 with `approvedBy` from the JWT username and UTC ISO-8601 `approvedAt`, trace JSON updated on disk, unknown run → 404, missing/invalid JWT → 401.
5. Prints `[PASS]` / `[FAIL]` for every check, exits non-zero if any check fails, and always terminates both child processes and removes the temporary directory (`--keep-temp` keeps it).

`--dump-fixtures <dir>` additionally writes the captured real responses used by `mes-frontend/src/api/scenario.fixtures.test.ts`: `GET /api/v1/scenarios`, `GET /api/v1/scenarios/{id}`, `POST /api/v1/validate` (valid + invalid draft), `POST /api/v1/sim-runs`, `GET /api/v1/sim-runs/{id}`, the first 25 lines of `GET /api/v1/sim-runs/{id}/events?seed=`, `POST /api/v1/comparisons`, `POST`/`GET` snapshots, and the orchestrator generate result (only oversized nested arrays in `comparison`/`snapshot.runKpis` are trimmed; field names and shapes are exact).

## Project Structure

```
mes-ai-service/
├── src/
│   ├── main.py              # Startup entry (port read from the server section of config.yaml, overridable with AI_PORT/AI_HOST)
│   ├── app.py              # FastAPI application
│   ├── security.py         # JWT authentication (HS256, standard-library implementation) + live account/tokenVersion/RBAC permission checks
│   ├── models/             # Model loading and inference
│   │   ├── prediction_model.py   # Quality prediction model (ONNX; Pickle fallback disabled by default)
│   │   ├── regression_model.py   # Output prediction model
│   │   └── saved_models/         # ONNX model files (Pickle fallback disabled by default)
│   ├── orchestrator/       # AI scenario orchestrator (M4)
│   │   ├── orchestrator.py       # ScenarioOrchestrator workflow (generate / repair / simulate / rank / snapshot)
│   │   ├── sim_client.py         # virtual-path-sim HTTP client (errors -> 503/404/422)
│   │   ├── schema_gate.py        # Scenario v1 JSON Schema gate + add/replace/remove JSON Patch applier
│   │   ├── tools.py              # 8 LLM function-calling tools backed by SimClient
│   │   ├── scoring.py            # Deterministic KPI scoring and ranking
│   │   ├── store.py              # Run memory store + data/orchestrator/runs/<runId>.json traces
│   │   └── errors.py             # Typed errors mapped to HTTP status codes
│   ├── services/            # Business logic
│   │   ├── quality_predictor.py   # Quality prediction service
│   │   ├── inference_service.py   # Inference service
│   │   ├── llm_service.py         # Zhipu AI LLM service (with caching + rate limiting)
│   │   ├── analysis_service.py    # AI analysis service (energy/SPC/capacity/root cause/delivery)
│   │   ├── conversation_store.py  # Conversation + analysis history MySQL storage (with Redis cache, automatic degradation when MySQL is unavailable)
│   │   ├── redis_store.py         # Unified Redis wrapper (degradation-safe)
│   │   ├── task_planner.py        # Agent task understanding (intent/entity/plan)
│   │   ├── agent_service.py       # Agent orchestration (four-stage pipeline)
│   │   ├── report_builder.py      # Agent result delivery (structured report)
│   │   ├── tools.py               # Agent tool layer (19 MES tools + unified executor)
│   │   ├── knowledge_base.py      # RAG knowledge base (TF-IDF retrieval)
│   ├── router/             # Routes
│   │   ├── prediction.py   # Prediction routes
│   │   ├── llm.py          # LLM routes
│   │   ├── analysis.py     # Analysis routes
│   │   ├── agent.py        # Agent routes (including conversation history CRUD)
│   │   └── orchestrator.py # Orchestrator routes (/orchestrator/scenarios:generate, /orchestrator/runs, /runs/{runId}/approve)
│   ├── schemas/
│   │   ├── schemas.py      # Core data models
│   │   └── conversation.py # Conversation history models
├── knowledge/              # RAG knowledge base documents (.json, extensible)
├── tests/                  # Unit tests (orchestrator: test_orchestrator_*.py + orchestrator_fakes.py)
├── data/                   # Runtime output (orchestrator/runs/*.json), gitignored
├── train_models.py         # Training script (trains LightGBM/XGBoost and optionally exports ONNX)
├── config.yaml             # Configuration file
├── .env.local              # Local sensitive configuration (not committed)
├── requirements.txt        # Python dependencies (runtime, no torch/CUDA)
├── .dockerignore           # Build context exclusions (.venv/__pycache__ etc.)
└── Dockerfile              # Docker image
```

## Tech Stack

| Component | Version |
|------|------|
| Python | 3.12 |
| FastAPI | 0.115.6 |
| LightGBM | 4.5.0 |
| XGBoost | 2.1.1 |
| ONNX Runtime | 1.19.2 |
| scikit-learn | >=1.5 |
| Zhipu AI SDK | >=2.1.5 |
| PyMySQL | >=1.1 |
| redis-py | 5.2.1 |
| MySQL | 8.0 |
| Redis | 7 |

## Testing

```bash
pytest tests/test_prediction.py -v
pytest tests/test_orchestrator_*.py -v
# live sim + AI orchestrator integration (from the repository root; no Docker required)
py -3 scripts/e2e_sim_orchestrator.py
```

---

*Last updated: 2026-12-25*

---

## Additional Capabilities

- **Pluggable LLM providers**: `LLM_PROVIDER=auto|zhipu|openai|ollama|mock` with OpenAI-compatible/Ollama endpoints and input guardrails (`llm.max_input_chars`).
- **Predictive maintenance**: `POST /api/v1/predictive/anomaly` (MAD/z-score) and `POST /api/v1/predictive/rul` (linear degradation RUL) with configurable thresholds in `config.yaml`.
- **Knowledge base management**: `GET/POST /api/v1/agent/kb/documents`, `DELETE /api/v1/agent/kb/documents/{id}` with chunked ingestion and persistence to `knowledge/custom.json`.
- **Metrics and guardrails**: `GET /metrics` (Prometheus text) and `GET /api/v1/metrics` (JSON) for request counts, LLM calls/latency, token usage and guardrail rejections.
- **Evaluation harness**: `py mes-ai-service/evals/run_eval.py --provider reference|mock` measures tool accuracy, keyword coverage and EN/ZH adherence.
- **Audit**: AI write confirmations and KB ingestion/deletion write `sys_audit_log` entries via `services/audit_store.py`.
- **Scenario orchestrator (M4)**: `POST /orchestrator/scenarios:generate`, `GET /orchestrator/runs`, `GET /orchestrator/runs/{runId}`, `POST /orchestrator/runs/{runId}/approve` — schema-gated LLM configuration JSON / JSON Patch, repair loops, multi-variant sim runs, deterministic KPI scoring (also from native sim `aggregate` KPI names), `AI <goal>` snapshots and JSON traces; approval persists `approved`/`approvedAt`/`approvedBy` and emits an `ai.orchestrator.approve` audit event; exposed through the gateway as `/api/ai/orchestrator/**`. Live verification: `py -3 scripts/e2e_sim_orchestrator.py`. See the orchestrator section above.
- See `docs/AI_OPERATIONS.md` for details.
