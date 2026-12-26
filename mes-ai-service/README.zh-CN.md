[English](README.md) | **简体中文**

# MES AI Service

虚拟路径MES系统 - AI服务模块，提供质量预测、产量预测、设备故障预测、工艺参数推荐、异常检测、大模型智能分析等AI能力。

## 功能特性

### 预测模块
- **质量预测**: 基于LightGBM二分类模型，预测产品合格率
- **产量预测**: 基于XGBoost回归模型，预测未来产量趋势
- **设备故障预测**: 基于历史数据分析，预测设备故障风险
- **工艺参数推荐**: 根据产品类型推荐最佳工艺参数
- **异常检测**: 实时检测传感器数据异常
- **ONNX推理**: 支持ONNX格式模型加载与高性能推理

### 大模型模块
- **智能对话**: 智谱AI GLM-4 大模型支持（结果缓存 1h + 限流 60次/分钟）
- **AI Agent**: 智能生产助理 — 六大能力完备的自主智能体：
  - **任务理解**: 规则+实体抽取的意图识别（设备监控/健康总览/告警诊断/工单/知识/分析/库存），自动提取设备编码等关键实体
  - **流程编排**: 四阶段流水线（任务理解 → 计划执行 → 知识增强 → 结果交付），执行计划注入 + 工具去重防重复调用
   - **工具调用**: 19 个 MES 工具（设备/工单/工艺/质量/物料/知识库/数字孪生/趋势），统一执行器含超时保护、错误规范化、失败自动知识库兜底
   - **知识增强**: TF-IDF 中文检索（双字词加权+标题重排），内置 `knowledge/device_cnc_manual.json` 手册文档 + `knowledge/` 目录自定义文档扩展
  - **多轮交互**: 会话焦点记忆（Redis 30 分钟），"那台设备"等指代自动继承上轮设备编码
  - **结果交付**: 结构化报告（summary/关键结论/数据表格/处置建议/后续追问），LLM 生成失败自动规则兜底
- **变更操作人工确认**：`create_work_order` 等写操作不会直接执行；`/api/v1/agent/run` 返回 `pending_confirmation` 与绑定工具名/参数的 HMAC 确认令牌，客户端需经用户明确同意后回传 `confirmed_actions` 才会执行；`confirmed_tools` 已弃用
- **对话历史**: MySQL 持久化存储，多轮对话记录管理
- **分析历史**: MySQL 持久化（`ai_analysis_history`）+ Redis 最近 50 条缓存，按用户/设备隔离，支持删除
- **生产分析**: AI智能分析生产数据
- **根因分析**: AI辅助故障根因分析
- **能耗优化**: 企业级多维节能方案（真实遥测 + 参数/削峰填谷/待机/维护 + 财务测算 + 路线图）
- **SPC统计过程控制**: 8条 Western Electric 规则 + 全过程能力 + 5M1E 建议
- **产能预测**: AI预测产能趋势

### 数据处理
- **批量预测**: 支持批量预测多个工单

## 快速启动

### 环境配置

创建 `.env.local` 文件配置敏感信息：

```bash
# 智谱AI API Key（必填，否则大模型功能不可用）
ZHIPU_API_KEY=your-api-key-here

# JWT 密钥（必填，与 Java 后端一致，>= 32 字符；所有业务接口鉴权使用）
JWT_SECRET=your-jwt-secret-at-least-32-chars-long-change-me
```

> **鉴权说明**：除 `/api/v1/health` 外，所有接口必须携带 `Authorization: Bearer <JWT>`（与 Java 后端共享 `JWT_SECRET`，HS256 校验，实现见 `src/security.py`）；登出黑名单与 Java 共用 Redis DB 0 的 `auth:blacklist:<sha256(token)>`。Agent 工具调用后端 API 时自动透传用户 token。

### Docker部署

**方式一（推荐）：compose 编排**（根目录，与 Java 服务一起启动）：

```bash
# 环境变量：JWT_SECRET、MYSQL_PASSWORD、REDIS_PASSWORD 必填；MYSQL_*、REDIS_* 按需覆盖
docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod.yml up -d --build
```

**方式二：单独构建**（需自行注入环境变量，否则连接不上 MySQL/Redis）：

```bash
docker build -t mes-ai-service .
docker run -p 127.0.0.1:8087:8087 \
  -e MYSQL_HOST=mysql -e MYSQL_USERNAME=root -e MYSQL_PASSWORD='<你的数据库密码>' \
  -e REDIS_HOST=redis -e REDIS_PASSWORD='<你的 Redis 口令>' -e REDIS_DB=0 \
  -e JWT_SECRET='<至少32字符随机串>' -e ZHIPU_API_KEY='<智谱API Key>' \
  mes-ai-service
```

