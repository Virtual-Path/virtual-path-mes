#!/usr/bin/env python3
"""Live end-to-end integration: virtual-path-sim + mes-ai-service AI orchestrator (no Docker).

What it does
------------
1. Starts ``virtual-path-sim`` (the sibling repo's Spring Boot jar) on a free local port with
   temporary ``SIM_SCENARIO_DIR`` / ``SIM_RUN_DIR`` / ``SIM_SNAPSHOT_DIR`` and waits for
   ``GET /api/v1/health``.
2. Starts ``mes-ai-service`` on another free local port with ``SIM_SERVICE_URL`` pointing at the
   sim instance, ``LLM_PROVIDER=mock``, a generated ``JWT_SECRET`` and a temporary
   ``ORCHESTRATOR_DATA_DIR``. The real FastAPI app and the real JWT verification chain
   (signature / expiry / tokenVersion / RBAC permission) run in the child process; only the
   MySQL / Redis lookups (``sys_user`` and the logout blacklist) are stubbed in-memory so no
   Docker infrastructure is required (see ``--serve-ai``).
3. Creates the base scenario (``contracts/sim/examples/scenario-inspection-line.json``) in sim,
   then calls ``POST /orchestrator/scenarios:generate`` (via the gateway this is
   ``POST /api/ai/orchestrator/scenarios:generate``) with ``variants=2`` and ``saveSnapshot=true``
   and asserts: HTTP 200, >= 2 valid candidates, sim runIds, non-empty KPIs from the real sim
   ``aggregate``, a deterministic rank-1 recommendation with a positive score, a snapshot that
   really exists in sim, the trace retrievable via ``GET /orchestrator/runs/{runId}`` and the
   approval flow (``POST /orchestrator/runs/{runId}/approve`` persists to the trace JSON,
   unknown run -> 404, missing JWT -> 401).
4. Prints one ``[PASS]`` / ``[FAIL]`` line per check and exits non-zero on failure. Both child
   processes are always terminated and the temporary directory is removed (unless
   ``--keep-temp``).

Usage
-----
    py -3 scripts/e2e_sim_orchestrator.py
    py -3 scripts/e2e_sim_orchestrator.py --sim-port 18095 --ai-port 18096
    py -3 scripts/e2e_sim_orchestrator.py --dump-fixtures mes-frontend/src/api/__fixtures__

If the sim jar is missing, ``mvn -B -q -DskipTests package`` is run in ``../virtual-path-sim``
(disable with ``--no-build``). Requires Python 3.12 with this repo's ``mes-ai-service``
dependencies (``httpx``, ``fastapi``, ``uvicorn``) installed and a Java 17+ runtime on PATH.
"""
from __future__ import annotations

import argparse
import base64
import copy
import hashlib
import hmac
import json
import os
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import traceback
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional

import httpx

SCRIPT_PATH = Path(__file__).resolve()
REPO_ROOT = SCRIPT_PATH.parents[1]
MES_AI_DIR = REPO_ROOT / "mes-ai-service"
SIM_REPO_DIR = REPO_ROOT.parent / "virtual-path-sim"
SIM_JAR = SIM_REPO_DIR / "target" / "virtual-path-sim-0.1.0-SNAPSHOT.jar"
EXAMPLE_SCENARIO = REPO_ROOT / "contracts" / "sim" / "examples" / "scenario-inspection-line.json"
CONTRACTS_DIR = REPO_ROOT / "contracts" / "sim"

BASE_SCENARIO_ID = "scn_inspection_line"
GOAL = "为检测线增加一个复检工位并提升产能"
SEEDS = [101, 102]
KPI_KEYS = ("throughputUnits", "leadTimeAvgSec", "onTimeRate", "scrapUnits", "averageUtilization")
EVENT_LINES_IN_FIXTURE = 25


# ---------------------------------------------------------------------------
# Tiny check reporter
# ---------------------------------------------------------------------------


class Abort(Exception):
    """Fatal prerequisite failure: stop the scenario (the failing check was already printed)."""


class Checks:
    def __init__(self) -> None:
        self.passed = 0
        self.failed = 0

    def check(self, name: str, condition: Any, detail: str = "") -> bool:
        ok = bool(condition)
        if ok:
            self.passed += 1
        else:
            self.failed += 1
        line = f"[{'PASS' if ok else 'FAIL'}] {name}"
        if detail and (not ok or os.environ.get("E2E_VERBOSE") == "1"):
            line += f" -- {detail}"
        print(line, flush=True)
        return ok

    def require(self, name: str, condition: Any, detail: str = "") -> None:
        if not self.check(name, condition, detail):
            raise Abort(name)


# ---------------------------------------------------------------------------
# Process / HTTP helpers
# ---------------------------------------------------------------------------


def _free_port() -> int:
    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as sock:
        sock.bind(("127.0.0.1", 0))
        return int(sock.getsockname()[1])


def _tail(path: Path, limit: int = 3000) -> str:
    try:
        text = path.read_bytes().decode("utf-8", errors="replace")
    except OSError:
        return "(no log available)"
    return text[-limit:]


