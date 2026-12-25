"""Shared fakes for orchestrator tests: in-memory virtual-path-sim + scripted LLM."""
from __future__ import annotations

import copy
import json
import re
from pathlib import Path
from typing import Any, Callable, Dict, Iterable, List, Optional
from urllib.parse import unquote

import httpx

CONTRACTS_DIR = Path(__file__).resolve().parents[2] / "contracts" / "sim"
EXAMPLES_DIR = CONTRACTS_DIR / "examples"


def load_example(name: str = "scenario-inspection-line.json") -> Dict[str, Any]:
    return json.loads((EXAMPLES_DIR / name).read_text(encoding="utf-8"))


def default_kpi_fn(scenario: Dict[str, Any], seeds: List[int]) -> Dict[str, Any]:
    """Deterministic KPI generator; variants (name contains 变体 / id _v2) are a bit faster.

    Ignores scenarioId/metadata so the same mock candidate scored in two different orchestration
    runs (different stored-id suffixes) still gets identical KPIs.
    """
    stable_view = {
        key: value for key, value in scenario.items() if key not in ("scenarioId", "metadata")
    }
    text = json.dumps(stable_view, ensure_ascii=False, sort_keys=True)
    digest = sum(ord(ch) for ch in text) % 97
    variant_bonus = 12.0 if ("变体" in str(scenario.get("name") or "") or "_v" in str(scenario.get("scenarioId") or "")) else 0.0
    return {
        "throughput": round(100.0 + variant_bonus + (sum(seeds) % 11) + digest % 5, 2),
        "onTimeDeliveryRate": 0.92 if variant_bonus else 0.88,
        "oee": 0.81 if variant_bonus else 0.78,
        "avgLeadTime": 1600 - (sum(seeds) % 50),
        "scrapRate": 0.015 if variant_bonus else 0.02,
    }