> 说明：镜像默认官方 PyPI 源，国内构建可用 `--build-arg PIP_INDEX=https://pypi.tuna.tsinghua.edu.cn/simple`。
> 容器内建表自动完成（`CREATE TABLE IF NOT EXISTS`），无需手工导入 SQL。
> 模型文件位于 `src/models/saved_models/`：优先加载 ONNX；旧版 Pickle 回退默认禁用，仅可通过 `AI_ALLOW_PICKLE_MODEL=true` 显式开启（不推荐，仓库不再提交 `.pkl` 文件）。
> **Docker 中的方案编排器**：镜像构建上下文是 `./mes-ai-service`，Scenario v1 契约不在镜像内。`docker-compose.prod.yml` 已只读挂载 `./contracts/sim:/app/contracts/sim:ro` 并设置 `SIM_CONTRACTS_DIR=/app/contracts/sim` 与 `SIM_SERVICE_URL`（默认 `http://mes-sim:8090`）。单独运行容器时请自行挂载同一目录并传入 `-e SIM_CONTRACTS_DIR=/app/contracts/sim -e SIM_SERVICE_URL=http://<sim-host>:8090`。

### 本地开发
```bash
cd mes-ai-service

# 建议使用虚拟环境（Python 3.12；国内可加 -i https://pypi.tuna.tsinghua.edu.cn/simple 加速）
py -3.12 -m venv .venv
.venv\Scripts\pip install -r requirements.txt

# 运行（自动加载项目根目录 .env 中的 JWT_SECRET / ZHIPU_API_KEY 等）
.venv\Scripts\python -m src.main
```

## 鉴权与权限

除 `GET /api/v1/health` 外，所有接口均要求携带由共享 `JWT_SECRET` 签名的 `Authorization: Bearer <JWT>`。AI 服务校验签名、有效期、签发者/受众（配置时）、Redis 登出黑名单（启用 Redis 但不可用时 fail-closed）、账号实时状态与删除标记、`tokenVersion`（必须与 `sys_user.token_version` 一致）以及后端 RBAC 权限码（来自 `sys_role_permission` / `sys_permission`，ADMIN 跳过权限校验）。

| 权限码 | 接口 |
|--------|------|
| `dashboard` | `/api/v1/agent/**`（含对话与分析历史）、`/api/v1/llm/chat`、`/api/v1/llm/analyze`、`/orchestrator/**`（AI 方案编排） |
| `quality:view` | `/api/v1/predict/quality`、`/api/v1/predict/batch`、`/api/v1/analysis/root-cause/analyze` |
| `device:view` | `/api/v1/predict/device/fault`、`/api/v1/predict/anomaly`、`/api/v1/analysis/energy/optimize` |
| `process:view` | `/api/v1/predict/process/recommend`、`/api/v1/llm/recommend`、`/api/v1/analysis/spc/analyze` |
| `planning:view` | `/api/v1/analysis/capacity/predict` |
| `workorder:view` | `/api/v1/analysis/delivery/predict` |
| `basic:view` | `/api/v1/form-check/run` |
| 仅需登录 | `/api/v1/model/status`、`/api/v1/predict/model/info`、`/api/v1/llm/info`，以及 `AI_ENABLE_DOCS=true` 时的 `/docs` / `/openapi.json` |

- 能耗优化与 SPC 通过用户 JWT 调用后端 API 读取设备/工艺数据，不再直连业务表，从而遵循后端 RBAC。
- 错误响应已脱敏，原始上游或异常细节仅写入日志。

## API接口

### 预测API

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/v1/predict/quality` | 质量预测 |
| POST | `/api/v1/predict/batch` | 批量预测 |
| GET | `/api/v1/predict/model/info` | 模型信息 |
| POST | `/api/v1/predict/device/fault` | 设备故障预测 |
| POST | `/api/v1/predict/process/recommend` | 工艺参数推荐 |
| POST | `/api/v1/predict/anomaly` | 异常检测 |
| GET | `/api/v1/model/status` | 模型状态（需鉴权） |

### 大模型API

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/v1/llm/chat` | 智能对话 |
| POST | `/api/v1/llm/analyze` | 生产数据分析 |
| POST | `/api/v1/llm/recommend` | 工艺参数推荐 |
| GET | `/api/v1/llm/info` | 大模型提供商/能力信息 |
| POST | `/api/v1/form-check/run` | 基础数据编辑表单校验（确定性规则 + 可选 LLM 复核；实体：`material`、`bom`、`bomItem`、`productionLine`、`workstation`、`inventoryInit`、`inventoryAdjust`） |

### Agent API

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/v1/agent/run` | Agent 执行（多工具编排） |
| GET | `/api/v1/agent/tools` | 可用工具列表 |
| GET | `/api/v1/agent/kb/categories` | 知识库分类与文档数量 |
| POST | `/api/v1/agent/kb/search` | 知识库搜索 |
| POST | `/api/v1/agent/conversations` | 新建对话 |
| GET | `/api/v1/agent/conversations` | 列表（user_id 取自 JWT，非查询参数） |
| GET | `/api/v1/agent/conversations/{id}` | 详情（含消息，仅限本人；他人返回 404） |
| POST | `/api/v1/agent/conversations/{id}/messages` | 保存消息（仅限本人） |
| DELETE | `/api/v1/agent/conversations/{id}` | 删除对话（逻辑删除，仅限本人） |
| POST | `/api/v1/agent/analysis` | 保存分析历史（返回记录 id，user_id 取自 JWT） |
| GET | `/api/v1/agent/analysis` | 分析历史列表（按 user_id / type / device_code 过滤） |
| DELETE | `/api/v1/agent/analysis/{id}` | 删除分析历史（物理删除，校验 user_id） |

> **变更类工具需人工确认**：`create_work_order` 等工具调用时，`POST /api/v1/agent/run` 返回包含确认令牌的 `pending_confirmation`。每个令牌通过 HMAC 绑定调用用户、工具名、参数与有效期（默认 300 秒，`AI_CONFIRM_TTL_SECONDS`），且只能消费一次（nonce 在 Redis 中消费，Redis 不可用时降级为进程内有界去重表）以防重放。用户确认后需回传携带令牌与参数的 `confirmed_actions` 才会执行；`confirmed_tools` 仅用于兼容旧客户端且已弃用，无法绕过令牌校验。

### 智能分析 API

> 产能预测 / 根因分析 / 交期预测依赖**真实历史数据**。未提供历史序列时，
> 响应中 `data.data_source` 为 `unavailable` 并附 `unavailable_reason`，
> 服务**不会**返回任何合成数值。
> SPC 数据点少于 5 个时返回 HTTP 422。

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/v1/analysis/energy/optimize` | 能耗优化（企业级多维策略） |
| POST | `/api/v1/analysis/spc/analyze` | SPC 统计过程控制分析 |
| POST | `/api/v1/analysis/capacity/predict` | 产能预测（可选 `historical_outputs`） |
| POST | `/api/v1/analysis/root-cause/analyze` | 质量根因分析（可选 `parameters`） |
| POST | `/api/v1/analysis/delivery/predict` | 交期预测（可选 `historical_lead_times`） |