def _stop_process(proc: Optional[subprocess.Popen], log_file: Any = None) -> None:
    if proc is not None and proc.poll() is None:
        try:
            proc.terminate()
            proc.wait(timeout=8)
        except Exception:
            try:
                proc.kill()
                proc.wait(timeout=5)
            except Exception:
                pass
    if log_file is not None:
        try:
            log_file.close()
        except Exception:
            pass


def _wait_ready(
    client: httpx.Client,
    path: str,
    *,
    label: str,
    timeout: float,
    proc: Optional[subprocess.Popen] = None,
    log_path: Optional[Path] = None,
) -> None:
    deadline = time.monotonic() + timeout
    last_error = ""
    while time.monotonic() < deadline:
        if proc is not None and proc.poll() is not None:
            raise RuntimeError(
                f"{label} exited early (code {proc.returncode}):\n{_tail(log_path) if log_path else ''}"
            )
        try:
            response = client.get(path, timeout=3.0)
            if response.status_code == 200:
                return
            last_error = f"HTTP {response.status_code}: {response.text[:200]}"
        except httpx.HTTPError as exc:
            last_error = f"{type(exc).__name__}: {exc}"
        time.sleep(0.35)
    raise RuntimeError(
        f"{label} was not ready within {timeout:.0f}s ({path}): {last_error}\n"
        f"{_tail(log_path) if log_path else ''}"
    )


def _find_mvn() -> Optional[str]:
    return shutil.which("mvn") or shutil.which("mvn.cmd") or shutil.which("mvn.bat")


def _ensure_sim_jar(jar: Path, checks: Checks, no_build: bool) -> None:
    if jar.is_file():
        checks.check("virtual-path-sim jar available", True, str(jar))
        return
    checks.require(
        "virtual-path-sim repo exists next to virtual-path-mes",
        SIM_REPO_DIR.is_dir(),
        f"expected {SIM_REPO_DIR}",
    )
    if no_build:
        checks.require("virtual-path-sim jar available (--no-build)", False, f"missing {jar}")
    mvn = _find_mvn()
    checks.require("mvn available on PATH to build the sim jar", mvn is not None)
    print(f"[info] sim jar missing, building: {mvn} -B -q -DskipTests package ({SIM_REPO_DIR})", flush=True)
    completed = subprocess.run(
        [mvn, "-B", "-q", "-DskipTests", "package"],
        cwd=str(SIM_REPO_DIR),
        stdin=subprocess.DEVNULL,
        check=False,
    )
    checks.require(
        "virtual-path-sim jar built successfully",
        completed.returncode == 0 and jar.is_file(),
        f"mvn exit code {completed.returncode}",
    )


def _start_sim(work: Path, port: int, jar: Path) -> tuple[subprocess.Popen, Any, Path]:
    log_path = work / "sim.log"
    env = os.environ.copy()
    env.update(
        {
            "SIM_PORT": str(port),
            "SIM_SCENARIO_DIR": str(work / "sim-data" / "scenarios"),
            "SIM_RUN_DIR": str(work / "sim-data" / "runs"),
            "SIM_SNAPSHOT_DIR": str(work / "sim-data" / "snapshots"),
        }
    )
    log_file = open(log_path, "wb")
    proc = subprocess.Popen(
        ["java", "-jar", str(jar)],
        cwd=str(work),
        env=env,
        stdin=subprocess.DEVNULL,
        stdout=log_file,
        stderr=subprocess.STDOUT,
    )
    return proc, log_file, log_path


def _start_ai(work: Path, ai_port: int, sim_port: int, jwt_secret: str) -> tuple[subprocess.Popen, Any, Path]:
    log_path = work / "ai.log"
    env = os.environ.copy()
    env.update(
        {
            "SIM_SERVICE_URL": f"http://127.0.0.1:{sim_port}",
            "LLM_PROVIDER": "mock",
            "JWT_SECRET": jwt_secret,
            "ORCHESTRATOR_DATA_DIR": str(work / "orchestrator-data"),
            "SIM_CONTRACTS_DIR": str(CONTRACTS_DIR),
            "PYTHONUNBUFFERED": "1",
            "PYTHONIOENCODING": "utf-8",
            "PYTHONUTF8": "1",
        }
    )
    # Do not let issuer/audience restrictions inherited from a developer shell reject our test token.
    env.pop("JWT_ISSUER", None)
    env.pop("JWT_AUDIENCE", None)
    log_file = open(log_path, "wb")
    proc = subprocess.Popen(
        [sys.executable, "-u", str(SCRIPT_PATH), "--serve-ai", "--ai-port", str(ai_port)],
        cwd=str(MES_AI_DIR),
        env=env,
        stdin=subprocess.DEVNULL,
        stdout=log_file,
        stderr=subprocess.STDOUT,
    )
    return proc, log_file, log_path


# ---------------------------------------------------------------------------
# AI service launcher (child process mode)
# ---------------------------------------------------------------------------


