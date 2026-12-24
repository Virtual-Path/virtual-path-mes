[English](AI_OPERATIONS.md) | **简体中文**

# AI 运营指南

本文覆盖可插拔大模型提供商、预测性维护、知识库管理、运行时护栏/指标与评估工具（`#76`）。

## 可插拔 LLM 提供商

AI 服务通过 `config.yaml` 的 `llm.provider` 或环境变量 `LLM_PROVIDER` 选择提供商：

| 提供商 | 配置 | 说明 |
| --- | --- | --- |
| `auto`（默认） | `ZHIPU_API_KEY`、`OPENAI_BASE_URL` + `OPENAI_API_KEY` 或 `OLLAMA_BASE_URL` | 按顺序选择第一个已配置的提供商 |
| `zhipu` | `ZHIPU_API_KEY` + `llm.model` | 原有智谱AI SDK 路径 |
| `openai` | `OPENAI_API_KEY`、`OPENAI_BASE_URL`（默认 OpenAI）、`OPENAI_MODEL` | 任意 OpenAI 兼容 chat/completions 端点 |
| `ollama` | `OLLAMA_BASE_URL`（默认 `http://localhost:11434/v1`）、`OLLAMA_MODEL` | 本地 Ollama / vLLM 兼容端点，API Key 可选 |
| `mock` | 无 | 用于测试 / 评估的确定性离线响应 |

护栏：
- `llm.max_input_chars`（默认 4000）拒绝超长对话输入（`guardrail: input_too_long`）并增加护栏指标。
- 现有按用户限流（Redis 或本地兜底）保持生效。
- AI 写工具必须经人工确认令牌（HMAC 绑定、一次性 nonce），并写入 `ai.write.request` / `ai.write.execute` 审计事件。

可通过 `GET /api/ai/api/v1/llm/info` 或预测性维护页面的 **AI 运行指标** 标签查看当前提供商状态。

## 异常检测与剩余寿命（RUL）

接口（网关前缀 `/api/ai` -> 服务路径）：

| 方法 | 服务路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/v1/predictive/anomaly` | `device:view` | 鲁棒 MAD / z-score 异常检测，支持 `z_threshold` |
| POST | `/api/v1/predictive/rul` | `device:view` | 线性退化趋势投影至 `failure_threshold`，返回 `estimated_rul_hours` 与风险等级（`LOW/MEDIUM/HIGH/CRITICAL`） |

`config.yaml` 阈值：

```yaml
predictive:
  anomaly_z_threshold: 3.0
  min_points: 6
  rul_min_points: 5
  max_rul_hours: 8760
```

## 预测性维护流程

1. 在 **预测性维护** 页面（`/maintenance`）或通过 `POST /api/workorder/maintenance-proposal` 创建维护建议（设备、标题、严重级别、建议措施）。
2. 审批通过（`POST /api/workorder/maintenance-proposal/{id}/approve`）会自动创建维护工单（`wo_work_order`），回填 `work_order_id`，并写入 `workorder.created` Outbox 事件。
3. 驳回会记录决策与备注；创建 / 审批 / 驳回均写入审计日志。
4. 操作员可在界面中从 RUL 结果直接生成维护建议。

## 知识库管理

**知识库管理** 页面（`/knowledge-base`）展示内置与自定义文档，支持摄入纯文本与删除自定义文档。

- `POST /api/v1/agent/kb/documents` 将长内容按段落约 1200 字符自动分块，保存为 `doc-custom-*`，持久化到 `mes-ai-service/knowledge/custom.json` 并重建 TF-IDF 索引。
- `DELETE /api/v1/agent/kb/documents/{id}` 删除自定义分块（内置文档受保护）。
- 摄入 / 删除写入审计事件（`ai.kb.ingest`、`ai.kb.delete`）。

## 运行时指标与护栏

- `GET /metrics`（内网抓取，无鉴权）输出 Prometheus 文本：`mes_ai_requests_total`、`mes_ai_llm_calls_total`、`mes_ai_llm_latency_seconds_sum`、`mes_ai_tokens_total`、`mes_ai_guardrail_rejections_total`。
- `GET /api/v1/metrics` 返回同内容的 JSON 供界面指标标签使用。
- Java 服务 / 网关指标：`/actuator/prometheus`（见 [OBSERVABILITY.zh-CN.md](OBSERVABILITY.zh-CN.md)）。

## 评估工具

```bash
py mes-ai-service/evals/run_eval.py --provider reference
py mes-ai-service/evals/run_eval.py --provider mock
```

评估工具基于内置数据集度量工具调用准确率、关键词覆盖率与中英文语言一致性。`reference` 为确定性基线，应 100% 通过；可使用 `mock` / `openai` / `ollama` 做回归对比。测试位于 `mes-ai-service/tests/test_operations_features.py`。

## 运维建议

- 仅在开发 / 评估环境使用 `LLM_PROVIDER=mock`；生产必须显式配置提供商与密钥。
- 如需成本上限，可在生产设置 `llm.max_daily_tokens`（当前已实现按分钟限流，日预算字段为后续扩展预留）。
- 通过环境变量或 Docker Secret 配置 `ZHIPU_API_KEY` 等凭据，禁止提交到 git。
- 监控护栏拒绝计数与 LLM 延迟，持续增长时设置告警。