> **OpenAPI 文档**：Swagger UI（`/docs`）、ReDoc（`/redoc`）与 `/openapi.json` 默认关闭；设置 `AI_ENABLE_DOCS=true` 后开放，且仍需 JWT 鉴权。各路由已补充请求/响应示例。

### 健康检查

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/v1/health` | 健康检查（无需鉴权） |

## 请求示例

> 除健康检查外，所有请求需携带 `Authorization: Bearer <token>`（登录接口获取，如 `POST /api/auth/login`）。

### 质量预测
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

### 设备故障预测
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

### 智能对话
```bash
curl -X POST http://localhost:8087/api/v1/llm/chat \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <token>" \
  -d '{
    "message": "帮我分析今天上午的生产情况",
    "context": {"date": "2026-05-05"}
  }'
```

### 生产数据分析
```bash
curl -X POST http://localhost:8087/api/v1/llm/analyze \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <token>" \
  -d '{
    "data_type": "quality",
    "time_range": "24h"
  }'
```

## 配置说明

配置文件 `config.yaml` 提供模型路径、MySQL/Redis 连接、大模型参数等默认值；`server.port/host` 可用环境变量 `AI_PORT`/`AI_HOST` 覆盖，数据库连接可用 `MYSQL_HOST`/`MYSQL_PORT`/`MYSQL_USERNAME`/`MYSQL_PASSWORD`/`MYSQL_DATABASE` 覆盖。

```yaml
server:
  host: "127.0.0.1"        # 默认仅回环监听；容器镜像内通过 AI_HOST=0.0.0.0 开放
  port: 8087

model:
  quality:
    onnx_path: "src/models/saved_models/quality_predict.onnx"    # 默认禁用 Pickle 回退，仅 AI_ALLOW_PICKLE_MODEL=true 时启用
    version: "1.0.0"
  production:
    onnx_path: "src/models/saved_models/output_predict.onnx"
    version: "1.0.0"

# 大模型配置（密钥只读环境变量 ZHIPU_API_KEY，此文件占位不生效）
llm:
  api_key: ""
  model: "glm-4-flash"
  rate_limit: 60          # LLM调用限流（次/分钟），超限返回"服务繁忙"

database:
  host: "localhost"       # 可用 MYSQL_HOST / MYSQL_PORT / MYSQL_USERNAME / MYSQL_PASSWORD 覆盖
  port: 3306
  username: "root"
  password: ""            # 不要写入口令；由环境变量 MYSQL_PASSWORD 注入（缺失即快速失败）
  database: "mes_db"

redis:
  host: "localhost"       # 可用 REDIS_HOST / REDIS_PORT / REDIS_PASSWORD 覆盖
  port: 6379
  db: 0

feature:
  sliding_window_size: 60
  aggregation_interval: 10