def _serve_ai(port: int) -> int:
    """Run mes-ai-service for e2e: real app + real JWT auth, DB/Redis-backed lookups stubbed.

    ``verify_token`` still validates the HS256 signature, ``exp``, ``nbf``, ``iss``/``aud`` (when
    configured), ``sub`` and ``tokenVersion`` claims, then calls ``load_user_auth`` for live
    account/RBAC data. Without Docker there is no MySQL/Redis, so this launcher replaces only
    ``load_user_auth`` with an in-memory active ADMIN account and disables the Redis blacklist
    lookup. No production code or environment switch is changed.
    """
    os.chdir(MES_AI_DIR)
    if str(MES_AI_DIR) not in sys.path:
        sys.path.insert(0, str(MES_AI_DIR))

    import uvicorn
    import src.security as security
    from src.services.redis_store import redis_store

    admin_auth = {
        "user_id": 1,
        "status": 1,
        "deleted": 0,
        "token_version": 0,
        "role": "ADMIN",
        "role_id": None,
        "permissions": set(),
    }
    security.load_user_auth = lambda _user_id: dict(admin_auth)  # type: ignore[assignment]
    redis_store.enabled = False
    redis_store.client = None

    import src.app as app_module

    app_module.init_db = lambda: None  # type: ignore[assignment]
    app = app_module.create_app()
    uvicorn.run(app, host="127.0.0.1", port=port, log_level="warning")
    return 0


# ---------------------------------------------------------------------------
# JWT helper (HS256, same algorithm family as src/security.py)
# ---------------------------------------------------------------------------


def _b64url(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b"=").decode("ascii")


def make_jwt(secret: str, username: str = "admin", user_id: str = "1") -> str:
    now = int(time.time())
    header = {"alg": "HS256", "typ": "JWT"}
    payload = {
        "sub": user_id,
        "username": username,
        "role": "ADMIN",
        "tokenVersion": 0,
        "iat": now,
        "exp": now + 3600,
    }
    head = _b64url(json.dumps(header, separators=(",", ":")).encode("utf-8"))
    body = _b64url(json.dumps(payload, separators=(",", ":")).encode("utf-8"))
    signature = hmac.new(secret.encode("utf-8"), f"{head}.{body}".encode("ascii"), hashlib.sha256).digest()
    return f"{head}.{body}.{_b64url(signature)}"


# ---------------------------------------------------------------------------
# Checks
# ---------------------------------------------------------------------------


def _is_utc_iso(value: Any) -> bool:
    if not isinstance(value, str) or not value.endswith("Z"):
        return False
    try:
        datetime.strptime(value, "%Y-%m-%dT%H:%M:%SZ")
        return True
    except ValueError:
        return False


def _check_generate_result(checks: Checks, result: Dict[str, Any]) -> None:
    candidates = result.get("candidates") if isinstance(result.get("candidates"), list) else []
    run_id = result.get("runId")

    checks.check("response has runId (orch-...)", isinstance(run_id, str) and run_id.startswith("orch-"), str(run_id))
    checks.check("response echoes goal and baseScenarioId", result.get("goal") == GOAL and result.get("baseScenarioId") == BASE_SCENARIO_ID)
    checks.check("at least 2 candidates returned", len(candidates) >= 2, f"count={len(candidates)}")

    scenario_ids = [c.get("scenarioId") for c in candidates]
    checks.check(
        "every candidate is valid=true",
        len(candidates) >= 2 and all(c.get("valid") is True for c in candidates),
        json.dumps([{"scenarioId": c.get("scenarioId"), "valid": c.get("valid"), "notes": c.get("notes")} for c in candidates], ensure_ascii=False)[:500],
    )
    checks.check(
        "candidate scenarioIds are distinct and stored in sim (unique run suffix, no 409)",
        len(scenario_ids) == len(candidates) and all(isinstance(s, str) and s for s in scenario_ids) and len(set(scenario_ids)) == len(scenario_ids),
        json.dumps(scenario_ids),
    )
    checks.check(
        "every candidate has base scenarioId prefix",
        all(isinstance(s, str) and s.startswith(BASE_SCENARIO_ID + "-") for s in scenario_ids),
        json.dumps(scenario_ids),
    )
    run_ids = [c.get("runId") for c in candidates]
    checks.check("every candidate has a sim runId", len(candidates) >= 2 and all(isinstance(r, str) and r for r in run_ids), json.dumps(run_ids))
    checks.check(
        "every candidate has non-empty KPIs",
        len(candidates) >= 2 and all(isinstance(c.get("kpis"), dict) and len(c["kpis"]) > 0 for c in candidates),
        json.dumps([sorted((c.get("kpis") or {}).keys()) for c in candidates]),
    )
    checks.check(
        "candidate KPIs carry the real sim aggregate fields",
        len(candidates) >= 2 and all(all(k in (c.get("kpis") or {}) for k in KPI_KEYS) for c in candidates),
        json.dumps([{k: (c.get("kpis") or {}).get(k) for k in KPI_KEYS} for c in candidates])[:500],
    )
    checks.check(
        "candidate KPIs exclude heavy stations/warnings detail",
        len(candidates) >= 2 and all("stations" not in (c.get("kpis") or {}) and "warnings" not in (c.get("kpis") or {}) for c in candidates),
    )
    checks.check(
        "every valid candidate is scored and ranked (1..n) with non-zero score from real KPIs",
        len(candidates) >= 2
        and sorted(c.get("rank") for c in candidates) == list(range(1, len(candidates) + 1))
        and all(isinstance(c.get("score"), (int, float)) and c["score"] > 0 for c in candidates),
        json.dumps([{"rank": c.get("rank"), "score": c.get("score")} for c in candidates]),
    )

    recommended = result.get("recommended")
    recommended_id = result.get("recommendedScenarioId")
    rec_candidate = next((c for c in candidates if c.get("scenarioId") == recommended_id), None)
    checks.check("recommended candidate object present", isinstance(recommended, dict) and bool(recommended.get("scenarioId")), str(recommended)[:200])
    checks.check(
        "recommended / recommendedScenarioId / recommendedRunId are consistent",
        isinstance(recommended, dict)
        and recommended.get("scenarioId") == recommended_id
        and recommended.get("runId") == result.get("recommendedRunId")
        and rec_candidate is not None
        and rec_candidate.get("runId") == recommended.get("runId"),
    )
    checks.check(
        "recommended candidate is rank 1",
        rec_candidate is not None and rec_candidate.get("rank") == 1 and recommended.get("rank") == 1,
        f"rank={rec_candidate.get('rank') if rec_candidate else None}",
    )

    steps = result.get("steps") if isinstance(result.get("steps"), list) else []
    failed_steps = [s for s in steps if not s.get("ok")]
    checks.check("all orchestration steps are ok", bool(steps) and not failed_steps, json.dumps(failed_steps, ensure_ascii=False)[:400])
    tools = {s.get("tool") for s in steps if s.get("ok")}
    required_tools = {"validate_scenario", "run_simulation", "compare_runs", "create_snapshot", "trace_store"}
    checks.check("trace records sim validation/run/compare/snapshot tools", required_tools <= tools, f"tools={sorted(str(t) for t in tools)}")
    checks.check("trace contains comparison result", isinstance(result.get("comparison"), dict) and bool(result["comparison"].get("runs")), str(type(result.get("comparison"))))


