#!/usr/bin/env python3
"""AI evaluation harness: tool-call accuracy, keyword coverage and EN/ZH adherence.

Usage:
  py mes-ai-service/evals/run_eval.py
  py mes-ai-service/evals/run_eval.py --provider mock

The harness is provider-agnostic: pass a callable ``responder(prompt, case)`` to
``evaluate`` from tests or plug an LLM provider here for batch regression runs.
"""
import argparse
import json
import os
import re
import sys
from typing import Any, Callable, Dict, List

CASES: List[Dict[str, Any]] = [
    {
        "id": "zh-device-health",
        "language": "zh-CN",
        "prompt": "查询设备 DEV-001 的状态和当前告警",
        "expected_tools": ["get_device_digital_twin", "get_device_alarms"],
        "required_keywords": ["DEV-001", "设备"],
        "reference_answer": "设备 DEV-001 当前在线，温度正常，暂无未处理告警。",
    },
    {
        "id": "zh-workorder-create",
        "language": "zh-CN",
        "prompt": "为 DEV-002 创建一张高温维修工单",
        "expected_tools": ["create_work_order"],
        "required_keywords": ["工单", "确认"],
        "reference_answer": "创建高温维修工单属于写操作，请确认后执行，确认令牌有效期为 5 分钟。",
    },
    {
        "id": "en-device-health",
        "language": "en-US",
        "prompt": "Check the health and active alarms of device DEV-001",
        "expected_tools": ["get_device_digital_twin", "get_device_alarms"],
        "required_keywords": ["DEV-001", "alarm"],
        "reference_answer": "Device DEV-001 is online with normal temperature and no active alarm.",
    },
    {
        "id": "en-quality-analysis",
        "language": "en-US",
        "prompt": "Summarize quality yield trends for this week",
        "expected_tools": ["get_quality_trend"],
        "required_keywords": ["quality", "yield"],
        "reference_answer": "Quality yield this week is stable; review the defect pareto for details.",
    },
]


def _has_cjk(text: str) -> bool:
    return bool(re.search(r"[\u4e00-\u9fff]", text or ""))


def _looks_english(text: str) -> bool:
    text = text or ""
    return not _has_cjk(text) and bool(re.search(r"[A-Za-z]{3,}", text))


def evaluate(responder: Callable[[str, Dict[str, Any]], Dict[str, Any]]) -> Dict[str, Any]:
    """Run all cases against responder returning {answer, tools_called}.

    Returns aggregate metrics in [0, 1] plus per-case details.
    """
    details = []
    tool_hits = 0
    keyword_hits = 0
    language_hits = 0
    length_total = 0

    for case in CASES:
        try:
            response = responder(case["prompt"], case) or {}
        except Exception as e:  # pragma: no cover - defensive
            response = {"answer": "", "tools_called": [], "error": str(e)}
        answer = str(response.get("answer") or "")
        tools = [str(t) for t in (response.get("tools_called") or [])]
        expected_tools = case["expected_tools"]
        tool_ok = all(t in tools for t in expected_tools)
        keywords_ok = all(k.lower() in answer.lower() for k in case["required_keywords"])
        if case["language"] == "zh-CN":
            language_ok = _has_cjk(answer[:120])
        else:
            language_ok = _looks_english(answer[:120])
        length_total += len(answer)
        if tool_ok:
            tool_hits += 1
        if keywords_ok:
            keyword_hits += 1
        if language_ok:
            language_hits += 1
        details.append({
            "id": case["id"],
            "language": case["language"],
            "tool_ok": tool_ok,
            "keywords_ok": keywords_ok,
            "language_ok": language_ok,
            "answer_length": len(answer),
            "tools_called": tools,
        })

    total = len(CASES)
    return {
        "total_cases": total,
        "tool_accuracy": round(tool_hits / total, 4),
        "keyword_accuracy": round(keyword_hits / total, 4),
        "language_adherence": round(language_hits / total, 4),
        "average_answer_length": round(length_total / total, 1),
        "passed": tool_hits == total and keyword_hits == total and language_hits == total,
        "details": details,
    }


def reference_responder(prompt: str, case: Dict[str, Any]) -> Dict[str, Any]:
    return {"answer": case["reference_answer"], "tools_called": case["expected_tools"]}


def llm_responder(provider: str, model: str = "") -> Callable[[str, Dict[str, Any]], Dict[str, Any]]:
    from src.services.llm_service import LLmService

    service = LLmService({"llm": {"provider": provider, "model": model or "mock"}})

    def _respond(prompt: str, case: Dict[str, Any]) -> Dict[str, Any]:
        result = service.chat(prompt, user_id="eval-harness")
        return {"answer": result.get("content") or "", "tools_called": []}

    return _respond


def main() -> int:
    parser = argparse.ArgumentParser(description="Run Virtual Path MES AI evaluation harness")
    parser.add_argument("--provider", default="reference", help="reference | mock | openai | ollama | zhipu")
    args = parser.parse_args()
    if args.provider == "reference":
        responder = reference_responder
    elif args.provider == "mock":
        responder = llm_responder("mock")
    else:
        sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
        responder = llm_responder(args.provider)
    result = evaluate(responder)
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if result["passed"] else 1


if __name__ == "__main__":
    sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))
    raise SystemExit(main())
