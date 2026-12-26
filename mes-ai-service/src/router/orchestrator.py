"""AI 方案编排路由（M4）— Scenario 生成 / 校验 / 仿真 / 评分 / 推荐 / 快照。

路由前缀 ``/orchestrator``（经网关 ``/api/ai/**`` StripPrefix=2 后即为
``/api/ai/orchestrator/...``）：
  POST /orchestrator/scenarios:generate
  GET  /orchestrator/runs
  GET  /orchestrator/runs/{runId}
  POST /orchestrator/runs/{runId}/approve

鉴权与其它路由一致：``app.py`` 以 ``Depends(verify_token)`` 全局挂载，
本路由额外要求 ``dashboard`` 权限（与 Agent / LLM 接口一致）。
"""
from __future__ import annotations

import logging
import os
import threading
from typing import Any, Dict, List, Optional

import yaml
from fastapi import APIRouter, Depends, HTTPException, Request
from pydantic import BaseModel, Field, field_validator

from src.orchestrator.errors import (
    LLMUnavailable,
    OrchestratorError,
    SimError,
    SimNotFound,
    SimRequestError,
    SimUnavailable,
    SimValidationFailed,
)
from src.orchestrator.orchestrator import ScenarioOrchestrator
from src.orchestrator.schema_gate import SchemaGate
from src.orchestrator.sim_client import SimClient
from src.security import require_permission, verify_token
from src.services import audit_store
from src.services.llm_service import get_llm_service

logger = logging.getLogger(__name__)

router = APIRouter(
    prefix="/orchestrator",
    tags=["AI 方案编排"],
    dependencies=[Depends(require_permission("dashboard"))],
)


def _load_config() -> Dict[str, Any]:
    config_path = os.path.join(os.path.dirname(__file__), "..", "..", "config.yaml")
    try:
        with open(config_path, "r", encoding="utf-8") as handle:
            loaded = yaml.safe_load(handle)
            return loaded if isinstance(loaded, dict) else {}
    except Exception:
        return {"llm": {"model": "glm-4-flash"}}


def build_default_orchestrator() -> ScenarioOrchestrator:
    """按配置构建默认编排器：可插拔 LLM provider + SimClient(SIM_SERVICE_URL) + SchemaGate。"""
    return ScenarioOrchestrator(
        llm=get_llm_service(_load_config()),
        sim=SimClient(),
        gate=SchemaGate(),
    )


_orchestrator: Optional[ScenarioOrchestrator] = None
_orchestrator_lock = threading.Lock()


def get_orchestrator() -> ScenarioOrchestrator:
    """FastAPI 依赖：进程级默认编排器单例（测试可通过 dependency_overrides 替换）。"""
    global _orchestrator
    if _orchestrator is None:
        with _orchestrator_lock:
            if _orchestrator is None:
                try:
                    _orchestrator = build_default_orchestrator()
                except OrchestratorError as exc:
                    raise HTTPException(status_code=exc.status_code, detail=str(exc)) from exc
    return _orchestrator


def reset_orchestrator() -> None:
    """关闭并清空默认编排器单例（测试或配置热更新时使用）。"""
    global _orchestrator
    with _orchestrator_lock:
        if _orchestrator is not None:
            try:
                _orchestrator.close()
            except Exception:  # pragma: no cover
                pass
        _orchestrator = None


def close_orchestrator() -> None:
    reset_orchestrator()


class GenerateScenarioRequest(BaseModel):
    model_config = {
        "json_schema_extra": {
            "example": {
                "goal": "为年产 10 万件传动轴设计一条机加线，两班制，交期 8 小时",
                "baseScenarioId": "scn_machining_cell",
                "variants": 2,
                "maxRounds": 3,
                "seeds": [101, 102, 103],
                "saveSnapshot": True,
            }
        }
    }

    goal: str = Field(..., min_length=1, max_length=2000, description="自然语言需求（只用于生成配置 JSON，不执行任何生成代码）")
    baseScenarioId: Optional[str] = Field(
        None, max_length=128, description="基础场景 ID；提供时 LLM 输出 JSON Patch，否则输出完整 Scenario v1"
    )
    variants: int = Field(2, ge=1, le=5, description="候选方案数量（1-5）")
    maxRounds: int = Field(3, ge=1, le=5, description="每个候选的 LLM 修复轮次上限（1-5）")
    seeds: Optional[List[int]] = Field(
        None, min_length=1, max_length=20, description="主候选运行种子；变体逐个按 +1009 偏移"
    )
    saveSnapshot: bool = Field(False, description="是否为推荐方案创建快照（标签 `AI <goal>`）")

    @field_validator("goal")
    @classmethod
    def _strip_goal(cls, value: str) -> str:
        stripped = (value or "").strip()
        if not stripped:
            raise ValueError("goal 不能为空")
        return stripped

    @field_validator("baseScenarioId", mode="before")
    @classmethod
    def _normalize_base_id(cls, value: Any) -> Any:
        if value is None:
            return None
        if not isinstance(value, str):
            raise ValueError("baseScenarioId 必须是字符串")
        stripped = value.strip()
        if not stripped:
            return None
        if len(stripped) > 128:
            raise ValueError("baseScenarioId 过长（最多 128 字符）")
        return stripped

    @field_validator("seeds", mode="before")
    @classmethod
    def _validate_seeds(cls, value: Any) -> Any:
        if value is None:
            return None
        if not isinstance(value, list):
            raise ValueError("seeds 必须是整数数组")
        cleaned: List[int] = []
        for item in value:
            if isinstance(item, bool) or not isinstance(item, int):
                raise ValueError("seeds 必须是非负整数数组")
            if item < 0 or item > 2_147_483_647:
                raise ValueError("seed 必须是 0 ~ 2147483647 之间的整数")
            cleaned.append(item)
        return cleaned