def _check_sim_and_snapshot(
    checks: Checks,
    sim: httpx.Client,
    result: Dict[str, Any],
    example: Dict[str, Any],
) -> None:
    candidates = result.get("candidates") or []
    recommended_id = result.get("recommendedScenarioId")
    base_id = example["scenarioId"]

    for candidate in candidates:
        run_id = candidate.get("runId")
        response = sim.get(f"/api/v1/sim-runs/{run_id}")
        body = response.json() if response.status_code == 200 else {}
        aggregate = body.get("aggregate") or {}
        expected = (candidate.get("kpis") or {}).get("throughputUnits")
        checks.check(
            f"sim run {run_id} is COMPLETED and its aggregate matches candidate KPIs",
            response.status_code == 200
            and body.get("status") == "COMPLETED"
            and aggregate.get("throughputUnits") == expected
            and isinstance(body.get("kpis"), list)
            and len(body.get("kpis")) == len(SEEDS),
            f"HTTP {response.status_code}, status={body.get('status')}, aggregate.throughputUnits={aggregate.get('throughputUnits')}, candidate={expected}",
        )

    snapshot = result.get("snapshot")
    snapshot_id = snapshot.get("snapshotId") if isinstance(snapshot, dict) else None
    checks.check("snapshot object returned for saveSnapshot=true", isinstance(snapshot, dict) and bool(snapshot_id), str(snapshot)[:200])
    checks.check(
        "snapshot label is `AI <goal>` and belongs to the recommended scenario",
        isinstance(snapshot, dict) and snapshot.get("label") == f"AI {GOAL}" and snapshot.get("scenarioId") == recommended_id,
        f"label={snapshot.get('label') if isinstance(snapshot, dict) else None}",
    )
    listed = sim.get(f"/api/v1/scenarios/{recommended_id}/snapshots")
    listed_snaps = listed.json() if listed.status_code == 200 else []
    listed_ids = [s.get("snapshotId") for s in listed_snaps if isinstance(s, dict)]
    checks.check(
        "snapshot really exists in sim (GET /api/v1/scenarios/{id}/snapshots)",
        listed.status_code == 200 and snapshot_id in listed_ids,
        f"HTTP {listed.status_code}, snapshotId={snapshot_id}, listed={listed_ids}",
    )
    if isinstance(snapshot, dict):
        checks.check(
            "sim snapshot record carries runIds + content hash + embedded scenario",
            bool(snapshot.get("contentHash")) and snapshot.get("runIds") == [result.get("recommendedRunId")] and isinstance(snapshot.get("scenario"), dict),
        )

    scenario = sim.get(f"/api/v1/scenarios/{recommended_id}")
    checks.check(
        "recommended scenario is persisted in sim with its unique stored id",
        scenario.status_code == 200 and scenario.json().get("scenarioId") == recommended_id,
        f"HTTP {scenario.status_code}",
    )
    base = sim.get(f"/api/v1/scenarios/{base_id}")
    base_body = base.json() if base.status_code == 200 else {}
    checks.check(
        "base scenario in sim is unchanged (patch mode works on a copy)",
        base.status_code == 200
        and base_body.get("scenarioId") == base_id
        and base_body.get("name") == example.get("name")
        and base_body.get("description") == example.get("description"),
        f"HTTP {base.status_code}",
    )


