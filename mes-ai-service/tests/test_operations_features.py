"""Tests for AI operations features: providers, predictive maintenance, KB, metrics and eval harness."""
import importlib.util
import os
import sys

import pytest

from src.services.ai_metrics import (
    record_guardrail,
    record_http_request,
    record_llm_call,
    render_prometheus,
    snapshot,
)
from src.services.knowledge_base import KnowledgeBase
from src.services.llm_service import LLmService
from src.services.predictive_service import AnomalyDetector, RulEstimator


def test_mock_provider_chat_and_metrics():
    service = LLmService({"llm": {"provider": "mock", "model": "mock-eval"}})
    assert service.is_available()
    result = service.chat("hello world", user_id="tester")
    assert result["success"] is True
    assert result["provider"] == "mock"
    assert "mock-eval" in result["content"]
    assert result["usage"]["total_tokens"] >= 2
    info = service.get_model_info()
    assert info["providerId"] == "mock"
    assert info["available"] is True


def test_provider_selection_openai_and_ollama(monkeypatch):
    monkeypatch.setenv("LLM_PROVIDER", "openai")
    monkeypatch.setenv("OPENAI_BASE_URL", "https://llm.example.test/v1")
    monkeypatch.setenv("OPENAI_API_KEY", "sk-test-key-1234567890")
    monkeypatch.setenv("OPENAI_MODEL", "test-model")
    svc = LLmService({"llm": {}})
    assert svc.provider == "openai"
    assert svc.base_url == "https://llm.example.test/v1"
    assert svc.model_name == "test-model"
    assert svc.is_available()


def test_llm_input_guardrail_records_rejection():
    service = LLmService({"llm": {"provider": "mock", "max_input_chars": 10}})
    result = service.chat("x" * 50, user_id="guard")
    assert result["success"] is False
    assert result.get("guardrail") == "input_too_long"


def test_anomaly_detector_flags_outlier():
    detector = AnomalyDetector(z_threshold=3.0, min_points=5)
    values = [20.0, 20.1, 19.9, 20.2, 20.0, 20.1, 45.0, 20.0]
    result = detector.detect(values)
    assert result["success"] is True
    assert result["summary"]["anomaly_count"] >= 1
    outlier = [a for a in result["anomalies"] if a["index"] == 6]
    assert outlier and outlier[0]["value"] == 45.0
    assert outlier[0]["severity"] in ("MEDIUM", "HIGH")


def test_anomaly_detector_requires_min_points():
    result = AnomalyDetector(min_points=6).detect([1.0, 2.0])
    assert result["success"] is False
    assert result["summary"]["anomaly_count"] == 0


def test_rul_estimator_projects_failure_threshold():
    estimator = RulEstimator(min_points=5)
    values = [10.0, 11.0, 12.0, 13.0, 14.0, 15.0]
    result = estimator.estimate(values, failure_threshold=25.0, sample_interval_hours=1.0)
    assert result["success"] is True
    assert result["slope_per_hour"] == pytest.approx(1.0, abs=1e-3)
    assert result["estimated_rul_hours"] == pytest.approx(10.0, abs=1.01)
    assert result["risk_level"] in ("MEDIUM", "HIGH", "CRITICAL")


def test_rul_estimator_critical_when_already_over_threshold():
    result = RulEstimator(min_points=4).estimate([20.0, 21.0, 22.0, 25.0], failure_threshold=24.0)
    assert result["success"] is True
    assert result["estimated_rul_hours"] == 0.0
    assert result["risk_level"] == "CRITICAL"


def test_knowledge_base_add_list_remove_custom(tmp_path, monkeypatch):
    kb = KnowledgeBase(kb_dir=str(tmp_path))
    assert kb.list_documents()
    kb.add_document({"id": "doc-custom-test1", "title": "Custom", "category": "Test", "content": "custom content"}, persist=False)
    ids = [d["id"] for d in kb.list_documents()]
    assert "doc-custom-test1" in ids
    assert kb.remove_document("doc-custom-test1") is True
    assert kb.remove_document("doc-custom-test1") is False
    assert any(d["custom"] for d in kb.list_documents()) is False


def test_metrics_render_includes_expected_names():
    record_http_request("GET", "/api/v1/health", 200)
    record_llm_call("mock", "mock-model", 0.25, {"prompt_tokens": 5, "completion_tokens": 7, "total_tokens": 12})
    record_guardrail("input_too_long")
    text = render_prometheus()
    assert "mes_ai_requests_total" in text
    assert "mes_ai_llm_calls_total" in text
    assert "mes_ai_tokens_total" in text
    assert "mes_ai_guardrail_rejections_total" in text
    snap = snapshot()
    assert snap["tokens"]["total"] >= 12


def test_eval_harness_reference_passes():
    eval_path = os.path.join(os.path.dirname(__file__), "..", "evals", "run_eval.py")
    spec = importlib.util.spec_from_file_location("vpm_eval", eval_path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    result = module.evaluate(module.reference_responder)
    assert result["total_cases"] == 4
    assert result["passed"] is True
    assert result["tool_accuracy"] == 1.0
    assert result["language_adherence"] == 1.0

    def bad_responder(prompt, case):
        return {"answer": "ok", "tools_called": []}

    failed = module.evaluate(bad_responder)
    assert failed["passed"] is False
    assert failed["tool_accuracy"] == 0.0