class FakeSim:
    """In-memory fake of the virtual-path-sim REST API used through httpx.MockTransport."""

    def __init__(
        self,
        *,
        kpi_fn: Optional[Callable[[Dict[str, Any], List[int]], Dict[str, Any]]] = None,
        validator: Optional[Callable[[Dict[str, Any]], Dict[str, Any]]] = None,
        initial_scenarios: Optional[Iterable[Dict[str, Any]]] = None,
        down: bool = False,
        create_rejection: Optional[Dict[str, Any]] = None,
        real_run_shape: bool = False,
    ):
        self.scenarios: Dict[str, Dict[str, Any]] = {
            s["scenarioId"]: copy.deepcopy(s) for s in (initial_scenarios or [])
        }
        self.runs: Dict[str, Dict[str, Any]] = {}
        self.comparisons: List[Dict[str, Any]] = []
        self.snapshots: List[Dict[str, Any]] = []
        self.requests: List[Dict[str, Any]] = []
        self.validation_calls: List[Dict[str, Any]] = []
        self.down = down
        self.create_rejection = create_rejection
        # True 时 /sim-runs 返回真实 virtual-path-sim 的 SimRunRecord 形状：
        # kpis 为逐种子列表，aggregate 为标量聚合（含 stations[].oee 与 warnings）。
        self.real_run_shape = real_run_shape
        self.kpi_fn = kpi_fn or default_kpi_fn
        self.validator = validator or (lambda scenario: {"valid": True, "violations": []})
        self._run_seq = 0
        self._snap_seq = 0
        self.transport = httpx.MockTransport(self.handler)

    def make_client(self):
        from src.orchestrator.sim_client import SimClient

        return SimClient(base_url="http://sim.test", transport=self.transport)

    # ---- helpers ----

    @staticmethod
    def _not_found(code: str, message: str) -> httpx.Response:
        return httpx.Response(404, json={"error": code, "message": message})

    def _validate(self, kind: str, scenario: Dict[str, Any]) -> httpx.Response:
        raw = self.validator(copy.deepcopy(scenario)) or {}
        violations = list(raw.get("violations") or [])
        errors = sum(1 for v in violations if str(v.get("severity", "error")).lower() == "error")
        warnings = sum(1 for v in violations if str(v.get("severity", "")).lower() == "warning")
        infos = sum(1 for v in violations if str(v.get("severity", "")).lower() == "info")
        valid = raw["valid"] if "valid" in raw else errors == 0
        payload = {
            "schemaVersion": "1.0",
            "scenarioId": scenario.get("scenarioId") if isinstance(scenario, dict) else None,
            "valid": bool(valid),
            "violations": violations,
            "summary": {"errors": errors, "warnings": warnings, "infos": infos},
        }
        self.validation_calls.append({"kind": kind, "scenario": copy.deepcopy(scenario), "result": payload})
        return httpx.Response(200, json=payload)

    def draft_validation_calls(self) -> List[Dict[str, Any]]:
        return [c for c in self.validation_calls if c["kind"] == "draft"]

    def requests_for(self, method: str, path: str) -> List[Dict[str, Any]]:
        return [r for r in self.requests if r["method"] == method and r["path"] == path]

    # ---- httpx.MockTransport handler ----

    def handler(self, request: httpx.Request) -> httpx.Response:
        body: Any = None
        if request.content:
            try:
                body = json.loads(request.content.decode("utf-8"))
            except ValueError:
                body = None
        self.requests.append(
            {"method": request.method, "path": request.url.path, "body": copy.deepcopy(body)}
        )
        if self.down:
            raise httpx.ConnectError("sim is down", request=request)

        method = request.method
        path = request.url.path

        if method == "GET" and path == "/api/v1/health":
            return httpx.Response(200, json={"status": "UP", "service": "virtual-path-sim", "schemaVersion": "1.0"})

        if method == "GET" and path == "/api/v1/scenarios":
            return httpx.Response(
                200,
                json=[
                    {"scenarioId": s["scenarioId"], "name": s.get("name")} for s in self.scenarios.values()
                ],
            )

        if method == "POST" and path == "/api/v1/scenarios":
            if self.create_rejection:
                status = int(self.create_rejection.get("status", 422))
                payload = {k: v for k, v in self.create_rejection.items() if k != "status"}
                return httpx.Response(status, json=payload)
            if not isinstance(body, dict) or not body.get("scenarioId"):
                return httpx.Response(
                    400,
                    json={"error": "VALIDATION_FAILED", "message": "bad scenario", "details": ["scenarioId is required"]},
                )
            sid = body["scenarioId"]
            if sid in self.scenarios:
                return httpx.Response(
                    409, json={"error": "SCENARIO_ALREADY_EXISTS", "message": f"Scenario {sid} already exists"}
                )
            self.scenarios[sid] = copy.deepcopy(body)
            return httpx.Response(201, json=copy.deepcopy(body))

        match = re.fullmatch(r"/api/v1/scenarios/([^/]+)/validate", path)
        if method == "POST" and match:
            sid = unquote(match.group(1))
            scenario = self.scenarios.get(sid)
            if scenario is None:
                return self._not_found("SCENARIO_NOT_FOUND", f"Scenario {sid} not found")
            return self._validate("stored", scenario)

        match = re.fullmatch(r"/api/v1/scenarios/([^/]+)/snapshots", path)
        if match:
            sid = unquote(match.group(1))
            if sid not in self.scenarios:
                return self._not_found("SCENARIO_NOT_FOUND", f"Scenario {sid} not found")
            if method == "POST":
                self._snap_seq += 1
                snap = {
                    "snapshotId": f"snap-{self._snap_seq:04d}",
                    "scenarioId": sid,
                    "label": (body or {}).get("label"),
                    "runIds": list((body or {}).get("runIds") or []),
                    "createdAt": "2026-12-25T00:00:00Z",
                }
                self.snapshots.append(snap)
                return httpx.Response(201, json=snap)
            if method == "GET":
                return httpx.Response(200, json=[s for s in self.snapshots if s["scenarioId"] == sid])

        match = re.fullmatch(r"/api/v1/scenarios/([^/]+)", path)
        if match:
            sid = unquote(match.group(1))
            if method == "GET":
                if sid not in self.scenarios:
                    return self._not_found("SCENARIO_NOT_FOUND", f"Scenario {sid} not found")
                return httpx.Response(200, json=copy.deepcopy(self.scenarios[sid]))
            if method == "PUT":
                if sid not in self.scenarios:
                    return self._not_found("SCENARIO_NOT_FOUND", f"Scenario {sid} not found")
                self.scenarios[sid] = copy.deepcopy(body)
                return httpx.Response(200, json=copy.deepcopy(body))

        if method == "POST" and path == "/api/v1/validate":
            return self._validate("draft", body)

        if method == "POST" and path == "/api/v1/sim-runs":
            sid = (body or {}).get("scenarioId")
            if sid not in self.scenarios:
                return self._not_found("SCENARIO_NOT_FOUND", f"Scenario {sid} not found")
            scenario = self.scenarios[sid]
            seeds = list((body or {}).get("seeds") or scenario.get("simulation", {}).get("seeds") or [0])
            self._run_seq += 1
            rid = f"run-{self._run_seq:04d}"
            kpi_dict = self.kpi_fn(copy.deepcopy(scenario), seeds)
            if self.real_run_shape:
                aggregate = {
                    "seedCount": len(seeds),
                    **kpi_dict,
                    "stations": [
                        {"stationId": "st_10", "utilization": 0.72, "oee": 0.65},
                        {"stationId": "st_20", "utilization": 0.81, "oee": 0.75},
                    ],
                    "warnings": [],
                }
                run = {
                    "runId": rid,
                    "scenarioId": sid,
                    "status": "COMPLETED",
                    "createdAt": "2026-12-25T00:00:00.000Z",
                    "detail": "standard",
                    "seeds": seeds,
                    "kpis": [{"scenarioId": sid, "seed": seed, **kpi_dict} for seed in seeds],
                    "aggregate": aggregate,
                    "eventLogRefs": [
                        {
                            "seed": seed,
                            "events": 12,
                            "file": f"events-{seed}.ndjson",
                            "href": f"/api/v1/sim-runs/{rid}/events?seed={seed}",
                        }
                        for seed in seeds
                    ],
                }
            else:
                run = {
                    "runId": rid,
                    "scenarioId": sid,
                    "status": "COMPLETED",
                    "seeds": seeds,
                    "kpis": kpi_dict,
                }
            self.runs[rid] = run
            return httpx.Response(202, json=copy.deepcopy(run))

        match = re.fullmatch(r"/api/v1/sim-runs/([^/]+)", path)
        if method == "GET" and match:
            rid = unquote(match.group(1))
            if rid not in self.runs:
                return self._not_found("RUN_NOT_FOUND", f"Run {rid} not found")
            return httpx.Response(200, json=copy.deepcopy(self.runs[rid]))

        if method == "POST" and path == "/api/v1/comparisons":
            ids = list((body or {}).get("runIds") or [])
            comparison = {"runIds": ids, "runs": [self.runs.get(rid) for rid in ids], "deltas": {}}
            self.comparisons.append(comparison)
            return httpx.Response(200, json=comparison)

        return self._not_found("NOT_FOUND", f"No fake route for {method} {path}")


class ScriptedLLM:
    """Fake pluggable LLM provider returning queued responses and recording prompts."""

    provider = "scripted"
    model_name = "scripted-test"

    def __init__(self, responses: Iterable[Any], *, available: bool = True):
        self.responses = list(responses)
        self.calls: List[List[Dict[str, str]]] = []
        self.available = available

    def is_available(self) -> bool:
        return self.available

    def _complete(self, messages: List[Dict[str, str]], **kwargs: Any) -> Dict[str, Any]:
        self.calls.append(copy.deepcopy(messages))
        if not self.responses:
            raise AssertionError("ScriptedLLM: no scripted response left")
        item = self.responses.pop(0)
        if isinstance(item, Exception):
            raise item
        if callable(item):
            item = item(messages)
        content = item if isinstance(item, str) else json.dumps(item, ensure_ascii=False)
        return {"content": content, "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2}}


def user_text(messages: List[Dict[str, str]]) -> str:
    """Join user-role prompt contents from a recorded LLM call."""
    return "\n".join(m.get("content", "") for m in messages if m.get("role") == "user")