```

### 环境变量

| 变量 | 必填 | 默认值 | 用途 |
|------|:---:|--------|------|
| `JWT_SECRET` | 是 | - | 与 Java 后端共享（≥ 32 字符） |
| `MYSQL_PASSWORD` | 是 | - | 对话/分析历史与账号权限实时校验所需 MySQL 口令（不要写入 `config.yaml`） |
| `MYSQL_HOST` / `MYSQL_PORT` / `MYSQL_USERNAME` / `MYSQL_DATABASE` | 否 | `localhost` / `3306` / `root` / `mes_db` | MySQL 连接覆盖 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` / `REDIS_DB` | 否 | `localhost` / `6379` / 空 / `0` | 共享登出黑名单、缓存、LLM 限流、确认令牌防重放 |
| `AI_HOST` / `AI_PORT` | 否 | `127.0.0.1` / `8087` | 监听覆盖；Docker 镜像与生产编排在容器内显式设置 `AI_HOST=0.0.0.0` |
| `AI_CONFIRM_TTL_SECONDS` | 否 | `300` | 变更工具确认令牌有效期（秒） |
| `AI_ALLOW_PICKLE_MODEL` | 否 | `false` | ONNX 不可用时是否启用旧版 Pickle 模型回退（不推荐） |
| `ZHIPU_API_KEY` | 否 | - | 智谱 AI Key；为空时 LLM 功能降级 |
| `CORS_ALLOWED_ORIGINS` | 否 | `http://localhost:3000,http://localhost:5173` | 允许的浏览器来源 |
| `AI_ENABLE_DOCS` | 否 | `false` | 开放受 JWT 保护的 `/docs`、`/redoc` 与 `/openapi.json` |
| `LLM_PROVIDER` | 否 | `auto` | LLM 提供商：`auto` / `zhipu` / `openai` / `ollama` / `mock`（编排器演示与测试用 `mock`） |
| `SIM_SERVICE_URL` | 否 | `http://localhost:8090` | 编排器访问 virtual-path-sim 的地址（`docker-compose.prod.yml` 中为 `http://mes-sim:8090`） |
| `SIM_CONTRACTS_DIR` | 否 | `<repo>/contracts/sim` | Scenario v1 契约目录（含 `schemas/scenario.v1.schema.json` 与 `examples/`），默认由 `src/orchestrator/schema_gate.py` 位置推导；Docker 中指向 `/app/contracts/sim` |
| `ORCHESTRATOR_DATA_DIR` | 否 | `mes-ai-service/data/orchestrator` | 编排数据根目录；轨迹写入 `<root>/runs/<runId>.json`（已 gitignore） |
| `SIM_RUN_TIMEOUT_SECONDS` / `SIM_POLL_INTERVAL_SECONDS` | 否 | `60` / `0.5` | 异步 sim 运行未返回 KPI 时的最长等待与轮询间隔 |

**Redis 缓存说明**（业务缓存与限流在 Redis 不可用时自动降级；但启用 Redis 后认证黑名单查询失败时按 fail-closed 拒绝）：

| 用途 | Key | 说明 |
|------|-----|------|
| 分析历史缓存 | `analysis:recent:{user}:{device}` | zset 最近 50 条，TTL 300s，保存/删除双写同步 |
| LLM 结果缓存 | `llm:cache:{hash}` | 内容寻址（消息+上下文+历史+模型），命中直接复用，TTL 1h |
| LLM 限流 | `ratelimit:llm` | INCR+TTL 60s 滑动窗口，超限返回"服务繁忙" |
| 确认令牌防重放 | `ai:confirm:used:{sha256(nonce)}` | 一次性 nonce，TTL 至令牌过期；Redis 异常时降级为进程内有界去重表 |

## AI 方案编排器（M4）

`src/orchestrator/` 把自然语言需求转换为经过校验、仿真与排序的 Scenario v1 候选方案，交给 `virtual-path-sim` 推演。LLM 只输出配置 JSON（完整 Scenario v1 对象或 RFC 6902 JSON Patch），不执行任何生成代码；每个候选在发送给 sim 之前都必须通过 Scenario v1 JSON Schema 闸门。

### 工作流

1. 可选 `baseScenarioId` 从 sim 读取（`GET /api/v1/scenarios/{id}`），否则从零生成完整方案。提供基础方案时，LLM 输出 JSON Patch（仅 `add` / `replace` / `remove`），由编排器原子地应用到基础方案副本。
2. 每个候选先过 Schema 闸门（`contracts/sim/schemas/scenario.v1.schema.json`，Draft 2020-12），再调用 sim 规则校验（`POST /api/v1/validate`）。失败反馈（Schema 错误或带 `fixHint` 的 sim `violations`）会回传给 LLM，每个候选最多 `maxRounds` 次修复。
3. 生成 `variants` 个候选（1 个主候选 + `variants - 1` 个 LLM 变体，同样校验）。变体在修复预算用尽后仍无效时，回退为主候选（Patch 模式可回退基础方案）并换用不同随机种子。
4. 有效候选以唯一 `scenarioId` 后缀（`<id>-<run8>`，变体追加 `-v2`、`-v3` …）写入 sim，并以 `[s + 1009 * index for s in baseSeeds]` 作为种子调用 `POST /api/v1/sim-runs`（主候选保留 `seeds` 或场景自带 `simulation.seeds`）。
5. 收集每次运行的 KPI，通过 `POST /api/v1/comparisons` 对比，按确定性公式评分排序，第 1 名为 `recommended`。
6. `saveSnapshot=true` 时为推荐方案/运行创建标签为 `AI <goal>` 的快照（快照失败只记录在 `snapshotError` 与步骤轨迹中，不丢弃结果）。
7. 完整轨迹保存在内存并落盘到 `data/orchestrator/runs/<runId>.json`（已 gitignore；可用 `ORCHESTRATOR_DATA_DIR` 覆盖根目录）。轨迹初始包含 `approved: false`、`approvedAt: null`、`approvedBy: null`。
8. 审批是独立的显式步骤（`POST /orchestrator/runs/{runId}/approve`）：把轨迹标记为 `approved: true`，写入 UTC ISO-8601 的 `approvedAt` 与来自已认证调用者的 `approvedBy`（优先 JWT `username`，其次 `sub`，否则 `unknown`），原子重写轨迹 JSON 并返回更新后的运行摘要。重复审批幂等（保留首次审批人与时间）；未知运行返回 `404`。每次审批通过 `services/audit_store.py` 发出 best-effort 的 `ai.orchestrator.approve` 审计记录（先输出 `AUDIT ...` 日志行，MySQL 可用时再写入 `sys_audit_log`；审计失败不阻断审批）。