def _check_trace_and_approval(
    checks: Checks,
    ai: httpx.Client,
    headers: Dict[str, str],
    result: Dict[str, Any],
    orchestrator_data_dir: Path,
) -> None:
    run_id = result.get("runId")
    candidates = result.get("candidates") or []

    detail = ai.get(f"/orchestrator/runs/{run_id}", headers=headers)
    record = detail.json() if detail.status_code == 200 else {}
    checks.check(
        "trace retrievable via GET /orchestrator/runs/{runId}",
        detail.status_code == 200 and record.get("runId") == run_id and len(record.get("candidates") or []) == len(candidates),
        f"HTTP {detail.status_code}",
    )
    checks.check(
        "trace contains steps, candidates, KPI, score, rank, recommended, snapshot",
        isinstance(record.get("steps"), list)
        and bool(record["steps"])
        and bool(record.get("recommended"))
        and bool(record.get("snapshot"))
        and all(isinstance(c.get("kpis"), dict) and c["kpis"] for c in (record.get("candidates") or [])),
    )
    listed = ai.get("/orchestrator/runs", headers=headers)
    listed_runs = listed.json().get("runs") if listed.status_code == 200 else []
    checks.check(
        "GET /orchestrator/runs lists the new run",
        listed.status_code == 200 and any(r.get("runId") == run_id for r in listed_runs or []),
        f"HTTP {listed.status_code}",
    )
    trace_file = orchestrator_data_dir / "runs" / f"{run_id}.json"
    checks.check("trace JSON persisted under ORCHESTRATOR_DATA_DIR/runs", trace_file.is_file(), str(trace_file))
    persisted = json.loads(trace_file.read_text(encoding="utf-8")) if trace_file.is_file() else {}
    checks.check(
        "persisted trace starts with approved=false and approvedBy=null",
        persisted.get("approved") is False and persisted.get("approvedAt") is None and persisted.get("approvedBy") is None,
    )

    approve = ai.post(f"/orchestrator/runs/{run_id}/approve", headers=headers)
    body = approve.json() if approve.headers.get("content-type", "").startswith("application/json") else {}
    summary = body.get("run") if isinstance(body.get("run"), dict) else {}
    checks.check(
        "POST /orchestrator/runs/{runId}/approve returns 200 with updated summary",
        approve.status_code == 200 and body.get("success") is True and summary.get("runId") == run_id and summary.get("approved") is True,
        f"HTTP {approve.status_code}: {approve.text[:300]}",
    )
    checks.check("approvedBy comes from the authenticated JWT username", summary.get("approvedBy") == "admin", str(summary.get("approvedBy")))
    approved_at = summary.get("approvedAt")
    checks.check("approvedAt is UTC ISO-8601", _is_utc_iso(approved_at), str(approved_at))
    checks.check(
        "summary keeps run metadata (counts, recommended scenario, traceRef)",
        summary.get("candidateCount") == len(candidates)
        and summary.get("validCandidateCount") == len(candidates)
        and summary.get("recommendedScenarioId") == result.get("recommendedScenarioId")
        and summary.get("traceRef") == result.get("traceRef"),
    )

    updated = json.loads(trace_file.read_text(encoding="utf-8")) if trace_file.is_file() else {}
    checks.check(
        "approval persisted to the trace JSON on disk (approved/approvedAt/approvedBy)",
        updated.get("approved") is True and updated.get("approvedAt") == approved_at and updated.get("approvedBy") == "admin",
        json.dumps({k: updated.get(k) for k in ("approved", "approvedAt", "approvedBy")}),
    )
    checks.check(
        "trace content survives approval (steps/candidates/recommended unchanged)",
        updated.get("steps") == persisted.get("steps")
        and updated.get("candidates") == persisted.get("candidates")
        and updated.get("recommended") == persisted.get("recommended"),
    )
    refetched = ai.get(f"/orchestrator/runs/{run_id}", headers=headers)
    checks.check(
        "GET /orchestrator/runs/{runId} reflects the approval",
        refetched.status_code == 200 and refetched.json().get("approved") is True and refetched.json().get("approvedBy") == "admin",
    )

    unknown = ai.post("/orchestrator/runs/orch-doesnotexist/approve", headers=headers)
    checks.check("approve unknown run -> 404", unknown.status_code == 404, f"HTTP {unknown.status_code}: {unknown.text[:200]}")
    unauth = ai.post(f"/orchestrator/runs/{run_id}/approve")
    checks.check("approve without JWT -> 401", unauth.status_code == 401, f"HTTP {unauth.status_code}")


# ---------------------------------------------------------------------------
# Fixture capture (optional, --dump-fixtures DIR)
# ---------------------------------------------------------------------------


def _trim_aggregate_stations(aggregate: Any, keep: int = 2) -> None:
    if isinstance(aggregate, dict) and isinstance(aggregate.get("stations"), list):
        aggregate["stations"] = aggregate["stations"][:keep]


