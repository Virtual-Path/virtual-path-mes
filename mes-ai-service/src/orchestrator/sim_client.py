"""虚拟路径仿真服务（virtual-path-sim）HTTP 客户端。

sim 原生 API 前缀为 ``/api/v1``（网关对外是 ``/api/sim/v1``，由网关 RewritePath 改写）：
  GET  /api/v1/health
  GET  /api/v1/scenarios                         -> ScenarioSummary[]
  POST /api/v1/scenarios                         -> 201 Scenario
  GET  /api/v1/scenarios/{scenarioId}            -> Scenario
  PUT  /api/v1/scenarios/{scenarioId}            -> Scenario
  POST /api/v1/scenarios/{scenarioId}/validate   -> ValidationResult
  POST /api/v1/validate                          -> ValidationResult（草稿，不落库）
  POST /api/v1/sim-runs                          -> {runId, status, kpis?, ...}
  GET  /api/v1/sim-runs/{runId}                  -> {runId, status, kpis?, ...}
  POST /api/v1/comparisons                       -> 对比结果
  POST /api/v1/scenarios/{scenarioId}/snapshots  -> 快照

错误映射（路由层再映射为 HTTP 响应）：
  - 连接失败 / 超时 / 5xx / 非法 JSON -> ``SimUnavailable`` (503)
  - 404                              -> ``SimNotFound`` (404)
  - 规则校验失败 / 400 / 422          -> ``SimValidationFailed`` (422，携带 violations)
  - 其他 4xx（如 409 冲突）           -> ``SimRequestError`` (502)
"""
from __future__ import annotations

import logging
import os
import time
from typing import Any, Dict, Iterable, List, Optional
from urllib.parse import quote

import httpx

from src.orchestrator.errors import (
    SimError,
    SimNotFound,
    SimRequestError,
    SimUnavailable,
    SimValidationFailed,
)

logger = logging.getLogger(__name__)

DEFAULT_SIM_URL = "http://localhost:8090"
DEFAULT_TIMEOUT_SECONDS = 30.0
DEFAULT_RUN_TIMEOUT_SECONDS = 60.0
DEFAULT_POLL_INTERVAL_SECONDS = 0.5

TERMINAL_RUN_STATUSES = frozenset(
    {"COMPLETED", "COMPLETE", "SUCCEEDED", "SUCCESS", "DONE", "FAILED", "ERROR", "CANCELLED", "CANCELED", "TIMEOUT"}
)


def _default_base_url() -> str:
    return (os.getenv("SIM_SERVICE_URL") or DEFAULT_SIM_URL).strip().rstrip("/") or DEFAULT_SIM_URL


def _safe_json(response: httpx.Response) -> Any:
    if not response.content:
        return None
    try:
        return response.json()
    except ValueError:
        return None


def _extract_error(body: Any) -> tuple[Optional[str], Optional[str], List[Dict[str, Any]]]:
    """从 sim 的 ``ApiError`` / ValidationResult 响应中提取 code、message、violations。"""
    if not isinstance(body, dict):
        return None, None, []
    code = body.get("error") or body.get("code")
    message = body.get("message") or body.get("detail")
    if isinstance(message, (dict, list)):
        message = str(message)
    violations: List[Dict[str, Any]] = []
    raw = body.get("violations")
    if isinstance(raw, list):
        violations = [v for v in raw if isinstance(v, dict)]
    if not violations:
        # 真实 sim 的 422 ScenarioInvalid 把 ValidationResult 放在 ``validation`` 字段里
        validation = body.get("validation")
        if isinstance(validation, dict) and isinstance(validation.get("violations"), list):
            violations = [v for v in validation["violations"] if isinstance(v, dict)]
    if not violations:
        details = body.get("details")
        if isinstance(details, list):
            for item in details:
                if isinstance(item, dict):
                    violations.append(
                        {
                            "code": str(item.get("code") or "SCHEMA_REJECTED"),
                            "severity": str(item.get("severity") or "error"),
                            "message": str(item.get("message") or item.get("detail") or item),
                        }
                    )
                else:
                    violations.append(
                        {
                            "code": str(code or "SCHEMA_REJECTED"),
                            "severity": "error",
                            "message": str(item),
                        }
                    )
    return (str(code) if code is not None else None), (str(message) if message is not None else None), violations