### 接口

| 方法 | 直连路径 | 经网关 | 说明 |
|------|----------|--------|------|
| POST | `/orchestrator/scenarios:generate` | `POST /api/ai/orchestrator/scenarios:generate` | 执行一次编排。需要 `dashboard` 权限。 |
| GET | `/orchestrator/runs` | `GET /api/ai/orchestrator/runs` | 运行摘要列表（`{success, runs, total}`），按时间倒序。需要 `dashboard` 权限。 |
| GET | `/orchestrator/runs/{runId}` | `GET /api/ai/orchestrator/runs/{runId}` | 完整运行记录（steps、candidates、KPI、score、rank、recommended、审批字段、traceRef）；不存在返回 404。需要 `dashboard` 权限。 |
| POST | `/orchestrator/runs/{runId}/approve` | `POST /api/ai/orchestrator/runs/{runId}/approve` | 审批通过一次运行：在持久化轨迹中写入 `approved: true`、UTC ISO-8601 的 `approvedAt` 与 `approvedBy`，发出审计事件并返回 `{success, run}`（更新后的摘要）；未知运行返回 404。需要 `dashboard` 权限。 |

`POST /orchestrator/scenarios:generate` 请求体：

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

- `goal`（必填，1–2000 字符）、`baseScenarioId`（可选，≤ 128 字符）、`variants`（1–5，默认 2）、`maxRounds`（1–5，默认 3）、`seeds`（可选非负整数数组）、`saveSnapshot`（默认 `false`；快照标签固定为 `AI <goal>`）。
- 响应（同时作为轨迹落盘）：`runId`、`goal`、`baseScenarioId`、`timestamp`、`llm`、`params`、`steps[]`（`step`、`stepName`、`tool`、`inputSummary`、`outputSummary`、`ok`、`error?`）、`candidates[]`（`index`、`scenarioId`、`name`、`valid`、`violations[]`、`runId`、`kpis`、`score`、`rank`、`seeds[]`、`notes[]`（字符串数组）、`fallback`，无效候选另含 `schemaErrors[]`/`patchErrors[]`）、`recommended`（第 1 名候选副本或 `null`）、`recommendedScenarioId`、`recommendedRunId`、`comparison`、`snapshot`、`approved`、`approvedAt`、`approvedBy`、`traceRef`。
- 候选 `kpis` 只包含真实 sim 聚合的标量指标（`throughputUnits`、`leadTimeAvgSec`、`leadTimeP95Sec`、`onTimeRate`、`ordersCompleted`、`ordersOnTime`、`scrapUnits`、`averageUtilization`、`maximumUtilization`、`seedCount`）；体积较大的 `stations[]`/`warnings[]` 明细只保留在轨迹的 `comparison`/`snapshot` 对象中。
- `POST /orchestrator/runs/{runId}/approve` 无请求体，返回 `{ "success": true, "run": { ...摘要 } }`。摘要字段（`GET /orchestrator/runs` 的每个列表项也是同一结构）为：`runId`、`goal`、`baseScenarioId`、`timestamp`、`candidateCount`、`validCandidateCount`、`recommendedScenarioId`、`recommendedRunId`、`recommendedScore`、`traceRef`、`approved`、`approvedAt`、`approvedBy`。`approvedBy` 优先取 JWT 的 `username` 声明，其次 `sub`，都没有时为 `unknown`；API Token 使用 `api-token:<name>`。审批后 `GET /orchestrator/runs/{runId}` 返回的同一条记录带有 `approved: true`、`approvedAt`、`approvedBy`，磁盘上的轨迹 JSON 也已原子更新。
- 错误映射：sim 不可达/超时/5xx → `503`；`baseScenarioId` 或 run 不存在 → `404`；请求体非法或 sim 拒绝候选 → `422`（sim violations 位于 `detail.violations`）；LLM 不可用 → `503`；其他 sim 4xx → `502`。

### 审批流程与审计

- 只有完整跑完编排循环的运行才有落盘轨迹；`POST /orchestrator/runs/{runId}/approve` 读取轨迹（内存或磁盘），写入 `approved: true`、`approvedAt`（UTC，`YYYY-MM-DDTHH:MM:SSZ`）与 `approvedBy`，再原子写回 `<ORCHESTRATOR_DATA_DIR>/runs/<runId>.json`。
- 审批与其他编排接口一样，需要携带有效 JWT（或 API Token）并具备 `dashboard` 权限。
- 重复审批已通过的运行时不会覆盖 `approvedAt`/`approvedBy`（保留首次审批），仍返回 `200` 与当前摘要，因此接口可安全重试。
- 审批成功后路由调用 `services/audit_store.write_audit_event("ai.orchestrator.approve", "SUCCESS", resource_type="orchestrator_run", resource_id=runId, actor_user_id=<sub>, actor_name=<approvedBy>, detail={runId, goal, recommendedScenarioId, approvedAt, approvedBy, client})`。该助手先通过 `audit_store` logger 输出 `AUDIT action=ai.orchestrator.approve ...` 记录（开启 INFO 日志时可见），再使用与 Java 服务相同的 MySQL 配置 best-effort 写入 `sys_audit_log`；MySQL 不可用时仅记录告警，审批仍然成功。轨迹落盘失败时会发出 `FAILURE` 审计记录并返回 `500`。