def _trim_orchestrator_result(result: Dict[str, Any]) -> Dict[str, Any]:
    """Trim only the huge nested arrays of a real orchestrator response; all field names/shapes stay exact."""
    trimmed = copy.deepcopy(result)
    comparison = trimmed.get("comparison")
    if isinstance(comparison, dict):
        for run in comparison.get("runs") or []:
            if isinstance(run, dict):
                _trim_aggregate_stations(run.get("aggregate"))
        if isinstance(comparison.get("kpis"), list):
            comparison["kpis"] = comparison["kpis"][:4]
        if isinstance(comparison.get("stations"), list):
            comparison["stations"] = comparison["stations"][:3]
    snapshot = trimmed.get("snapshot")
    if isinstance(snapshot, dict):
        for run_kpi in snapshot.get("runKpis") or []:
            if isinstance(run_kpi, dict):
                _trim_aggregate_stations(run_kpi.get("aggregate"))
    return trimmed


def _dump_fixtures(
    out_dir: Path,
    *,
    sim: httpx.Client,
    example: Dict[str, Any],
    base_id: str,
    generate_result: Dict[str, Any],
) -> List[str]:
    out_dir.mkdir(parents=True, exist_ok=True)
    written: List[str] = []

    def write_json(name: str, data: Any) -> None:
        (out_dir / name).write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        written.append(name)

    scenarios = sim.get("/api/v1/scenarios")
    if scenarios.status_code != 200:
        raise RuntimeError(f"fixture: GET /api/v1/scenarios -> HTTP {scenarios.status_code}")
    write_json("sim-scenarios.json", scenarios.json())

    detail = sim.get(f"/api/v1/scenarios/{base_id}")
    if detail.status_code != 200:
        raise RuntimeError(f"fixture: GET scenario -> HTTP {detail.status_code}")
    write_json("sim-scenario.json", detail.json())

    valid = sim.post("/api/v1/validate", json=example)
    if valid.status_code != 200:
        raise RuntimeError(f"fixture: POST /validate (valid) -> HTTP {valid.status_code}")
    write_json("sim-validate-valid.json", valid.json())

    # Schema-valid draft that breaks two deterministic rules (route -> unknown station, order -> unknown product)
    invalid = copy.deepcopy(example)
    invalid["scenarioId"] = f"{base_id}_invalid"
    invalid["products"][0]["route"] = [invalid["products"][0]["route"][0], "st_missing"]
    invalid["orders"][0]["productId"] = "p_missing"
    invalid_response = sim.post("/api/v1/validate", json=invalid)
    if invalid_response.status_code != 200 or invalid_response.json().get("valid") is not False:
        raise RuntimeError(f"fixture: POST /validate (invalid) unexpected -> HTTP {invalid_response.status_code}: {invalid_response.text[:300]}")
    write_json("sim-validate-invalid.json", invalid_response.json())

    # Real POST /api/v1/sim-runs response on the base scenario + GET + first event lines
    run_response = sim.post("/api/v1/sim-runs", json={"scenarioId": base_id, "seeds": SEEDS})
    if run_response.status_code != 201:
        raise RuntimeError(f"fixture: POST /sim-runs -> HTTP {run_response.status_code}: {run_response.text[:300]}")
    run = run_response.json()
    write_json("sim-run-create.json", run)
    got = sim.get(f"/api/v1/sim-runs/{run['runId']}")
    if got.status_code != 200:
        raise RuntimeError(f"fixture: GET /sim-runs/{{id}} -> HTTP {got.status_code}")
    write_json("sim-run.json", got.json())
    events = sim.get(f"/api/v1/sim-runs/{run['runId']}/events", params={"seed": SEEDS[0]})
    if events.status_code != 200:
        raise RuntimeError(f"fixture: GET events -> HTTP {events.status_code}")
    lines = events.text.splitlines()[:EVENT_LINES_IN_FIXTURE]
    (out_dir / "sim-run-events.ndjson").write_text("\n".join(lines) + "\n", encoding="utf-8")
    written.append("sim-run-events.ndjson")

    # Real comparison of the two candidate runs produced by the orchestrator (non-zero deltas)
    candidate_run_ids = [c["runId"] for c in generate_result.get("candidates", []) if c.get("runId")]
    if len(candidate_run_ids) < 2:
        raise RuntimeError("fixture: need >= 2 candidate runIds for comparison fixture")
    comparison = sim.post("/api/v1/comparisons", json={"runIds": candidate_run_ids[:2]})
    if comparison.status_code != 200:
        raise RuntimeError(f"fixture: POST /comparisons -> HTTP {comparison.status_code}: {comparison.text[:300]}")
    write_json("sim-comparison.json", comparison.json())

    # Real POST snapshot on the base scenario + snapshot list of the recommended scenario
    snapshot = sim.post(
        f"/api/v1/scenarios/{base_id}/snapshots",
        json={"label": "Baseline inspection line", "runIds": [run["runId"]]},
    )
    if snapshot.status_code != 201:
        raise RuntimeError(f"fixture: POST snapshot -> HTTP {snapshot.status_code}: {snapshot.text[:300]}")
    write_json("sim-snapshot-create.json", snapshot.json())
    recommended_id = generate_result.get("recommendedScenarioId")
    snapshots = sim.get(f"/api/v1/scenarios/{recommended_id}/snapshots")
    if snapshots.status_code != 200:
        raise RuntimeError(f"fixture: GET snapshots -> HTTP {snapshots.status_code}")
    write_json("sim-snapshots.json", snapshots.json())

    # Real orchestrator generate result (only oversized nested arrays trimmed)
    write_json("orchestrator-generate.json", _trim_orchestrator_result(generate_result))
    return written


