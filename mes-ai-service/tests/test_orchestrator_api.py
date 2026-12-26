"""编排 REST 路由测试（TestClient + 真实 JWT 鉴权链 + 依赖覆盖编排器）。"""
import base64
import hashlib
import hmac
import json
import time
from datetime import datetime
from types import SimpleNamespace

import pytest
from fastapi.testclient import TestClient

from src.orchestrator.orchestrator import ScenarioOrchestrator
from src.orchestrator.schema_gate import SchemaGate
from src.router.orchestrator import _actor_from_payload
from src.services.llm_service import LLmService
from tests.orchestrator_fakes import FakeSim, load_example

SECRET = "unit-test-jwt-secret-value-0123456789"

ADMIN_AUTH = {
    "user_id": 1,
    "status": 1,
    "deleted": 0,
    "token_version": 0,
    "role": "ADMIN",
    "permissions": set(),
}


def _b64(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode()


def make_token(payload: dict, secret: str = SECRET) -> str:
    header = {"alg": "HS256", "typ": "JWT"}
    head = _b64(json.dumps(header).encode())
    body = _b64(json.dumps(payload).encode())
    signature = hmac.new(secret.encode(), f"{head}.{body}".encode(), hashlib.sha256).digest()
    return f"{head}.{body}.{_b64(signature)}"


def auth_headers(payload: dict = None) -> dict:
    payload = payload or {
        "sub": "1",
        "username": "admin",
        "role": "ADMIN",
        "exp": time.time() + 3600,
        "tokenVersion": 0,
    }
    return {"Authorization": f"Bearer {make_token(payload)}"}


@pytest.fixture
def api_factory(monkeypatch, tmp_path):
    """Build an app via create_app() with real auth chain and an overridden orchestrator."""
    created_orchestrators = []

    def _build(*, sim=None, llm=None, gate=None):
        monkeypatch.setenv("JWT_SECRET", SECRET)
        # 阻断根目录 .env 里的真实连接配置（load_project_env 不覆盖已存在变量）
        monkeypatch.setenv("MYSQL_PASSWORD", "")
        monkeypatch.setenv("ZHIPU_API_KEY", "")
        monkeypatch.delenv("JWT_ISSUER", raising=False)
        monkeypatch.delenv("JWT_AUDIENCE", raising=False)
        monkeypatch.delenv("LLM_PROVIDER", raising=False)
        monkeypatch.delenv("SIM_CONTRACTS_DIR", raising=False)
        monkeypatch.delenv("ORCHESTRATOR_DATA_DIR", raising=False)

        from src.services.redis_store import redis_store

        monkeypatch.setattr(redis_store, "enabled", False)
        monkeypatch.setattr(redis_store, "client", None)
        monkeypatch.setattr("src.security.load_user_auth", lambda uid: dict(ADMIN_AUTH))
        # 测试不连接真实 MySQL：审批审计事件记录到内存列表
        audit_calls = []
        monkeypatch.setattr(
            "src.services.audit_store.write_audit_event",
            lambda action, result, **kwargs: audit_calls.append({"action": action, "result": result, **kwargs}),
        )
        # 测试不连接真实 MySQL：src/__init__.py 在导入时已加载根目录 .env
        monkeypatch.setattr("src.app.init_db", lambda: None)

        from src.app import create_app
        from src.router.orchestrator import get_orchestrator

        app = create_app()
        fake = sim if sim is not None else FakeSim()
        orchestrator = ScenarioOrchestrator(
            llm=llm if llm is not None else LLmService({"llm": {"provider": "mock"}}),
            sim=fake.make_client(),
            gate=gate or SchemaGate(),
            data_dir=tmp_path / "data",
        )
        created_orchestrators.append(orchestrator)
        app.dependency_overrides[get_orchestrator] = lambda: orchestrator
        client = TestClient(app)
        return SimpleNamespace(
            app=app, client=client, fake=fake, orchestrator=orchestrator, audit_calls=audit_calls
        )

    yield _build
    for orchestrator in created_orchestrators:
        orchestrator.close()


# ---------------------------------------------------------------------------
# Auth & validation
# ---------------------------------------------------------------------------


def test_generate_requires_valid_jwt(api_factory):
    env = api_factory()
    response = env.client.post("/orchestrator/scenarios:generate", json={"goal": "生成检测线"})
    assert response.status_code == 401

    bad = env.client.post(
        "/orchestrator/scenarios:generate",
        json={"goal": "生成检测线"},
        headers={"Authorization": "Bearer not-a-jwt"},
    )
    assert bad.status_code == 401

    wrong_secret = env.client.post(
        "/orchestrator/scenarios:generate",
        json={"goal": "生成检测线"},
        headers=auth_headers(
            {"sub": "1", "exp": time.time() + 3600, "tokenVersion": 0}
        )
        | {"Authorization": "Bearer " + make_token({"sub": "1", "exp": time.time() + 3600, "tokenVersion": 0}, secret="another-secret-value-0123456789abcd")},
    )
    assert wrong_secret.status_code == 401

    # 未认证请求不应触达编排器
    assert env.fake.requests == []
    assert env.client.get("/orchestrator/runs").status_code == 401
    assert env.client.get("/orchestrator/runs/orch-x").status_code == 401


@pytest.mark.parametrize(
    "body",
    [
        {"goal": ""},
        {"goal": "   "},
        {"goal": "x" * 2001},
        {"goal": "生成检测线", "variants": 0},
        {"goal": "生成检测线", "variants": 6},
        {"goal": "生成检测线", "maxRounds": 0},
        {"goal": "生成检测线", "maxRounds": 6},
        {"goal": "生成检测线", "seeds": []},
        {"goal": "生成检测线", "seeds": [-1]},
        {"goal": "生成检测线", "seeds": ["a"]},
        {"goal": "生成检测线", "baseScenarioId": "s" * 129},
    ],
)
def test_generate_request_validation_returns_422(api_factory, body):
    env = api_factory()
    response = env.client.post("/orchestrator/scenarios:generate", json=body, headers=auth_headers())
    assert response.status_code == 422
    assert env.fake.requests == []


def test_permission_denied_for_non_admin_without_dashboard(api_factory, monkeypatch):
    env = api_factory()
    monkeypatch.setattr(
        "src.security.load_user_auth",
        lambda uid: {"user_id": 2, "status": 1, "deleted": 0, "token_version": 0, "role": "USER", "permissions": {"basic:view"}},
    )
    response = env.client.post(
        "/orchestrator/scenarios:generate",
        json={"goal": "生成检测线"},
        headers=auth_headers({"sub": "2", "exp": time.time() + 3600, "tokenVersion": 0}),
    )
    assert response.status_code == 403
    assert env.fake.requests == []


# ---------------------------------------------------------------------------
# Happy path & run queries
# ---------------------------------------------------------------------------


def test_generate_endpoint_happy_path_and_run_queries(api_factory):
    env = api_factory()
    response = env.client.post(
        "/orchestrator/scenarios:generate",
        json={
            "goal": "提升检测线产能",
            "variants": 2,
            "maxRounds": 2,
            "seeds": [5, 6],
            "saveSnapshot": True,
        },
        headers=auth_headers(),
    )
    assert response.status_code == 200, response.text
    result = response.json()

    assert result["runId"].startswith("orch-")
    assert result["goal"] == "提升检测线产能"
    assert len(result["candidates"]) == 2
    assert all(c["valid"] and c["runId"] for c in result["candidates"])
    assert len({c["scenarioId"] for c in result["candidates"]}) == 2
    assert result["recommended"] is not None
    assert result["recommendedScenarioId"] == result["recommended"]["scenarioId"]
    assert result["snapshot"]["label"] == "AI 提升检测线产能"
    assert result["traceRef"] == f"data/orchestrator/runs/{result['runId']}.json"
    assert all(step["ok"] for step in result["steps"])

    run_bodies = [r["body"] for r in env.fake.requests_for("POST", "/api/v1/sim-runs")]
    assert [b["seeds"] for b in run_bodies] == [[5, 6], [5 + 1009, 6 + 1009]]
    assert env.fake.snapshots[0]["label"] == "AI 提升检测线产能"
    assert env.fake.snapshots[0]["scenarioId"] == result["recommendedScenarioId"]

    listed = env.client.get("/orchestrator/runs", headers=auth_headers())
    assert listed.status_code == 200
    payload = listed.json()
    assert payload["success"] is True and payload["total"] == 1
    summary = payload["runs"][0]
    assert summary["runId"] == result["runId"]
    assert summary["goal"] == "提升检测线产能"
    assert summary["candidateCount"] == 2 and summary["validCandidateCount"] == 2
    assert summary["recommendedScenarioId"] == result["recommendedScenarioId"]
    assert summary["recommendedScore"] == result["recommended"]["score"]
    assert summary["traceRef"] == result["traceRef"]

    detail = env.client.get(f"/orchestrator/runs/{result['runId']}", headers=auth_headers())
    assert detail.status_code == 200
    record = detail.json()
    assert record["runId"] == result["runId"]
    assert record["steps"] == result["steps"]
    assert record["candidates"] == result["candidates"]
    assert record["recommended"] == result["recommended"]
    assert record["baseScenarioId"] is None

    missing = env.client.get("/orchestrator/runs/orch-doesnotexist", headers=auth_headers())
    assert missing.status_code == 404


def test_generate_endpoint_patch_mode_with_base_scenario(api_factory):
    base = load_example("scenario-machining.json")
    env = api_factory(sim=FakeSim(initial_scenarios=[base]))
    response = env.client.post(
        "/orchestrator/scenarios:generate",
        json={
            "goal": "调整机加线节拍",
            "baseScenarioId": "scn_machining_cell",
            "variants": 2,
            "maxRounds": 1,
        },
        headers=auth_headers(),
    )
    assert response.status_code == 200, response.text
    result = response.json()
    assert result["baseScenarioId"] == "scn_machining_cell"
    assert [c["valid"] for c in result["candidates"]] == [True, True]
    assert result["candidates"][0]["scenarioId"].startswith("scn_machining_cell-")
    assert result["snapshot"] is None  # saveSnapshot 默认 false
    assert env.fake.scenarios["scn_machining_cell"]["name"] == base["name"]
    stored = env.fake.scenarios[result["candidates"][0]["scenarioId"]]
    assert stored["name"] == "AI 方案：调整机加线节拍"


# ---------------------------------------------------------------------------
# Error mapping
# ---------------------------------------------------------------------------


def test_generate_sim_unavailable_returns_503(api_factory):
    env = api_factory(sim=FakeSim(down=True))
    response = env.client.post(
        "/orchestrator/scenarios:generate",
        json={"goal": "生成检测线", "variants": 1},
        headers=auth_headers(),
    )
    assert response.status_code == 503
    assert "仿真服务" in response.json()["detail"]


def test_generate_missing_base_scenario_returns_404(api_factory):
    env = api_factory()
    response = env.client.post(
        "/orchestrator/scenarios:generate",
        json={"goal": "修改基础方案", "baseScenarioId": "scn_missing", "variants": 1},
        headers=auth_headers(),
    )
    assert response.status_code == 404
    assert "场景" in response.json()["detail"]


def test_generate_sim_rejection_returns_422_with_violations(api_factory):
    rejection = {
        "status": 422,
        "error": "SCENARIO_REJECTED",
        "message": "sim rejected scenario payload",
        "violations": [
            {
                "code": "DUPLICATE_ID",
                "severity": "error",
                "entityIds": ["st_20"],
                "message": "Duplicate station id st_20.",
                "fixHint": "Rename one of the duplicate stations.",
            }
        ],
    }
    env = api_factory(sim=FakeSim(create_rejection=rejection))
    response = env.client.post(
        "/orchestrator/scenarios:generate",
        json={"goal": "生成检测线", "variants": 1},
        headers=auth_headers(),
    )
    assert response.status_code == 422
    detail = response.json()["detail"]
    assert detail["message"] == "sim rejected scenario payload"
    assert detail["violations"][0]["code"] == "DUPLICATE_ID"
    assert detail["violations"][0]["fixHint"].startswith("Rename")


def test_generate_llm_unavailable_returns_503(api_factory):
    env = api_factory(llm=LLmService({"llm": {"provider": "none"}}))
    response = env.client.post(
        "/orchestrator/scenarios:generate",
        json={"goal": "生成检测线"},
        headers=auth_headers(),
    )
    assert response.status_code == 503
    assert "大模型" in response.json()["detail"]
    assert env.fake.requests == []


def test_routes_are_registered_on_app(api_factory):
    env = api_factory()
    # Probe through the real auth dependency instead of introspecting app.routes:
    # registered routes answer 401 without a token, missing ones 404. This does not
    # depend on how the installed FastAPI/Starlette version flattens app.routes.
    probes = [
        ("post", "/orchestrator/scenarios:generate", {"goal": "probe"}),
        ("get", "/orchestrator/runs", None),
        ("get", "/orchestrator/runs/does-not-exist", None),
        ("post", "/orchestrator/runs/does-not-exist/approve", {}),
    ]
    for method, path, body in probes:
        response = getattr(env.client, method)(path, json=body) if body is not None else getattr(env.client, method)(path)
        assert response.status_code == 401, f"{method.upper()} {path} -> {response.status_code}"


# ---------------------------------------------------------------------------
# Approval
# ---------------------------------------------------------------------------


def test_approve_endpoint_updates_trace_returns_summary_and_emits_audit(api_factory):
    env = api_factory()
    generated = env.client.post(
        "/orchestrator/scenarios:generate",
        json={"goal": "审批流程验证", "variants": 1, "maxRounds": 1},
        headers=auth_headers(),
    )
    assert generated.status_code == 200, generated.text
    run_id = generated.json()["runId"]

    response = env.client.post(f"/orchestrator/runs/{run_id}/approve", headers=auth_headers())
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["success"] is True
    summary = body["run"]
    assert summary["runId"] == run_id
    assert summary["goal"] == "审批流程验证"
    assert summary["approved"] is True
    assert summary["approvedBy"] == "admin"
    assert summary["approvedAt"].endswith("Z")
    datetime.strptime(summary["approvedAt"], "%Y-%m-%dT%H:%M:%SZ")
    assert summary["candidateCount"] == 1 and summary["validCandidateCount"] == 1
    assert summary["traceRef"] == f"data/orchestrator/runs/{run_id}.json"

    # 轨迹 JSON 已落盘更新；GET run / list runs 都能看到审批字段
    trace_file = env.orchestrator.store.trace_path(run_id)
    persisted = json.loads(trace_file.read_text(encoding="utf-8"))
    assert persisted["approved"] is True
    assert persisted["approvedBy"] == "admin"
    assert persisted["approvedAt"] == summary["approvedAt"]

    detail = env.client.get(f"/orchestrator/runs/{run_id}", headers=auth_headers())
    assert detail.status_code == 200
    assert detail.json()["approved"] is True
    assert detail.json()["approvedAt"] == summary["approvedAt"]

    listed = env.client.get("/orchestrator/runs", headers=auth_headers()).json()["runs"]
    assert listed[0]["runId"] == run_id and listed[0]["approved"] is True
    assert listed[0]["approvedBy"] == "admin"

    # 审计记录（best-effort write_audit_event）在审批成功后发出
    assert len(env.audit_calls) == 1
    audit = env.audit_calls[0]
    assert audit["action"] == "ai.orchestrator.approve"
    assert audit["result"] == "SUCCESS"
    assert audit["resource_type"] == "orchestrator_run"
    assert audit["resource_id"] == run_id
    assert audit["actor_user_id"] == "1"
    assert audit["actor_name"] == "admin"
    assert audit["detail"]["recommendedScenarioId"] == summary["recommendedScenarioId"]

    # 幂等：其他人再次审批不会覆盖首次审批人与时间，但仍返回 200 和当前摘要
    other_headers = auth_headers(
        {"sub": "2", "username": "reviewer", "exp": time.time() + 3600, "tokenVersion": 0}
    )
    second = env.client.post(f"/orchestrator/runs/{run_id}/approve", headers=other_headers)
    assert second.status_code == 200
    assert second.json()["run"]["approvedBy"] == "admin"
    assert second.json()["run"]["approvedAt"] == summary["approvedAt"]
    persisted_after = json.loads(trace_file.read_text(encoding="utf-8"))
    assert persisted_after["approvedBy"] == "admin"
    assert len(env.audit_calls) == 2
    assert env.audit_calls[1]["actor_name"] == "reviewer"


def test_approve_endpoint_unknown_run_returns_404(api_factory):
    env = api_factory()
    response = env.client.post("/orchestrator/runs/orch-doesnotexist/approve", headers=auth_headers())
    assert response.status_code == 404
    assert "不存在" in response.json()["detail"]
    assert env.audit_calls == []


def test_approve_endpoint_requires_auth_and_dashboard_permission(api_factory, monkeypatch):
    env = api_factory()
    assert env.client.post("/orchestrator/runs/orch-x/approve").status_code == 401
    assert env.client.post("/orchestrator/runs/orch-x/approve", headers={"Authorization": "Bearer bad"}).status_code == 401

    monkeypatch.setattr(
        "src.security.load_user_auth",
        lambda uid: {"user_id": 2, "status": 1, "deleted": 0, "token_version": 0, "role": "USER", "permissions": {"basic:view"}},
    )
    denied = env.client.post(
        "/orchestrator/runs/orch-x/approve",
        headers=auth_headers({"sub": "2", "exp": time.time() + 3600, "tokenVersion": 0}),
    )
    assert denied.status_code == 403
    assert env.audit_calls == []


def test_approve_actor_falls_back_to_sub_or_unknown():
    assert _actor_from_payload({"username": "alice", "sub": "7"}) == "alice"
    assert _actor_from_payload({"userName": "bob", "sub": "8"}) == "bob"
    assert _actor_from_payload({"sub": "9"}) == "9"
    assert _actor_from_payload({"sub": "  "}) == "unknown"
    assert _actor_from_payload({}) == "unknown"
    assert _actor_from_payload({"username": "x" * 200}) == "x" * 100