### 工具注册表、Schema 闸门与 SimClient

- `src/orchestrator/tools.py` 暴露 8 个 LLM function-calling 工具，处理器全部基于 `SimClient`：`get_scenario`、`validate_scenario`、`propose_scenario`、`propose_patch`、`run_simulation`、`get_run_kpis`、`compare_runs`、`create_snapshot`。`execute(name, args)` 永不抛异常（供 LLM 工具调用，返回规范化的 `{success, errorType?, ...}`）；`invoke(name, args)` 向上抛出类型化异常（供工作流）。propose 类工具不会写入 sim。
- `src/orchestrator/schema_gate.py` 从 `$SIM_CONTRACTS_DIR` 或 `<repo>/contracts/sim/schemas/scenario.v1.schema.json` 加载 Scenario v1 Schema（默认路径由 `__file__` 推导）。Patch 仅允许 `add` / `replace` / `remove` 与 JSON Pointer 路径；`move` / `copy` / `test` 与未知字段都会被拒绝（不依赖 `jsonpatch` 包，内置精简实现）。
- `src/orchestrator/sim_client.py` 是基于 `httpx` 的 `SIM_SERVICE_URL` 客户端（`/api/v1/scenarios`、`/validate`、`/sim-runs`、`/comparisons`、`/snapshots`、`/health`）。真实 sim 的 `SimRunRecord` 含逐种子的 `kpis` 列表与标量聚合对象 `aggregate`；客户端把 `aggregate` 作为运行的 KPI 字典（`kpis`）暴露，因此真实同步运行与异步轮询都能拿到可用 KPI。sim 的 `422 SCENARIO_INVALID` 把 `ValidationResult` 放在 `validation.violations`，客户端会提取为 `SimValidationFailed.violations`。异步运行响应缺少 KPI 时会轮询到终态或 `SIM_RUN_TIMEOUT_SECONDS` 超时。错误映射为 `SimUnavailable`（503）、`SimNotFound`（404）、`SimValidationFailed`（422，携带 `violations`）、`SimRequestError`（502）。
- 写入 sim 的候选场景始终带本次运行唯一的 `scenarioId` 后缀（`<id>-<run8>`，变体追加 `-v2` …），因此对同一基础方案重复编排不会触发 sim 的 `409 SCENARIO_ALREADY_EXISTS`；按契约，直接用相同 id 重复 `POST /api/v1/scenarios` 仍会得到 `409`。

### 确定性评分

评分在本地完成（不调用 LLM），输入为每个有效候选的运行 KPI（0–100）：

| KPI（兼容别名） | 权重 | 分项得分 |
|-----------------|------|----------|
| `throughput`（`throughputUnits`、`throughputPerHour`、`output` 等） | 0.35 | `throughput_i / max_j(throughput_j)` |
| `onTimeDeliveryRate`（`onTimeRate`、`dueDateCompliance`、`deliveryRate` 等） | 0.25 | `clip(rate, 0, 1)` |
| `oee`（`averageOee`，或 `availability * performance * quality`，或 `stations[].oee` 的算术平均） | 0.20 | `clip(oee, 0, 1)` |
| `avgLeadTime`（`leadTimeAvgSec`、`meanLeadTime`、`leadTime` 等，秒） | 0.10 | `min_j(leadTime_j) / leadTime_i`（≤ 0 记 1.0） |
| `scrapRate`（`defectRate`、`scrap` 等；可由 `scrapUnits / (throughputUnits + scrapUnits)` 推导） | 0.10 | `1 - clip(scrap, 0, 1)` |

`score = 100 * Σ(权重 × 分项得分) / Σ(权重)`；缺失指标不参与计算并重新归一化权重；以百分数（1 < v ≤ 100）给出的 0–1 比率自动除以 100。同分按候选序号升序；没有任何可识别 KPI 的候选得 `0.0`。五项指标齐全时权重合计为 1。原生 `virtual-path-sim` 聚合只提供标量 `throughputUnits`、`leadTimeAvgSec`、`onTimeRate`、`scrapUnits`、`averageUtilization` 等以及 `stations[]`；因此编排器在缺少标量 `oee` 时取 `stations[].oee` 的算术平均（刻意不用 `averageUtilization` 代替），在缺少 `scrapRate` 且两项都存在时由 `scrapUnits / (throughputUnits + scrapUnits)` 推导；显式给出的标量 `oee`/`scrapRate` 始终优先。

### Mock / 演示行为

设置 `LLM_PROVIDER=mock`（测试中构造 `LLmService({"llm": {"provider": "mock"}})`）即可在不调用 LLM 网络的情况下运行完整流程并得到确定性候选：mock 生成器使用 `contracts/sim/examples/scenario-inspection-line.json`（缺失时回退到内置合法模板），由 goal 稳定派生 `scenarioId`/`name`；Patch 模式输出 `/name`、`/description` 的 `replace`/`add` 操作；变体把首个工位 `cycleTime` 缩放 `1 + 0.1 × variantIndex`。sim 服务仍需真实可用（测试中用 fake sim）；sim 不可达时接口返回 503。

### 真实链路端到端验证（无需 Docker）