def _normalize_run(raw: Any) -> Dict[str, Any]:
    """规范化 sim 运行响应，统一产出标量 KPI 字典 ``kpis``。

    真实 virtual-path-sim 的 ``SimRunRecord`` 形如::

        {"runId": "run_…", "status": "COMPLETED", "seeds": [101, 102],
         "kpis": [<逐种子 SimKpi>, …],          # 列表：逐种子明细
         "aggregate": {<标量聚合 KPI>, "stations": [...], "warnings": [...]},
         "eventLogRefs": [{"seed": 101, "events": 3217, "file": "...", "href": "..."}]}

    编排/评分只需要一个 KPI 字典：优先 ``kpis`` 字典（旧式 fake/包装响应），其次真实 sim 的
    ``aggregate``，再其次 ``result.aggregate`` / ``result.kpis``；逐种子列表不会被当成 KPI 字典。
    """
    if not isinstance(raw, dict):
        raise SimUnavailable("仿真服务返回了无法识别的运行结果")
    data = dict(raw)
    nested = data.get("data")
    if isinstance(nested, dict):
        for key, value in nested.items():
            data.setdefault(key, value)
    run_id = data.get("runId") or data.get("id")
    if run_id is not None:
        data["runId"] = str(run_id)
    result = data.get("result") if isinstance(data.get("result"), dict) else {}
    aggregate = data.get("aggregate")
    if not isinstance(aggregate, dict):
        aggregate = result.get("aggregate") if isinstance(result.get("aggregate"), dict) else None
    if isinstance(aggregate, dict):
        data["aggregate"] = aggregate
    raw_kpis = data.get("kpis")
    kpis: Dict[str, Any] = {}
    if isinstance(raw_kpis, dict) and raw_kpis:
        kpis = raw_kpis
    elif isinstance(aggregate, dict):
        kpis = aggregate
    elif isinstance(result.get("kpis"), dict):
        kpis = result["kpis"]
    elif isinstance(raw_kpis, dict):
        kpis = raw_kpis
    elif isinstance(raw_kpis, list):
        # 兼容 [{key, value}] 形式的指标列表（逐种子 SimKpi 对象没有 key，不会误入）
        for item in raw_kpis:
            if isinstance(item, dict) and isinstance(item.get("key"), str) and "value" in item:
                kpis[item["key"]] = item["value"]
    data["kpis"] = kpis
    if not data.get("status") and data.get("state"):
        data["status"] = data["state"]
    return data