def _to_http_exception(exc: Exception) -> HTTPException:
    """把编排器异常映射为 HTTP 响应（SimUnavailable→503 / SimNotFound→404 / SimValidationFailed→422）。"""
    if isinstance(exc, SimUnavailable):
        return HTTPException(status_code=503, detail=str(exc))
    if isinstance(exc, SimNotFound):
        return HTTPException(status_code=404, detail=str(exc))
    if isinstance(exc, SimValidationFailed):
        return HTTPException(
            status_code=422, detail={"message": str(exc), "violations": exc.violations}
        )
    if isinstance(exc, SimRequestError):
        return HTTPException(status_code=502, detail=str(exc))
    if isinstance(exc, SimError):
        return HTTPException(status_code=502, detail=str(exc))
    if isinstance(exc, LLMUnavailable):
        return HTTPException(status_code=503, detail=str(exc))
    if isinstance(exc, ValueError):
        return HTTPException(status_code=422, detail=str(exc))
    return HTTPException(status_code=500, detail="编排服务内部错误，请稍后重试")


@router.post(
    "/scenarios:generate",
    summary="Generate and rank Scenario v1 candidates with AI orchestration",
    description=(
        "Runs the M4 orchestration loop: LLM produces configuration JSON (full Scenario v1 or RFC 6902 JSON Patch), "
        "the schema gate validates it, repair rounds feed schema/sim-rule errors back to the LLM, valid candidates are "
        "stored and simulated in virtual-path-sim, KPIs are compared and deterministically scored, and the recommended "
        "candidate is returned (optionally snapshotted as `AI <goal>`). Requires `dashboard`."
    ),
    responses={
        200: {
            "description": "Orchestration result",
            "content": {
                "application/json": {
                    "example": {
                        "runId": "orch-1a2b3c4d5e6f",
                        "goal": "为机加线增加一个缓冲工位",
                        "baseScenarioId": "scn_machining_cell",
                        "timestamp": "2026-12-25T08:00:00Z",
                        "steps": [
                            {"step": 1, "stepName": "load_base_scenario", "tool": "get_scenario",
                             "inputSummary": "{...}", "outputSummary": "...", "ok": True}
                        ],
                        "candidates": [
                            {"index": 0, "scenarioId": "scn_ai_xxx-phase1", "valid": True, "violations": [],
                             "runId": "run-1", "kpis": {"throughput": 120}, "score": 82.5, "rank": 1,
                             "notes": [], "fallback": False}
                        ],
                        "recommended": {"scenarioId": "scn_ai_xxx-phase1", "runId": "run-1", "score": 82.5, "rank": 1},
                        "recommendedScenarioId": "scn_ai_xxx-phase1",
                        "snapshot": None,
                        "traceRef": "data/orchestrator/runs/orch-1a2b3c4d5e6f.json",
                    }
                }
            },
        },
        404: {"description": "baseScenarioId not found in sim"},
        422: {"description": "Invalid request or sim rejected a scenario (violations included)"},
        503: {"description": "Sim service or LLM provider unavailable"},
    },
)
def generate_scenarios(
    request: GenerateScenarioRequest,
    orchestrator: ScenarioOrchestrator = Depends(get_orchestrator),
) -> Dict[str, Any]:
    """运行一次 AI 方案编排。"""
    try:
        return orchestrator.orchestrate(
            goal=request.goal,
            base_scenario_id=request.baseScenarioId,
            variants=request.variants,
            max_rounds=request.maxRounds,
            seeds=request.seeds,
            save_snapshot=request.saveSnapshot,
        )
    except HTTPException:
        raise
    except (
        SimUnavailable,
        SimNotFound,
        SimValidationFailed,
        SimRequestError,
        SimError,
        LLMUnavailable,
        ValueError,
    ) as exc:
        logger.warning("编排请求失败 [%s]: %s", type(exc).__name__, exc)
        raise _to_http_exception(exc) from exc
    except Exception as exc:  # pragma: no cover - 防御性兜底
        logger.exception("编排执行异常: %s", exc)
        raise HTTPException(status_code=500, detail="编排服务内部错误，请稍后重试") from exc