仓库根目录的 `scripts/e2e_sim_orchestrator.py` 对真实的 `virtual-path-sim` 进程驱动完整闭环：

```bash
# 在仓库根目录执行（Python 3.12 + mes-ai-service 依赖，PATH 中有 Java 17+）
py -3 scripts/e2e_sim_orchestrator.py
# 可选：固定端口、保留临时目录，或重新采集前端真实响应夹具
py -3 scripts/e2e_sim_orchestrator.py --sim-port 18095 --ai-port 18096
py -3 scripts/e2e_sim_orchestrator.py --keep-temp
py -3 scripts/e2e_sim_orchestrator.py --dump-fixtures mes-frontend/src/api/__fixtures__
```

脚本步骤：

1. 在空闲端口启动 `java -jar ../virtual-path-sim/target/virtual-path-sim-0.1.0-SNAPSHOT.jar`，使用临时 `SIM_SCENARIO_DIR`、`SIM_RUN_DIR`、`SIM_SNAPSHOT_DIR`，等待 `/api/v1/health`。jar 缺失时先在相邻 sim 仓库执行一次 `mvn -B -q -DskipTests package`（`--no-build` 可禁用，`--sim-jar` 可指定 jar）。
2. 在另一个空闲端口启动 `mes-ai-service`，环境变量为 `SIM_SERVICE_URL=http://127.0.0.1:<sim-port>`、`LLM_PROVIDER=mock`、脚本生成的 `JWT_SECRET`（≥ 32 字符）、临时 `ORCHESTRATOR_DATA_DIR` 与 `SIM_CONTRACTS_DIR=<repo>/contracts/sim`。子进程运行真实的 FastAPI 应用与真实 JWT 校验链（HS256 签名、`exp`、`tokenVersion`、`dashboard` RBAC）；只有 MySQL/Redis 查询（`sys_user` / 登出黑名单）由脚本内部的 `--serve-ai` 启动模式在内存中替换，因此不需要 Docker、MySQL 或 Redis。从 shell 继承的 `JWT_ISSUER`/`JWT_AUDIENCE` 会在子进程环境中移除。
3. 用 `contracts/sim/examples/scenario-inspection-line.json` 在 sim 中创建基础方案 `scn_inspection_line`（并检查重复创建返回 `409 SCENARIO_ALREADY_EXISTS`），然后以 `goal`、`baseScenarioId`、`variants: 2`、`maxRounds: 3`、`seeds: [101, 102]`、`saveSnapshot: true` 调用 `POST /orchestrator/scenarios:generate`。
4. 断言：HTTP 200；≥ 2 个 `valid: true` 候选且落库 `scenarioId` 互不相同；每个候选都有 sim runId 与非空的真实 sim 聚合 KPI；存在确定性的第 1 名 `recommended` 且得分大于 0；通过 `GET /api/v1/scenarios/{id}/snapshots` 确认真实存在快照；通过 `GET /orchestrator/runs/{runId}` 与 `GET /orchestrator/runs` 可读取轨迹；以及审批流程：初始 `approved: false`，`POST /orchestrator/runs/{runId}/approve` 返回 200 且 `approvedBy` 取自 JWT `username`、`approvedAt` 为 UTC ISO-8601，磁盘轨迹 JSON 同步更新，未知运行返回 404，缺少/非法 JWT 返回 401。
5. 每项检查打印 `[PASS]` / `[FAIL]`，任一失败则退出码非 0；`finally` 中始终终止两个子进程并删除临时目录（`--keep-temp` 可保留）。

`--dump-fixtures <dir>` 还会写出供 `mes-frontend/src/api/scenario.fixtures.test.ts` 使用的真实响应夹具：`GET /api/v1/scenarios`、`GET /api/v1/scenarios/{id}`、`POST /api/v1/validate`（合法 + 非法草稿）、`POST /api/v1/sim-runs`、`GET /api/v1/sim-runs/{id}`、`GET /api/v1/sim-runs/{id}/events?seed=` 的前 25 行、`POST /api/v1/comparisons`、`POST`/`GET` 快照，以及编排器生成结果（仅裁剪 `comparison`/`snapshot.runKpis` 中过大的嵌套数组，字段名与结构保持完全一致）。

## 项目结构

