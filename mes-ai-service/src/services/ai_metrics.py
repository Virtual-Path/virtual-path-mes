"""Lightweight in-process Prometheus-style metrics for the AI service.

Counters are process-local (reset on restart) and intentionally dependency-free
so the AI service can expose /metrics behind the internal network.
"""
from collections import defaultdict
import threading
from typing import Dict, Any

_LOCK = threading.Lock()
_HTTP_REQUESTS = defaultdict(int)       # (method, path, status) -> count
_LLM_CALLS = defaultdict(int)           # (provider, model, success) -> count
_LLM_LATENCY_SUM = defaultdict(float)   # (provider, model) -> seconds
_LLM_TOKENS = defaultdict(int)          # kind -> count
_GUARDRAIL_REJECTIONS = defaultdict(int)  # reason -> count


def record_http_request(method: str, path: str, status: int) -> None:
    with _LOCK:
        _HTTP_REQUESTS[(str(method), str(path), int(status))] += 1


def record_llm_call(provider: str, model: str, latency_seconds: float,
                    usage: Dict[str, Any] = None, success: bool = True) -> None:
    with _LOCK:
        key = (str(provider or "unknown"), str(model or "unknown"), "true" if success else "false")
        _LLM_CALLS[key] += 1
        _LLM_LATENCY_SUM[(key[0], key[1])] += max(0.0, float(latency_seconds or 0.0))
        usage = usage or {}
        _LLM_TOKENS["prompt"] += int(usage.get("prompt_tokens") or 0)
        _LLM_TOKENS["completion"] += int(usage.get("completion_tokens") or 0)
        _LLM_TOKENS["total"] += int(usage.get("total_tokens") or 0)


def record_guardrail(reason: str) -> None:
    with _LOCK:
        _GUARDRAIL_REJECTIONS[str(reason or "unknown")] += 1


def snapshot() -> Dict[str, Any]:
    with _LOCK:
        return {
            "http_requests": [
                {"method": k[0], "path": k[1], "status": k[2], "count": v}
                for k, v in sorted(_HTTP_REQUESTS.items())
            ],
            "llm_calls": [
                {"provider": k[0], "model": k[1], "success": k[2] == "true", "count": v}
                for k, v in sorted(_LLM_CALLS.items())
            ],
            "llm_latency_seconds_sum": [
                {"provider": k[0], "model": k[1], "seconds": round(v, 6)}
                for k, v in sorted(_LLM_LATENCY_SUM.items())
            ],
            "tokens": dict(sorted(_LLM_TOKENS.items())),
            "guardrail_rejections": dict(sorted(_GUARDRAIL_REJECTIONS.items())),
        }


def _escape(value: str) -> str:
    return str(value).replace("\\", "\\\\").replace('"', '\\"').replace("\n", " ")


def render_prometheus() -> str:
    with _LOCK:
        lines = [
            "# HELP mes_ai_requests_total HTTP requests handled by the AI service",
            "# TYPE mes_ai_requests_total counter",
        ]
        for (method, path, status), count in sorted(_HTTP_REQUESTS.items()):
            lines.append(
                f'mes_ai_requests_total{{method="{_escape(method)}",path="{_escape(path)}",status="{status}"}} {count}'
            )
        lines.extend([
            "# HELP mes_ai_llm_calls_total LLM provider calls",
            "# TYPE mes_ai_llm_calls_total counter",
        ])
        for (provider, model, success), count in sorted(_LLM_CALLS.items()):
            lines.append(
                f'mes_ai_llm_calls_total{{provider="{_escape(provider)}",model="{_escape(model)}",success="{success}"}} {count}'
            )
        lines.extend([
            "# HELP mes_ai_llm_latency_seconds_sum Total LLM call latency in seconds",
            "# TYPE mes_ai_llm_latency_seconds_sum counter",
        ])
        for (provider, model), total in sorted(_LLM_LATENCY_SUM.items()):
            lines.append(
                f'mes_ai_llm_latency_seconds_sum{{provider="{_escape(provider)}",model="{_escape(model)}"}} {total:.6f}'
            )
        lines.extend([
            "# HELP mes_ai_tokens_total Tokens consumed by LLM calls",
            "# TYPE mes_ai_tokens_total counter",
        ])
        for kind, count in sorted(_LLM_TOKENS.items()):
            lines.append(f'mes_ai_tokens_total{{kind="{_escape(kind)}"}} {count}')
        lines.extend([
            "# HELP mes_ai_guardrail_rejections_total Requests rejected by AI guardrails",
            "# TYPE mes_ai_guardrail_rejections_total counter",
        ])
        for reason, count in sorted(_GUARDRAIL_REJECTIONS.items()):
            lines.append(f'mes_ai_guardrail_rejections_total{{reason="{_escape(reason)}"}} {count}')
        return "\n".join(lines) + "\n"
