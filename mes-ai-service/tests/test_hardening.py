"""Security hardening regression tests for the AI service."""
import asyncio
import base64
import hashlib
import hmac
import json
import pickle
import time

import pytest
from fastapi import HTTPException
from starlette.requests import Request

from src.models.prediction_model import QualityPredictor
from src.models.regression_model import ProductionPredictor
from src.security import require_permission, verify_token
from src.services import tools
from src.services.analysis_service import EnergyOptimizationService, SPCService

SECRET = "unit-test-jwt-secret-value-0123456789"


def _b64(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def make_token(payload: dict, secret: str = SECRET) -> str:
    header = {"alg": "HS256", "typ": "JWT"}
    head = _b64(json.dumps(header).encode())
    body = _b64(json.dumps(payload).encode())
    sig = hmac.new(secret.encode(), f"{head}.{body}".encode(), hashlib.sha256).digest()
    return f"{head}.{body}.{_b64(sig)}"


def make_request(token: str) -> Request:
    scope = {
        "type": "http",
        "method": "GET",
        "path": "/api/v1/agent/run",
        "headers": [(b"authorization", f"Bearer {token}".encode())],
    }
    return Request(scope)


@pytest.fixture(autouse=True)
def _jwt_env(monkeypatch):
    monkeypatch.setenv("JWT_SECRET", SECRET)
    monkeypatch.delenv("JWT_ISSUER", raising=False)
    monkeypatch.delenv("JWT_AUDIENCE", raising=False)
    from src.services.redis_store import redis_store
    monkeypatch.setattr(redis_store, "enabled", False)
    monkeypatch.setattr(redis_store, "client", None)


# ---------------- JWT live status / token_version ----------------

def test_verify_token_rejects_missing_token_version():
    token = make_token({"sub": "7", "exp": time.time() + 3600})
    with pytest.raises(HTTPException) as ei:
        verify_token(make_request(token))
    assert ei.value.status_code == 401
    assert "Token版本" in str(ei.value.detail)


def test_verify_token_rejects_disabled_user(monkeypatch):
    token = make_token({"sub": "7", "exp": time.time() + 3600, "tokenVersion": 0})
    monkeypatch.setattr(
        "src.security.load_user_auth",
        lambda uid: {"status": 0, "deleted": 0, "token_version": 0, "role": "USER", "permissions": set()},
    )
    with pytest.raises(HTTPException) as ei:
        verify_token(make_request(token))
    assert ei.value.status_code == 401


def test_verify_token_rejects_stale_token_version(monkeypatch):
    token = make_token({"sub": "7", "exp": time.time() + 3600, "tokenVersion": 1})
    monkeypatch.setattr(
        "src.security.load_user_auth",
        lambda uid: {"status": 1, "deleted": 0, "token_version": 2, "role": "USER", "permissions": set()},
    )
    with pytest.raises(HTTPException) as ei:
        verify_token(make_request(token))
    assert ei.value.status_code == 401


def test_verify_token_accepts_active_user_and_sets_auth(monkeypatch):
    token = make_token({"sub": "7", "exp": time.time() + 3600, "tokenVersion": 2})
    auth = {"status": 1, "deleted": 0, "token_version": 2, "role": "USER", "permissions": {"basic:view"}}
    monkeypatch.setattr("src.security.load_user_auth", lambda uid: auth)
    request = make_request(token)

    payload = verify_token(request)

    assert payload["sub"] == "7"
    assert request.state.mes_user_auth is auth


def test_verify_token_fails_closed_when_db_unavailable(monkeypatch):
    token = make_token({"sub": "7", "exp": time.time() + 3600, "tokenVersion": 0})

    def boom(uid):
        raise HTTPException(status_code=503, detail="鉴权服务暂不可用，请稍后重试")

    monkeypatch.setattr("src.security.load_user_auth", boom)
    with pytest.raises(HTTPException) as ei:
        verify_token(make_request(token))
    assert ei.value.status_code == 503


# ---------------- RBAC permission dependency ----------------

def test_require_permission_denies_missing_permission():
    dep = require_permission("device:view")
    request = make_request("unused")
    request.state.mes_user_auth = {"role": "USER", "permissions": {"basic:view"}}
    with pytest.raises(HTTPException) as ei:
        dep(request, {"sub": "7"})
    assert ei.value.status_code == 403


def test_require_permission_allows_matching_permission_and_admin():
    dep = require_permission("device:view")
    request = make_request("unused")
    request.state.mes_user_auth = {"role": "ENGINEER", "permissions": {"device:view"}}
    assert dep(request, {"sub": "7"})["sub"] == "7"

    request.state.mes_user_auth = {"role": "ADMIN", "permissions": set()}
    assert dep(request, {"sub": "1"})["sub"] == "1"


# ---------------- AI confirmation token ----------------

@pytest.fixture
def fake_workorder(monkeypatch):
    calls = []

    async def fake_create_work_order(**kwargs):
        calls.append(kwargs)
        return {"success": True, "work_order": {"id": 1}}

    monkeypatch.setitem(tools.TOOL_DISPATCH, "create_work_order", fake_create_work_order)
    tools._USED_CONFIRM_TOKENS.clear()
    return calls


def test_confirmation_token_is_bound_to_user_and_single_use(fake_workorder):
    args = {"productName": "Test", "planQuantity": 1}
    pending = asyncio_run(tools.execute_tool("create_work_order", args, user_id="user-1"))
    assert pending["pending_confirmation"] is True
    token = pending["confirmation_token"]
    assert token

    other = asyncio_run(tools.execute_tool(
        "create_work_order", {**args, "confirmation_token": token},
        confirmed=True, user_id="user-2",
    ))
    assert other["success"] is False
    assert fake_workorder == []

    ok = asyncio_run(tools.execute_tool(
        "create_work_order", {**args, "confirmation_token": token},
        confirmed=True, user_id="user-1",
    ))
    assert ok["success"] is True
    assert len(fake_workorder) == 1

    replay = asyncio_run(tools.execute_tool(
        "create_work_order", {**args, "confirmation_token": token},
        confirmed=True, user_id="user-1",
    ))
    assert replay["success"] is False
    assert "已使用" in replay["error"]
    assert len(fake_workorder) == 1


def test_confirmation_token_rejects_expired_and_tampered_args(fake_workorder):
    args = {"productName": "Test", "planQuantity": 1}
    expired = tools.build_confirmation_token(
        "create_work_order", args, user_id="user-1", ttl_seconds=-5
    )
    result = asyncio_run(tools.execute_tool(
        "create_work_order", {**args, "confirmation_token": expired},
        confirmed=True, user_id="user-1",
    ))
    assert result["success"] is False
    assert fake_workorder == []

    valid = tools.build_confirmation_token("create_work_order", args, user_id="user-1")
    tampered = asyncio_run(tools.execute_tool(
        "create_work_order",
        {"productName": "Test", "planQuantity": 999, "confirmation_token": valid},
        confirmed=True, user_id="user-1",
    ))
    assert tampered["success"] is False
    assert fake_workorder == []


def asyncio_run(coro):
    return asyncio.run(coro)


# ---------------- Error sanitization ----------------

def test_upstream_request_errors_are_sanitized(monkeypatch):
    class BoomClient:
        def __init__(self, *args, **kwargs):
            pass

        def __enter__(self):
            return self

        def __exit__(self, *args):
            return False

        def request(self, *args, **kwargs):
            raise RuntimeError("secret internal detail http://10.0.0.1")

    monkeypatch.setattr(tools.httpx, "Client", BoomClient)
    result = tools._safe_request("GET", "http://internal:8085/secret")
    assert result["success"] is False
    assert "secret" not in result["error"]
    assert "10.0.0.1" not in result["error"]


def test_tool_exception_message_is_sanitized(monkeypatch):
    async def boom(**kwargs):
        raise RuntimeError("db password leaked")

    monkeypatch.setitem(tools.TOOL_DISPATCH, "list_devices", boom)
    result = asyncio_run(tools.execute_tool("list_devices", {}))
    assert result["success"] is False
    assert "leaked" not in result["error"]


# ---------------- Analysis service uses backend API (RBAC) ----------------

def test_energy_loads_device_through_backend_api(monkeypatch):
    def fake_safe_request(method, url, **kwargs):
        assert url.endswith("/dashboard/devices")
        return {
            "success": True,
            "data": {
                "code": 200,
                "data": [{
                    "deviceCode": "DEV-1", "deviceName": "CNC",
                    "deviceType": "CNC", "status": "ONLINE",
                    "temperature": 50.0, "speed": 8000,
                }],
            },
        }

    monkeypatch.setattr("src.services.analysis_service._safe_request", fake_safe_request)
    device = EnergyOptimizationService()._load_device("DEV-1")
    assert device["device_code"] == "DEV-1"
    assert device["temperature"] == 50.0
    assert device["speed"] == 8000


def test_spc_loads_spec_through_backend_api(monkeypatch):
    def fake_safe_request(method, url, params=None, **kwargs):
        if url.endswith("/process/template/page"):
            return {"success": True, "data": {"data": {"records": [{"id": 1}]}}}
        if url.endswith("/process/template/1/parameters"):
            return {
                "success": True,
                "data": {
                    "data": [{
                        "paramName": "温度", "paramValue": 80,
                        "minValue": 75, "maxValue": 85, "unit": "C",
                    }],
                },
            }
        return {"success": False, "error": "unexpected"}

    monkeypatch.setattr("src.services.analysis_service._safe_request", fake_safe_request)
    spec = SPCService()._load_spec("temperature")
    assert spec["lsl"] == 75.0
    assert spec["usl"] == 85.0
    assert spec["target"] == 80.0


# ---------------- Pickle model fallback disabled by default ----------------

def test_quality_pickle_fallback_disabled_by_default(tmp_path, monkeypatch):
    monkeypatch.delenv("AI_ALLOW_PICKLE_MODEL", raising=False)
    onnx = tmp_path / "quality_predict.onnx"
    (tmp_path / "quality_predict.pkl").write_bytes(pickle.dumps({"x": 1}))

    predictor = QualityPredictor(str(onnx))

    assert predictor.backend == "none"
    assert predictor.is_loaded is False


def test_production_pickle_fallback_disabled_by_default(tmp_path, monkeypatch):
    monkeypatch.delenv("AI_ALLOW_PICKLE_MODEL", raising=False)
    onnx = tmp_path / "output_predict.onnx"
    (tmp_path / "output_predict.pkl").write_bytes(pickle.dumps({"x": 1}))

    predictor = ProductionPredictor(str(onnx))

    assert predictor.backend == "none"
    assert predictor.is_loaded is False


def test_pickle_fallback_requires_explicit_opt_in(tmp_path, monkeypatch):
    monkeypatch.setenv("AI_ALLOW_PICKLE_MODEL", "true")
    onnx = tmp_path / "quality_predict.onnx"
    (tmp_path / "quality_predict.pkl").write_bytes(pickle.dumps({"x": 1}))

    predictor = QualityPredictor(str(onnx))

    assert predictor.backend == "pickle"
    assert predictor.is_loaded is True