class SimClient:
    """virtual-path-sim 同步 HTTP 客户端（httpx，连接池复用）。"""

    def __init__(
        self,
        base_url: Optional[str] = None,
        *,
        timeout: float = DEFAULT_TIMEOUT_SECONDS,
        transport: Optional[httpx.BaseTransport] = None,
        client: Optional[httpx.Client] = None,
    ):
        resolved = (base_url or _default_base_url()).strip().rstrip("/")
        self.base_url = resolved or DEFAULT_SIM_URL
        if client is not None:
            self._client = client
            self._owns_client = False
        else:
            kwargs: Dict[str, Any] = {
                "base_url": self.base_url,
                "timeout": timeout,
                "trust_env": False,
            }
            if transport is not None:
                kwargs["transport"] = transport
            self._client = httpx.Client(**kwargs)
            self._owns_client = True

    # ---------- lifecycle ----------

    def close(self) -> None:
        if self._owns_client:
            try:
                self._client.close()
            except Exception as exc:  # pragma: no cover - 关闭失败不阻断
                logger.debug("关闭 sim httpx 客户端失败: %s", exc)

    def __enter__(self) -> "SimClient":
        return self

    def __exit__(self, *exc_info: Any) -> None:
        self.close()

    # ---------- low level ----------

    def _raise_for_status(self, response: httpx.Response, method: str, path: str, resource_label: Optional[str]) -> None:
        status = response.status_code
        code, message, violations = _extract_error(_safe_json(response))
        detail = " ".join(x for x in (code, message) if x) or f"{method} {path} -> HTTP {status}"
        if status == 404:
            label = resource_label or "仿真服务资源"
            raise SimNotFound(f"{label}不存在", resource_id=path, detail=detail, upstream_status=status)
        if status in (400, 422):
            if not violations:
                violations = [
                    {
                        "code": code or "SIM_REJECTED",
                        "severity": "error",
                        "message": message or f"sim rejected request (HTTP {status})",
                    }
                ]
            raise SimValidationFailed(
                message or "仿真服务拒绝了请求（Schema 或参数不合法）",
                violations=violations,
                detail=detail,
                upstream_status=status,
            )
        if status >= 500:
            raise SimUnavailable(
                f"仿真服务暂不可用（HTTP {status}）", detail=detail, upstream_status=status
            )
        raise SimRequestError(
            f"仿真服务拒绝了请求（HTTP {status}）", detail=detail, upstream_status=status
        )

    def _request(
        self,
        method: str,
        path: str,
        *,
        json_body: Any = None,
        params: Optional[Dict[str, Any]] = None,
        resource_label: Optional[str] = None,
    ) -> Any:
        kwargs: Dict[str, Any] = {}
        if json_body is not None:
            kwargs["json"] = json_body
        if params:
            kwargs["params"] = params
        try:
            response = self._client.request(method, path, **kwargs)
        except httpx.TimeoutException as exc:
            logger.warning("sim 请求超时: %s %s", method, path)
            raise SimUnavailable("仿真服务响应超时", detail=str(exc)) from exc
        except httpx.HTTPError as exc:
            logger.warning("sim 请求失败: %s %s: %s", method, path, exc)
            raise SimUnavailable("无法连接仿真服务", detail=str(exc)) from exc
        if response.status_code >= 400:
            self._raise_for_status(response, method, path, resource_label)
        if response.status_code == 204 or not response.content:
            return None
        try:
            return response.json()
        except ValueError as exc:
            raise SimUnavailable(
                "仿真服务返回了非 JSON 响应", detail=f"{method} {path} HTTP {response.status_code}"
            ) from exc

    # ---------- scenarios / validation ----------

    def health(self) -> Dict[str, Any]:
        data = self._request("GET", "/api/v1/health")
        return data if isinstance(data, dict) else {"status": data}

    def list_scenarios(self) -> List[Any]:
        data = self._request("GET", "/api/v1/scenarios")
        if isinstance(data, list):
            return data
        if isinstance(data, dict):
            for key in ("items", "data", "content", "scenarios"):
                value = data.get(key)
                if isinstance(value, list):
                    return value
        return []

    def get_scenario(self, scenario_id: str) -> Dict[str, Any]:
        sid = quote(str(scenario_id), safe="")
        data = self._request(
            "GET", f"/api/v1/scenarios/{sid}", resource_label=f"场景 {scenario_id} "
        )
        if not isinstance(data, dict):
            raise SimUnavailable("仿真服务返回了无法识别的场景数据")
        return data

    def create_scenario(self, scenario: Dict[str, Any]) -> Dict[str, Any]:
        data = self._request("POST", "/api/v1/scenarios", json_body=scenario)
        if not isinstance(data, dict):
            raise SimUnavailable("仿真服务返回了无法识别的场景数据")
        return data

    def update_scenario(self, scenario_id: str, scenario: Dict[str, Any]) -> Dict[str, Any]:
        sid = quote(str(scenario_id), safe="")
        data = self._request(
            "PUT",
            f"/api/v1/scenarios/{sid}",
            json_body=scenario,
            resource_label=f"场景 {scenario_id} ",
        )
        if not isinstance(data, dict):
            raise SimUnavailable("仿真服务返回了无法识别的场景数据")
        return data

    def validate_stored(self, scenario_id: str, *, raise_on_invalid: bool = True) -> Dict[str, Any]:
        sid = quote(str(scenario_id), safe="")
        data = self._request(
            "POST",
            f"/api/v1/scenarios/{sid}/validate",
            resource_label=f"场景 {scenario_id} ",
        )
        return self._handle_validation_result(data, raise_on_invalid=raise_on_invalid)

    def validate_draft(self, scenario: Dict[str, Any], *, raise_on_invalid: bool = True) -> Dict[str, Any]:
        data = self._request("POST", "/api/v1/validate", json_body=scenario)
        return self._handle_validation_result(data, raise_on_invalid=raise_on_invalid)

    @staticmethod
    def _handle_validation_result(data: Any, *, raise_on_invalid: bool) -> Dict[str, Any]:
        if not isinstance(data, dict):
            raise SimUnavailable("仿真服务返回了无法识别的校验结果")
        if raise_on_invalid and data.get("valid") is False:
            violations = [v for v in (data.get("violations") or []) if isinstance(v, dict)]
            raise SimValidationFailed(
                "方案未通过仿真规则校验",
                violations=violations,
                result=data,
                upstream_status=200,
            )
        return data

    # ---------- simulation runs ----------

    def run_simulation(
        self,
        scenario_id: str,
        seeds: Optional[Iterable[int]] = None,
        detail: Optional[str] = None,
        *,
        wait: bool = True,
        poll_interval: Optional[float] = None,
        timeout: Optional[float] = None,
    ) -> Dict[str, Any]:
        """提交仿真运行；若响应未带 KPI 且运行未结束，则按 runId 轮询直到完成或超时。"""
        payload: Dict[str, Any] = {"scenarioId": scenario_id}
        if seeds is not None:
            payload["seeds"] = [int(s) for s in seeds]
        if detail is not None:
            payload["detail"] = detail
        raw = self._request("POST", "/api/v1/sim-runs", json_body=payload)
        run = _normalize_run(raw)
        run_id = run.get("runId")
        if not run_id:
            raise SimUnavailable("仿真服务响应缺少 runId")
        if not wait:
            return run
        status = str(run.get("status") or "").upper()
        if run.get("kpis") or status in TERMINAL_RUN_STATUSES:
            return run
        wait_timeout = (
            timeout
            if timeout is not None
            else float(os.getenv("SIM_RUN_TIMEOUT_SECONDS", str(DEFAULT_RUN_TIMEOUT_SECONDS)) or DEFAULT_RUN_TIMEOUT_SECONDS)
        )
        interval = (
            poll_interval
            if poll_interval is not None
            else float(os.getenv("SIM_POLL_INTERVAL_SECONDS", str(DEFAULT_POLL_INTERVAL_SECONDS)) or DEFAULT_POLL_INTERVAL_SECONDS)
        )
        deadline = time.monotonic() + max(0.0, wait_timeout)
        while time.monotonic() < deadline:
            if interval > 0:
                time.sleep(interval)
            latest = self.get_run(run_id)
            latest.setdefault("runId", run_id)
            run = latest
            status = str(run.get("status") or "").upper()
            if run.get("kpis") or status in TERMINAL_RUN_STATUSES:
                return run
        logger.warning("等待仿真运行 %s 完成超时（%.1fs），返回最后一次状态", run_id, wait_timeout)
        run["pollTimedOut"] = True
        return run

    def get_run(self, run_id: str) -> Dict[str, Any]:
        rid = quote(str(run_id), safe="")
        data = self._request("GET", f"/api/v1/sim-runs/{rid}", resource_label=f"仿真运行 {run_id} ")
        run = _normalize_run(data)
        run.setdefault("runId", str(run_id))
        return run

    def compare_runs(self, run_ids: Iterable[str]) -> Dict[str, Any]:
        ids = [str(run_id) for run_id in run_ids]
        data = self._request("POST", "/api/v1/comparisons", json_body={"runIds": ids})
        return data if isinstance(data, dict) else {"comparison": data, "runIds": ids}

    # ---------- snapshots ----------

    def create_snapshot(
        self, scenario_id: str, label: str, run_ids: Optional[Iterable[str]] = None
    ) -> Dict[str, Any]:
        sid = quote(str(scenario_id), safe="")
        payload: Dict[str, Any] = {"label": label}
        if run_ids:
            payload["runIds"] = [str(run_id) for run_id in run_ids]
        data = self._request(
            "POST",
            f"/api/v1/scenarios/{sid}/snapshots",
            json_body=payload,
            resource_label=f"场景 {scenario_id} ",
        )
        if not isinstance(data, dict):
            raise SimUnavailable("仿真服务返回了无法识别的快照数据")
        return data

    def list_snapshots(self, scenario_id: str) -> List[Any]:
        sid = quote(str(scenario_id), safe="")
        data = self._request(
            "GET", f"/api/v1/scenarios/{sid}/snapshots", resource_label=f"场景 {scenario_id} "
        )
        if isinstance(data, list):
            return data
        if isinstance(data, dict):
            for key in ("items", "data", "snapshots"):
                value = data.get(key)
                if isinstance(value, list):
                    return value
        return []