# ---------------------------------------------------------------------------
# Main scenario
# ---------------------------------------------------------------------------


def run_e2e(args: argparse.Namespace, checks: Checks) -> None:
    work = Path(tempfile.mkdtemp(prefix="vp-m4-e2e-"))
    sim_proc: Optional[subprocess.Popen] = None
    ai_proc: Optional[subprocess.Popen] = None
    sim_log_file: Any = None
    ai_log_file: Any = None
    clients: List[httpx.Client] = []
    try:
        print("== 1. Prepare processes ==")
        jar = Path(args.sim_jar).resolve() if args.sim_jar else SIM_JAR
        _ensure_sim_jar(jar, checks, args.no_build)
        checks.require("scenario example available", EXAMPLE_SCENARIO.is_file(), str(EXAMPLE_SCENARIO))
        example = json.loads(EXAMPLE_SCENARIO.read_text(encoding="utf-8"))
        base_id = example["scenarioId"]
        checks.require("example scenarioId matches expectation", base_id == BASE_SCENARIO_ID, base_id)

        sim_port = args.sim_port or _free_port()
        ai_port = args.ai_port or _free_port()
        if ai_port == sim_port:
            ai_port = _free_port()
        print(f"[info] temp dir: {work}", flush=True)
        print(f"[info] sim port: {sim_port}  ai port: {ai_port}", flush=True)

        print("\n== 2. Start virtual-path-sim ==")
        sim_proc, sim_log_file, sim_log_path = _start_sim(work, sim_port, jar)
        sim = httpx.Client(base_url=f"http://127.0.0.1:{sim_port}", timeout=120.0, trust_env=False)
        clients.append(sim)
        try:
            _wait_ready(sim, "/api/v1/health", label="virtual-path-sim", timeout=90.0, proc=sim_proc, log_path=sim_log_path)
        except Exception as exc:
            checks.require(f"virtual-path-sim ready on port {sim_port} (/api/v1/health)", False, str(exc))
        health = sim.get("/api/v1/health").json()
        checks.require("sim /api/v1/health reports UP", health.get("status") == "UP", json.dumps(health))
        print(f"[info] sim health: {json.dumps(health, ensure_ascii=False)}", flush=True)

        created = sim.post("/api/v1/scenarios", json=example)
        checks.require(
            "base scenario created in sim (201)",
            created.status_code == 201 and created.json().get("scenarioId") == base_id,
            f"HTTP {created.status_code}: {created.text[:300]}",
        )
        duplicate = sim.post("/api/v1/scenarios", json=example)
        checks.check(
            "re-creating the same scenario returns 409 SCENARIO_ALREADY_EXISTS (sim contract)",
            duplicate.status_code == 409 and duplicate.json().get("error") == "SCENARIO_ALREADY_EXISTS",
            f"HTTP {duplicate.status_code}: {duplicate.text[:200]}",
        )
        base_validate = sim.post(f"/api/v1/scenarios/{base_id}/validate")
        checks.check(
            "base scenario passes deterministic rule validation in sim",
            base_validate.status_code == 200 and base_validate.json().get("valid") is True,
            f"HTTP {base_validate.status_code}: {base_validate.text[:200]}",
        )

        print("\n== 3. Start mes-ai-service (LLM_PROVIDER=mock, real JWT auth) ==")
        jwt_secret = secrets.token_urlsafe(36)
        ai_proc, ai_log_file, ai_log_path = _start_ai(work, ai_port, sim_port, jwt_secret)
        ai = httpx.Client(base_url=f"http://127.0.0.1:{ai_port}", timeout=max(60.0, args.timeout) + 30.0, trust_env=False)
        clients.append(ai)
        try:
            _wait_ready(ai, "/api/v1/health", label="mes-ai-service", timeout=90.0, proc=ai_proc, log_path=ai_log_path)
        except Exception as exc:
            checks.require(f"mes-ai-service ready on port {ai_port} (/api/v1/health)", False, str(exc))
        ai_health = ai.get("/api/v1/health").json()
        checks.require("ai /api/v1/health reports healthy", ai_health.get("status") == "healthy", json.dumps(ai_health))
        token = make_jwt(jwt_secret, username="admin", user_id="1")
        headers = {"Authorization": f"Bearer {token}"}

        no_auth = ai.post("/orchestrator/scenarios:generate", json={"goal": "x"})
        checks.check("orchestrator rejects a missing JWT with 401", no_auth.status_code == 401, f"HTTP {no_auth.status_code}")
        bad_auth = ai.post("/orchestrator/scenarios:generate", json={"goal": "x"}, headers={"Authorization": "Bearer not-a-jwt"})
        checks.check("orchestrator rejects an invalid JWT with 401", bad_auth.status_code == 401, f"HTTP {bad_auth.status_code}")

        print("\n== 4. POST /orchestrator/scenarios:generate (variants=2, saveSnapshot=true) ==")
        request_body = {
            "goal": GOAL,
            "baseScenarioId": base_id,
            "variants": 2,
            "maxRounds": 3,
            "seeds": SEEDS,
            "saveSnapshot": True,
        }
        started = time.monotonic()
        try:
            response = ai.post("/orchestrator/scenarios:generate", json=request_body, headers=headers, timeout=args.timeout)
        except httpx.HTTPError as exc:
            raise RuntimeError(f"POST /orchestrator/scenarios:generate failed: {type(exc).__name__}: {exc}") from exc
        elapsed = time.monotonic() - started
        if response.status_code != 200:
            raise RuntimeError(f"POST /orchestrator/scenarios:generate -> HTTP {response.status_code}: {response.text[:1200]}")
        result = response.json()
        checks.check(f"POST /orchestrator/scenarios:generate returned HTTP 200 in {elapsed:.2f}s", True)
        _check_generate_result(checks, result)

        print("\n== 5. Verify runs, scenario and snapshot in sim ==")
        _check_sim_and_snapshot(checks, sim, result, example)

        print("\n== 6. Verify trace retrieval and approval ==")
        _check_trace_and_approval(checks, ai, headers, result, work / "orchestrator-data")

        if args.dump_fixtures:
            print("\n== 7. Capture real response fixtures ==")
            out_dir = Path(args.dump_fixtures)
            if not out_dir.is_absolute():
                out_dir = (REPO_ROOT / out_dir).resolve()
            written = _dump_fixtures(out_dir, sim=sim, example=example, base_id=base_id, generate_result=result)
            checks.check(f"wrote {len(written)} fixture files to {out_dir}", len(written) >= 11, ", ".join(written))

        print(f"\n[info] orchestration summary: runId={result.get('runId')} recommended={result.get('recommendedScenarioId')} "
              f"scores={[c.get('score') for c in result.get('candidates', [])]} snapshot={(result.get('snapshot') or {}).get('snapshotId')}",
              flush=True)
    finally:
        for client in clients:
            try:
                client.close()
            except Exception:
                pass
        _stop_process(ai_proc, ai_log_file)
        _stop_process(sim_proc, sim_log_file)
        if args.keep_temp:
            print(f"[info] temporary directory kept: {work}", flush=True)
        else:
            shutil.rmtree(work, ignore_errors=True)