@router.get(
    "/runs",
    summary="List AI orchestration runs",
    description="Lists orchestration run summaries kept in memory or persisted under `data/orchestrator/runs/`. Requires `dashboard`.",
)
def list_orchestrator_runs(
    orchestrator: ScenarioOrchestrator = Depends(get_orchestrator),
) -> Dict[str, Any]:
    runs = orchestrator.list_runs()
    return {"success": True, "runs": runs, "total": len(runs)}


@router.get(
    "/runs/{runId}",
    summary="Get an AI orchestration run trace",
    description="Returns the full orchestration record (steps, candidates, KPIs, rank, recommended, approval fields, traceRef). Requires `dashboard`.",
)
def get_orchestrator_run(
    runId: str,
    orchestrator: ScenarioOrchestrator = Depends(get_orchestrator),
) -> Dict[str, Any]:
    record = orchestrator.get_run(runId)
    if record is None:
        raise HTTPException(status_code=404, detail="编排运行记录不存在")
    return record


def _actor_from_payload(payload: Dict[str, Any]) -> str:
    """从已校验的 JWT / API Token 载荷中提取审批人：username 优先，其次 sub，否则 unknown。"""
    for claim in ("username", "userName", "name", "preferred_username", "sub", "userId"):
        value = payload.get(claim)
        if isinstance(value, (str, int)) and not isinstance(value, bool) and str(value).strip():
            return str(value).strip()[:100]
    return "unknown"


def _audit_approval(
    *,
    run_id: str,
    actor: str,
    actor_user_id: Optional[str],
    result: str,
    detail: Dict[str, Any],
) -> None:
    """写入审计记录（best-effort：audit_store 内部吞掉日志/DB 异常，绝不阻断审批响应）。"""
    try:
        audit_store.write_audit_event(
            "ai.orchestrator.approve",
            result,
            resource_type="orchestrator_run",
            resource_id=run_id,
            actor_user_id=actor_user_id,
            actor_name=actor,
            actor_type="USER",
            detail=detail,
        )
    except Exception as exc:  # pragma: no cover - audit_store 自身已兜底
        logger.warning("记录编排审批审计事件失败: %s", exc)


@router.post(
    "/runs/{runId}/approve",
    summary="Approve an AI orchestration run",
    description=(
        "Marks the persisted orchestration trace as approved (`approved: true`, UTC ISO-8601 `approvedAt`, "
        "`approvedBy` from the authenticated caller's username/subject, or `unknown`), persists the trace JSON, "
        "emits a best-effort `ai.orchestrator.approve` audit event and returns the updated run summary. "
        "Re-approving keeps the first approver/time (idempotent); unknown runs return 404. Requires `dashboard`."
    ),
    responses={
        200: {"description": "Updated run summary"},
        404: {"description": "Unknown orchestrator run"},
    },
)
def approve_orchestrator_run(
    runId: str,
    request: Request,
    payload: Dict[str, Any] = Depends(verify_token),
    orchestrator: ScenarioOrchestrator = Depends(get_orchestrator),
) -> Dict[str, Any]:
    """审批通过一次 AI 编排运行（写入轨迹并记审计）。"""
    actor = _actor_from_payload(payload)
    actor_user_id = str(payload.get("sub") or "").strip() or None
    try:
        summary = orchestrator.approve_run(runId, approved_by=actor)
    except ValueError:
        summary = None
    except OSError as exc:
        logger.error("编排审批结果落盘失败 [%s]: %s", runId, exc)
        _audit_approval(
            run_id=runId,
            actor=actor,
            actor_user_id=actor_user_id,
            result="FAILURE",
            detail={"runId": runId, "error": "trace persist failed"},
        )
        raise HTTPException(status_code=500, detail="审批结果持久化失败，请稍后重试") from exc
    if summary is None:
        raise HTTPException(status_code=404, detail="编排运行记录不存在")
    _audit_approval(
        run_id=runId,
        actor=actor,
        actor_user_id=actor_user_id,
        result="SUCCESS",
        detail={
            "runId": runId,
            "goal": summary.get("goal"),
            "recommendedScenarioId": summary.get("recommendedScenarioId"),
            "approvedAt": summary.get("approvedAt"),
            "approvedBy": summary.get("approvedBy"),
            "client": getattr(getattr(request, "client", None), "host", None),
        },
    )
    return {"success": True, "run": summary}