```
mes-ai-service/
├── src/
│   ├── main.py              # 启动入口（端口读 config.yaml server 段，可用 AI_PORT/AI_HOST 覆盖）
│   ├── app.py              # FastAPI应用
│   ├── security.py         # JWT 鉴权（HS256，标准库实现）+ 账号实时状态/tokenVersion/RBAC 权限校验
│   ├── models/             # 模型加载与推理
│   │   ├── prediction_model.py   # 质量预测模型（ONNX；默认禁用 Pickle 回退）
│   │   ├── regression_model.py   # 产量预测模型
│   │   └── saved_models/         # ONNX 模型文件（默认禁用 Pickle 回退）
│   ├── orchestrator/       # AI 方案编排器（M4）
│   │   ├── orchestrator.py       # ScenarioOrchestrator 工作流（生成/修复/仿真/排序/快照）
│   │   ├── sim_client.py         # virtual-path-sim HTTP 客户端（错误 → 503/404/422）
│   │   ├── schema_gate.py        # Scenario v1 JSON Schema 闸门 + add/replace/remove Patch 应用
│   │   ├── tools.py              # 8 个基于 SimClient 的 LLM function-calling 工具
│   │   ├── scoring.py            # 确定性 KPI 评分与排序
│   │   ├── store.py              # 运行内存存储 + data/orchestrator/runs/<runId>.json 轨迹
│   │   └── errors.py             # 映射为 HTTP 状态码的类型化异常
│   ├── services/            # 业务逻辑
│   │   ├── quality_predictor.py   # 质量预测服务
│   │   ├── inference_service.py   # 推理服务
│   │   ├── llm_service.py         # 智谱AI大模型服务（含缓存+限流）
│   │   ├── analysis_service.py    # AI分析服务（能耗/SPC/产能/根因/交期）
│   │   ├── conversation_store.py  # 对话+分析历史 MySQL 存储（含Redis缓存，MySQL 不可用自动降级）
│   │   ├── redis_store.py         # Redis统一封装（降级安全）
│   │   ├── task_planner.py        # Agent任务理解（意图/实体/计划）
│   │   ├── agent_service.py       # Agent编排（四阶段流水线）
│   │   ├── report_builder.py      # Agent结果交付（结构化报告）
│   │   ├── tools.py               # Agent工具层（19个MES工具+统一执行器）
│   │   ├── knowledge_base.py      # RAG知识库（TF-IDF检索）
│   ├── router/             # 路由
│   │   ├── prediction.py   # 预测路由
│   │   ├── llm.py          # 大模型路由
│   │   ├── analysis.py     # 分析路由
│   │   ├── agent.py        # Agent 路由（含对话历史CRUD）
│   │   └── orchestrator.py # 编排路由（/orchestrator/scenarios:generate、/orchestrator/runs、/runs/{runId}/approve）
│   ├── schemas/
│   │   ├── schemas.py      # 核心数据模型
│   │   └── conversation.py # 对话历史模型
├── knowledge/              # RAG 知识库文档（.json，可自行扩展）
├── tests/                  # 单元测试（编排器：test_orchestrator_*.py + orchestrator_fakes.py）
├── data/                   # 运行时输出（orchestrator/runs/*.json），已 gitignore
├── train_models.py         # 训练脚本（训练 LightGBM/XGBoost 并可选导出 ONNX）
├── config.yaml             # 配置文件
├── .env.local              # 本地敏感配置（不提交）
├── requirements.txt        # Python依赖（运行时，无 torch/CUDA）
├── .dockerignore           # 构建上下文排除（.venv/__pycache__ 等）
└── Dockerfile              # Docker镜像
```

## 技术栈

| 组件 | 版本 |
|------|------|
| Python | 3.12 |
| FastAPI | 0.115.6 |
| LightGBM | 4.5.0 |
| XGBoost | 2.1.1 |
| ONNX Runtime | 1.19.2 |
| scikit-learn | >=1.5 |
| 智谱AI SDK | >=2.1.5 |
| PyMySQL | >=1.1 |
| redis-py | 5.2.1 |
| MySQL | 8.0 |
| Redis | 7 |

## 测试

```bash
pytest tests/test_prediction.py -v
pytest tests/test_orchestrator_*.py -v
# 真实 sim + AI 编排器联调（在仓库根目录执行，无需 Docker）
py -3 scripts/e2e_sim_orchestrator.py
```

---

*最后更新: 2026-12-25*

---

## 新增能力

- **可插拔 LLM 提供商**：`LLM_PROVIDER=auto|zhipu|openai|ollama|mock`，支持 OpenAI 兼容 / Ollama 端点与输入护栏（`llm.max_input_chars`）。
- **预测性维护**：`POST /api/v1/predictive/anomaly`（MAD/z-score）与 `POST /api/v1/predictive/rul`（线性退化 RUL），阈值可在 `config.yaml` 配置。
- **知识库管理**：`GET/POST /api/v1/agent/kb/documents`、`DELETE /api/v1/agent/kb/documents/{id}`，支持分块摄入并持久化到 `knowledge/custom.json`。
- **指标与护栏**：`GET /metrics`（Prometheus 文本）与 `GET /api/v1/metrics`（JSON），覆盖请求计数、LLM 调用/延迟、Token 用量与护栏拒绝。
- **评估工具**：`py mes-ai-service/evals/run_eval.py --provider reference|mock` 度量工具准确率、关键词覆盖率与中英文一致性。
- **审计**：AI 写操作确认与知识库摄入/删除通过 `services/audit_store.py` 写入 `sys_audit_log`。
- **方案编排器（M4）**：`POST /orchestrator/scenarios:generate`、`GET /orchestrator/runs`、`GET /orchestrator/runs/{runId}`、`POST /orchestrator/runs/{runId}/approve` — Schema 闸门约束下的 LLM 配置 JSON / JSON Patch、修复循环、多变体仿真、确定性 KPI 评分（兼容 sim 原生 `aggregate` 指标名）、`AI <goal>` 快照与 JSON 轨迹；审批会持久化 `approved`/`approvedAt`/`approvedBy` 并发出 `ai.orchestrator.approve` 审计事件；经网关暴露为 `/api/ai/orchestrator/**`。真实链路验证：`py -3 scripts/e2e_sim_orchestrator.py`。详见上方编排器章节。
- 详见 `docs/AI_OPERATIONS.zh-CN.md`。