def parse_args(argv: Optional[List[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Live end-to-end integration: virtual-path-sim -> mes-ai-service AI orchestrator (no Docker).",
    )
    parser.add_argument("--sim-port", type=int, default=0, help="Port for virtual-path-sim (default: free port)")
    parser.add_argument("--ai-port", type=int, default=0, help="Port for mes-ai-service (default: free port)")
    parser.add_argument("--sim-jar", default=None, help="Path to virtual-path-sim jar (default: sibling repo target/)")
    parser.add_argument("--no-build", action="store_true", help="Do not run mvn package when the sim jar is missing")
    parser.add_argument("--timeout", type=float, default=150.0, help="Timeout in seconds for scenarios:generate")
    parser.add_argument("--keep-temp", action="store_true", help="Keep the temporary data directory for inspection")
    parser.add_argument(
        "--dump-fixtures",
        metavar="DIR",
        default=None,
        help="Write captured real sim/orchestrator responses into DIR (e.g. mes-frontend/src/api/__fixtures__)",
    )
    parser.add_argument("--serve-ai", action="store_true", help=argparse.SUPPRESS)
    return parser.parse_args(argv)


def _force_utf8_stdout() -> None:
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")  # type: ignore[attr-defined]
        except Exception:
            pass


def main(argv: Optional[List[str]] = None) -> int:
    args = parse_args(argv)
    if args.serve_ai:
        if not args.ai_port:
            print("--serve-ai requires --ai-port", file=sys.stderr)
            return 2
        return _serve_ai(args.ai_port)

    _force_utf8_stdout()
    checks = Checks()
    print("=== M4 live e2e: virtual-path-sim + mes-ai-service orchestrator ===", flush=True)
    try:
        run_e2e(args, checks)
    except Abort:
        pass
    except Exception as exc:  # noqa: BLE001 - report any unexpected failure as a FAIL line
        checks.check(f"unexpected error: {type(exc).__name__}: {exc}", False)
        traceback.print_exc()
    total = checks.passed + checks.failed
    if checks.failed == 0 and checks.passed > 0:
        print(f"\nRESULT: PASS ({checks.passed}/{total} checks passed)", flush=True)
        return 0
    print(f"\nRESULT: FAIL ({checks.failed} failed, {checks.passed} passed, {total} total)", flush=True)
    return 1


if __name__ == "__main__":
    sys.exit(main())
