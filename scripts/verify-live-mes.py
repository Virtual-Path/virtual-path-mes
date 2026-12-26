#!/usr/bin/env python3
"""Live full-stack verification for Virtual Path MES (gateway -> services -> infra).

Assumes the stack is already running and reachable through the API gateway
(default ``http://localhost:9090``) with the Docker infrastructure containers
(MySQL / Redis / InfluxDB / Kafka) up and the sibling ``virtual-path-sim``
service running on port 8090 (or ``SIM_SERVICE_URL``).  The AI service must run
with ``LLM_PROVIDER=mock``.

Checks performed (all through the gateway with a real JWT):

* Sim API: list/create/validate scenario, sim-runs + KPIs, NDJSON events,
  comparisons, snapshots.
* M4 orchestrator: generate (2 variants + snapshot), run trace, approve.
* M5 twin point bindings CRUD + mapping dry-run.
* M5 InfluxDB cycle-time calibration: write 40 samples, fit, approve/apply,
  verify the sim scenario ``st_20.process.cycleTime`` was updated.
* M5 real-time sync: WebSocket ``/api/ws/dashboard`` receives a
  ``twin.point.update`` produced by a Kafka ``mes-device-data`` message.
* M6 dispatch: batch create -> dry-run -> approve -> dispatch -> rollback
  (device gateway absent => per-command failures, batch FAILED) + whitelist CRUD.
* M6 exceptions: seeded rules, rule CRUD, evaluate AUTO_RESOLVE / DEGRADE /
  MANUAL, degraded list, escalate + resolve, persistence via GET endpoints.

Usage:
    py -3 scripts/verify-live-mes.py
    py -3 scripts/verify-live-mes.py --base-url http://localhost:9090 --skip-ws
    MES_USERNAME=admin MES_PASSWORD=admin123 py -3 scripts/verify-live-mes.py

Prints ``[PASS]`` / ``[FAIL]`` / ``[SKIP]`` per check and exits non-zero when
any check fails.  Only requires Python 3.10+ with ``httpx`` (plus
``websocket-client`` for the WebSocket check and ``docker`` on PATH for the
Kafka producer; the WS check is skipped with ``--skip-ws``).
"""
from __future__ import annotations

import argparse
import json
import math
import os
import subprocess
import sys
import time
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

try:
    import httpx
except ImportError:  # pragma: no cover - dependency hint
    print("[FAIL] httpx is required: pip install httpx", file=sys.stderr)
    raise SystemExit(2)

REPO_ROOT = Path(__file__).resolve().parent.parent
EXAMPLE_SCENARIO = REPO_ROOT / "contracts" / "sim" / "examples" / "scenario-inspection-line.json"
ENV_FILE = REPO_ROOT / ".env"

SCENARIO_ID = "scn_inspection_line"
STATION_ID = "st_20"
INFLUX_MEASUREMENT = "station_cycle_time"
INFLUX_TAG = "station_id"
INFLUX_FIELD = "cycle_time"
CALIBRATION_SAMPLES = 40

BINDING_DEVICE = "line-mes-01"
BINDING_POINT = "holding:40001"
BINDING_MODEL = "st_20"
BINDING_PROPERTY = "speed"
BINDING_RAW = 120
BINDING_SCALE = 0.1
BINDING_EXPECTED = 12.0

KAFKA_CONTAINER = "mes-kafka"
KAFKA_TOPIC = "mes-device-data"
KAFKA_BOOTSTRAP = "localhost:9092"


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

def load_dotenv(path: Path) -> Dict[str, str]:
    """Minimal .env reader (KEY=VALUE, optional quotes, ignores comments)."""
    values: Dict[str, str] = {}
    if not path.is_file():
        return values
    try:
        text = path.read_text(encoding="utf-8")
    except OSError:
        return values
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, _, value = line.partition("=")
        key = key.strip()
        if key.startswith("export "):
            key = key[len("export "):].strip()
        if not key:
            continue
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in ("'", '"'):
            value = value[1:-1]
        values[key] = value
    return values


class Checks:
    def __init__(self) -> None:
        self.passed = 0
        self.failed = 0
        self.skipped = 0
        self.failures: List[str] = []

    def check(self, name: str, condition: Any, detail: str = "") -> bool:
        ok = bool(condition)
        if ok:
            self.passed += 1
            suffix = f" ({detail})" if detail else ""
            print(f"[PASS] {name}{suffix}", flush=True)
        else:
            self.failed += 1
            self.failures.append(name)
            suffix = f" -- {detail}" if detail else ""
            print(f"[FAIL] {name}{suffix}", flush=True)
        return ok

    def skip(self, name: str, reason: str) -> None:
        self.skipped += 1
        print(f"[SKIP] {name} -- {reason}", flush=True)

    def summary(self) -> int:
        total = self.passed + self.failed + self.skipped
        print(
            f"\nSummary: {total} checks | {self.passed} passed | {self.failed} failed | {self.skipped} skipped",
            flush=True,
        )
        if self.failures:
            print("Failed checks:", flush=True)
            for name in self.failures:
                print(f"  - {name}", flush=True)
        return 0 if self.failed == 0 else 1


def short(value: Any, limit: int = 240) -> str:
    text = value if isinstance(value, str) else json.dumps(value, ensure_ascii=False, default=str)
    text = text.replace("\r", " ").replace("\n", " ")
    return text if len(text) <= limit else text[:limit] + "..."


def iso_utc(epoch_seconds: float) -> str:
    return datetime.fromtimestamp(epoch_seconds, tz=timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def body_json(response: httpx.Response) -> Any:
    try:
        return response.json()
    except Exception:
        return None


def unwrap(response: httpx.Response) -> Any:
    """Return ``data`` from the MES ``Result`` envelope, or the raw JSON body."""
    payload = body_json(response)
    if isinstance(payload, dict) and "data" in payload and "code" in payload:
        return payload.get("data")
    return payload


def api_call(
    checks: Checks,
    client: httpx.Client,
    headers: Dict[str, str],
    method: str,
    path: str,
    *,
    expect: Tuple[int, ...] = (200,),
    extra_headers: Optional[Dict[str, str]] = None,
    **kwargs: Any,
) -> Optional[httpx.Response]:
    """Perform one HTTP call; record a FAIL (and return None) when status is unexpected."""
    try:
        response = client.request(method, path, headers={**headers, **(extra_headers or {})}, **kwargs)
    except httpx.HTTPError as exc:
        checks.check(f"{method} {path} reachable", False, f"{type(exc).__name__}: {exc}")
        return None
    if response.status_code not in expect:
        checks.check(
            f"{method} {path} -> HTTP {response.status_code}",
            False,
            short(response.text),
        )
        return None
    return response


def find_station(scenario: Dict[str, Any], station_id: str) -> Optional[Dict[str, Any]]:
    for zone in scenario.get("zones") or []:
        for line in zone.get("lines") or []:
            for station in line.get("stations") or []:
                if station.get("id") == station_id:
                    return station
    return None


# ---------------------------------------------------------------------------
# Sections
# ---------------------------------------------------------------------------

def section_login(checks: Checks, client: httpx.Client, username: str, password: str) -> Tuple[str, Dict[str, str]]:
    print("\n== Login through gateway ==", flush=True)
    try:
        response = client.post("/api/auth/login", json={"username": username, "password": password})
    except httpx.HTTPError as exc:
        checks.check("POST /api/auth/login reachable", False, f"{type(exc).__name__}: {exc}")
        return "", {}
    payload = body_json(response) or {}
    data = payload.get("data") if isinstance(payload, dict) else None
    token = data.get("token") if isinstance(data, dict) else None
    checks.check(
        "POST /api/auth/login returns 200 with a JWT",
        response.status_code == 200 and bool(token),
        f"HTTP {response.status_code}, role={data.get('role') if isinstance(data, dict) else None}",
    )
    return (token or ""), {"Authorization": f"Bearer {token or ''}"}


def section_sim(checks: Checks, client: httpx.Client, headers: Dict[str, str], example: Dict[str, Any]) -> Dict[str, Any]:
    print("\n== Sim API via gateway ==", flush=True)
    state: Dict[str, Any] = {}

    listed = api_call(checks, client, headers, "GET", "/api/sim/v1/scenarios")
    if listed is not None:
        items = body_json(listed)
        checks.check(
            "GET /api/sim/v1/scenarios returns a JSON list",
            listed.status_code == 200 and isinstance(items, list),
            f"count={len(items) if isinstance(items, list) else 'n/a'}",
        )

    created = api_call(checks, client, headers, "POST", "/api/sim/v1/scenarios", expect=(200, 201, 409), json=example)
    if created is not None:
        if created.status_code == 409:
            fetched = api_call(checks, client, headers, "GET", f"/api/sim/v1/scenarios/{SCENARIO_ID}")
            checks.check(
                "scenario scn_inspection_line exists in sim (already registered: 409)",
                fetched is not None and fetched.status_code == 200,
                f"HTTP {created.status_code}",
            )
        else:
            body = body_json(created) or {}
            checks.check(
                "POST /api/sim/v1/scenarios creates scn_inspection_line",
                created.status_code in (200, 201) and body.get("scenarioId") == SCENARIO_ID,
                f"HTTP {created.status_code}, scenarioId={body.get('scenarioId')}",
            )

    validated = api_call(checks, client, headers, "POST", f"/api/sim/v1/scenarios/{SCENARIO_ID}/validate")
    if validated is not None:
        body = body_json(validated) or {}
        checks.check(
            "POST /api/sim/v1/scenarios/{id}/validate reports valid=true",
            validated.status_code == 200 and body.get("valid") is True,
            f"violations={len(body.get('violations') or [])}",
        )

    # Two runs are needed for comparisons.
    runs: List[Dict[str, Any]] = []
    for seeds in ([1, 2], [3, 4]):
        run_response = api_call(
            checks, client, headers, "POST", "/api/sim/v1/sim-runs",
            expect=(200, 201), json={"scenarioId": SCENARIO_ID, "seeds": seeds},
        )
        if run_response is None:
            continue
        run = body_json(run_response) or {}
        runs.append(run)
        kpis = run.get("kpis")
        aggregate = run.get("aggregate") or {}
        checks.check(
            f"POST /api/sim/v1/sim-runs (seeds={seeds}) returns runId + KPIs",
            run_response.status_code in (200, 201)
            and bool(run.get("runId"))
            and isinstance(kpis, list) and len(kpis) > 0
            and isinstance(aggregate, dict) and "throughputUnits" in aggregate,
            f"runId={run.get('runId')}, kpiRows={len(kpis) if isinstance(kpis, list) else 0}",
        )
    state["runs"] = runs

    if runs:
        run_id = runs[0].get("runId")
        events_response = api_call(
            checks, client, headers, "GET", f"/api/sim/v1/sim-runs/{run_id}/events",
            params={"from": 0, "to": 600, "stationId": "st_10"},
        )
        if events_response is not None:
            content_type = events_response.headers.get("content-type", "")
            raw_lines = [line for line in events_response.text.splitlines() if line.strip()]
            parsed_lines: List[Dict[str, Any]] = []
            parse_ok = True
            for line in raw_lines:
                try:
                    item = json.loads(line)
                    if isinstance(item, dict):
                        parsed_lines.append(item)
                    else:
                        parse_ok = False
                except Exception:
                    parse_ok = False
            station_ids = {str(item.get("entityId")) for item in parsed_lines}
            times = [item.get("t") for item in parsed_lines if isinstance(item.get("t"), (int, float))]
            checks.check(
                "GET /api/sim/v1/sim-runs/{id}/events?from=0&to=600&stationId=st_10 returns NDJSON lines",
                events_response.status_code == 200
                and "ndjson" in content_type.lower()
                and len(raw_lines) > 0
                and parse_ok
                and len(parsed_lines) == len(raw_lines),
                f"lines={len(raw_lines)}, content-type={content_type}",
            )
            checks.check(
                "event stream is filtered to st_10 and within [0, 600]",
                "st_10" in station_ids
                and bool(times)
                and min(times) >= 0
                and max(times) <= 600,
                f"stations={sorted(s for s in station_ids if s.startswith('st_'))}, t=[{min(times) if times else '-'}..{max(times) if times else '-'}]",
            )

    if len(runs) >= 2:
        run_ids = [runs[0].get("runId"), runs[1].get("runId")]
        comparison = api_call(
            checks, client, headers, "POST", "/api/sim/v1/comparisons", json={"runIds": run_ids},
        )
        if comparison is not None:
            body = body_json(comparison) or {}
            checks.check(
                "POST /api/sim/v1/comparisons compares both runs",
                comparison.status_code == 200
                and set(body.get("runIds") or []) == set(run_ids)
                and isinstance(body.get("stations"), (list, dict))
                and isinstance(body.get("kpis"), (list, dict)),
                f"keys={sorted(body.keys())[:8]}",
            )

        snapshot = api_call(
            checks, client, headers, "POST", f"/api/sim/v1/scenarios/{SCENARIO_ID}/snapshots",
            expect=(200, 201),
            json={"label": f"verify-live-mes {int(time.time())}", "runIds": [run_ids[0]]},
        )
        if snapshot is not None:
            snap = body_json(snapshot) or {}
            snapshot_id = snap.get("snapshotId")
            state["snapshotId"] = snapshot_id
            checks.check(
                "POST /api/sim/v1/scenarios/{id}/snapshots creates a snapshot",
                snapshot.status_code in (200, 201) and bool(snapshot_id),
                f"snapshotId={snapshot_id}",
            )
            listed_snapshots = api_call(
                checks, client, headers, "GET", f"/api/sim/v1/scenarios/{SCENARIO_ID}/snapshots",
            )
            if listed_snapshots is not None:
                items = body_json(listed_snapshots) or []
                ids = {item.get("snapshotId") for item in items if isinstance(item, dict)}
                checks.check(
                    "GET /api/sim/v1/scenarios/{id}/snapshots lists the created snapshot",
                    listed_snapshots.status_code == 200 and snapshot_id in ids,
                    f"count={len(items) if isinstance(items, list) else 'n/a'}",
                )
    return state


def section_orchestrator(checks: Checks, client: httpx.Client, headers: Dict[str, str]) -> bool:
    print("\n== M4 AI orchestrator via gateway (mock LLM) ==", flush=True)
    generate = api_call(
        checks, client, headers, "POST", "/api/ai/orchestrator/scenarios:generate",
        expect=(200,), timeout=240.0,
        json={"goal": "为检测线增加一个缓冲工位并提升产能", "variants": 2, "saveSnapshot": True},
    )
    if generate is None:
        return False
    result = body_json(generate) or {}
    candidates = result.get("candidates") or []
    recommended = result.get("recommended") or {}
    snapshot = result.get("snapshot") or {}
    run_id = result.get("runId")
    checks.check(
        "POST /api/ai/orchestrator/scenarios:generate returns 200 with runId, 2 candidates, recommended and snapshot",
        generate.status_code == 200
        and bool(run_id)
        and len(candidates) == 2
        and any(c.get("valid") for c in candidates)
        and bool(recommended.get("scenarioId"))
        and bool(recommended.get("runId"))
        and bool(snapshot.get("snapshotId")),
        f"runId={run_id}, candidates={len(candidates)}, recommended={recommended.get('scenarioId')}, snapshot={snapshot.get('snapshotId')}",
    )
    checks.check(
        "orchestrator ran real sim simulations for each candidate (runId + KPIs present)",
        all(bool(c.get("runId")) and isinstance(c.get("kpis"), dict) and "throughputUnits" in (c.get("kpis") or {})
            for c in candidates if c.get("valid")),
        f"scores={[c.get('score') for c in candidates]}",
    )
    if not run_id:
        return False

    got = api_call(checks, client, headers, "GET", f"/api/ai/orchestrator/runs/{run_id}")
    if got is not None:
        record = body_json(got) or {}
        checks.check(
            "GET /api/ai/orchestrator/runs/{runId} returns the persisted trace",
            got.status_code == 200
            and record.get("runId") == run_id
            and isinstance(record.get("steps"), list) and len(record.get("steps") or []) > 0
            and record.get("approved") is False,
            f"steps={len(record.get('steps') or [])}, approved={record.get('approved')}",
        )

    approved = api_call(
        checks, client, headers, "POST", f"/api/ai/orchestrator/runs/{run_id}/approve",
        expect=(200,), json={},
    )
    if approved is not None:
        body = body_json(approved) or {}
        run = body.get("run") or {}
        checks.check(
            "POST /api/ai/orchestrator/runs/{runId}/approve sets approved fields",
            approved.status_code == 200
            and run.get("runId") == run_id
            and run.get("approved") is True
            and bool(run.get("approvedAt"))
            and bool(run.get("approvedBy")),
            f"approvedAt={run.get('approvedAt')}, approvedBy={run.get('approvedBy')}",
        )
    re_got = api_call(checks, client, headers, "GET", f"/api/ai/orchestrator/runs/{run_id}")
    if re_got is not None:
        record = body_json(re_got) or {}
        checks.check(
            "approval is persisted on the run trace",
            record.get("approved") is True and bool(record.get("approvedAt")) and bool(record.get("approvedBy")),
            f"approved={record.get('approved')}, approvedBy={record.get('approvedBy')}",
        )
    return True


def _list_bindings(client: httpx.Client, headers: Dict[str, str]) -> List[Dict[str, Any]]:
    try:
        response = client.get("/api/dashboard/twin/bindings", headers=headers, params={"deviceId": BINDING_DEVICE})
        if response.status_code == 200:
            data = unwrap(response)
            return data if isinstance(data, list) else []
    except httpx.HTTPError:
        pass
    return []


def section_bindings(checks: Checks, client: httpx.Client, headers: Dict[str, str]) -> Optional[str]:
    print("\n== M5 twin point bindings ==", flush=True)
    # Remove leftovers from earlier runs for this exact binding key so create is exercised cleanly.
    for existing in _list_bindings(client, headers):
        if (existing.get("pointKey") == BINDING_POINT
                and existing.get("modelInstanceId") == BINDING_MODEL
                and existing.get("property") == BINDING_PROPERTY):
            try:
                client.delete(f"/api/dashboard/twin/bindings/{existing.get('id')}", headers=headers)
            except httpx.HTTPError:
                pass

    payload = {
        "deviceId": BINDING_DEVICE,
        "pointKey": BINDING_POINT,
        "modelInstanceId": BINDING_MODEL,
        "property": BINDING_PROPERTY,
        "valueType": "number",
        "mapping": {"scale": BINDING_SCALE},
        "remark": "verify-live-mes",
    }
    created = api_call(checks, client, headers, "POST", "/api/dashboard/twin/bindings", json=payload)
    if created is None:
        return None
    binding = unwrap(created) or {}
    binding_id = str(binding.get("id") or "")
    checks.check(
        "POST /api/dashboard/twin/bindings creates a binding",
        bool(binding_id)
        and binding.get("deviceId") == BINDING_DEVICE
        and binding.get("pointKey") == BINDING_POINT
        and binding.get("modelInstanceId") == BINDING_MODEL
        and binding.get("property") == BINDING_PROPERTY
        and (binding.get("mapping") or {}).get("scale") == BINDING_SCALE,
        f"id={binding_id}, mapping={binding.get('mapping')}",
    )
    if not binding_id:
        return None

    try:
        test = api_call(
            checks, client, headers, "POST", "/api/dashboard/twin/bindings/test",
            json={"id": binding_id, "rawValue": BINDING_RAW},
        )
        if test is not None:
            data = unwrap(test) or {}
            checks.check(
                "POST /api/dashboard/twin/bindings/test (saved binding) maps 120 * 0.1 -> 12.0",
                data.get("value") == BINDING_EXPECTED and str(data.get("bindingId")) == binding_id,
                f"value={data.get('value')}, bindingId={data.get('bindingId')}",
            )
        test_unsaved = api_call(
            checks, client, headers, "POST", "/api/dashboard/twin/bindings/test",
            json={"rawValue": "1", "valueType": "boolean", "mapping": {"trueValue": "1"}},
        )
        if test_unsaved is not None:
            data = unwrap(test_unsaved) or {}
            checks.check(
                "POST /api/dashboard/twin/bindings/test (unsaved spec) maps '1' -> true",
                data.get("value") is True and data.get("valueType") == "boolean",
                f"value={data.get('value')}, valueType={data.get('valueType')}",
            )

        listed = api_call(
            checks, client, headers, "GET", "/api/dashboard/twin/bindings", params={"deviceId": BINDING_DEVICE},
        )
        if listed is not None:
            items = unwrap(listed) or []
            ids = {str(item.get("id")) for item in items if isinstance(item, dict)}
            checks.check(
                "GET /api/dashboard/twin/bindings lists the created binding",
                listed.status_code == 200 and binding_id in ids,
                f"count={len(items) if isinstance(items, list) else 'n/a'}",
            )

        update_payload = {**payload, "mapping": {"scale": 0.5}, "remark": "verify-live-mes updated"}
        updated = api_call(checks, client, headers, "PUT", f"/api/dashboard/twin/bindings/{binding_id}", json=update_payload)
        if updated is not None:
            data = unwrap(updated) or {}
            checks.check(
                "PUT /api/dashboard/twin/bindings/{id} updates mapping scale -> 0.5",
                (data.get("mapping") or {}).get("scale") == 0.5 and data.get("remark") == "verify-live-mes updated",
                f"mapping={data.get('mapping')}",
            )
        test_updated = api_call(
            checks, client, headers, "POST", "/api/dashboard/twin/bindings/test",
            json={"id": binding_id, "rawValue": BINDING_RAW},
        )
        if test_updated is not None:
            data = unwrap(test_updated) or {}
            checks.check(
                "mapping test reflects the updated scale (120 * 0.5 -> 60.0)",
                data.get("value") == 60.0,
                f"value={data.get('value')}",
            )

        # Restore scale 0.1 for the WebSocket runtime test.
        restored = api_call(checks, client, headers, "PUT", f"/api/dashboard/twin/bindings/{binding_id}", json=payload)
        if restored is not None:
            data = unwrap(restored) or {}
            checks.check(
                "PUT /api/dashboard/twin/bindings/{id} restores mapping scale -> 0.1",
                (data.get("mapping") or {}).get("scale") == BINDING_SCALE,
                f"mapping={data.get('mapping')}",
            )
    except Exception:
        # Caller still deletes the binding in the finally block.
        raise
    return binding_id


def delete_binding(checks: Checks, client: httpx.Client, headers: Dict[str, str], binding_id: Optional[str]) -> None:
    print("\n== M5 twin binding delete ==", flush=True)
    if not binding_id:
        checks.check("DELETE /api/dashboard/twin/bindings/{id} skipped (no binding created)", False)
        return
    deleted = api_call(checks, client, headers, "DELETE", f"/api/dashboard/twin/bindings/{binding_id}")
    if deleted is not None:
        checks.check(
            "DELETE /api/dashboard/twin/bindings/{id} returns 200",
            deleted.status_code == 200,
            f"HTTP {deleted.status_code}",
        )
    remaining = _list_bindings(client, headers)
    ids = {str(item.get("id")) for item in remaining if isinstance(item, dict)}
    checks.check(
        "GET /api/dashboard/twin/bindings no longer lists the deleted binding",
        binding_id not in ids,
        f"remaining={len(remaining)}",
    )


def section_calibration(
    checks: Checks, client: httpx.Client, headers: Dict[str, str], env_values: Dict[str, str]
) -> None:
    print("\n== M5 InfluxDB cycle-time calibration ==", flush=True)
    influx_url = (os.environ.get("INFLUXDB_URL") or env_values.get("INFLUXDB_URL") or "").strip().rstrip("/")
    influx_token = (os.environ.get("INFLUXDB_TOKEN") or env_values.get("INFLUXDB_TOKEN") or "").strip()
    influx_org = (os.environ.get("INFLUXDB_ORG") or env_values.get("INFLUXDB_ORG") or "mes").strip()
    influx_bucket = (os.environ.get("INFLUXDB_BUCKET") or env_values.get("INFLUXDB_BUCKET") or "mes_metrics").strip()
    if not influx_url or not influx_token:
        checks.check(
            "InfluxDB configuration available (INFLUXDB_URL / INFLUXDB_TOKEN)",
            False,
            "set INFLUXDB_URL and INFLUXDB_TOKEN in the environment or .env",
        )
        return

    # Deterministic hourly grid two hours in the past: re-runs within the same hour overwrite the
    # same 40 series points (sampleCount stays exactly 40); later hours use a disjoint window.
    anchor = (int(time.time()) // 3600) * 3600 - 7200
    first_ts = anchor + 10
    last_ts = anchor + 10 * CALIBRATION_SAMPLES
    range_from = first_ts - 5
    range_to = last_ts + 5
    # Small drift that changes every second so the suggested mean differs from any previous apply.
    drift = ((time.time_ns() // 1_000_000_000) % 1000) * 0.0001
    lines = []
    for index in range(CALIBRATION_SAMPLES):
        timestamp = anchor + 10 * (index + 1)
        value = round(6.0 + drift + 0.25 * math.sin(index * 1.3), 4)
        lines.append(f"{INFLUX_MEASUREMENT},{INFLUX_TAG}={STATION_ID} {INFLUX_FIELD}={value} {timestamp}")
    line_protocol = "\n".join(lines) + "\n"

    try:
        with httpx.Client(base_url=influx_url, timeout=30.0, trust_env=False) as influx:
            write_response = influx.post(
                "/api/v2/write",
                params={"org": influx_org, "bucket": influx_bucket, "precision": "s"},
                content=line_protocol.encode("utf-8"),
                headers={"Authorization": f"Token {influx_token}", "Content-Type": "text/plain; charset=utf-8"},
            )
    except httpx.HTTPError as exc:
        checks.check("InfluxDB write of 40 station_cycle_time samples reachable", False, f"{type(exc).__name__}: {exc}")
        return
    checks.check(
        "InfluxDB write of 40 station_cycle_time samples (st_20, cycle_time, seconds) succeeds",
        write_response.status_code in (200, 204),
        f"HTTP {write_response.status_code} {short(write_response.text, 120)}",
    )
    if write_response.status_code not in (200, 204):
        return

    fit_request = {
        "scenarioId": SCENARIO_ID,
        "stationId": STATION_ID,
        "from": iso_utc(range_from),
        "to": iso_utc(range_to),
    }
    fit_response = api_call(checks, client, headers, "POST", "/api/dashboard/sim-calibration/fit", json=fit_request)
    if fit_response is None:
        return
    fit = unwrap(fit_response) or {}
    suggested = fit.get("suggestedDistribution") or {}
    stats = fit.get("stats") or {}
    checks.check(
        "POST /api/dashboard/sim-calibration/fit reads real InfluxDB data (influxEnabled, sampleCount=40)",
        fit.get("influxEnabled") is True and fit.get("sampleCount") == CALIBRATION_SAMPLES and stats.get("count") == CALIBRATION_SAMPLES,
        f"influxEnabled={fit.get('influxEnabled')}, sampleCount={fit.get('sampleCount')}",
    )
    checks.check(
        "fit suggests a normal distribution around ~6.0s with realistic stats",
        suggested.get("dist") == "normal"
        and isinstance(suggested.get("mean"), (int, float))
        and abs(float(suggested.get("mean")) - 6.0) < 0.3
        and isinstance(suggested.get("stdDev"), (int, float))
        and float(suggested.get("stdDev")) > 0,
        f"dist={suggested.get('dist')}, mean={suggested.get('mean')}, stdDev={suggested.get('stdDev')}",
    )
    checks.check(
        "fit compares against the live sim scenario (simAvailable & stationFound)",
        fit.get("simAvailable") is True and fit.get("stationFound") is True and fit.get("simError") in (None, ""),
        f"simAvailable={fit.get('simAvailable')}, stationFound={fit.get('stationFound')}, simError={fit.get('simError')}",
    )
    previous = fit.get("currentDistribution") or {}
    if not suggested.get("dist"):
        return

    apply_response = api_call(
        checks, client, headers, "POST", "/api/dashboard/sim-calibration/apply",
        json={"scenarioId": SCENARIO_ID, "stationId": STATION_ID, "distribution": suggested, "approved": True},
    )
    if apply_response is None:
        return
    applied = unwrap(apply_response) or {}
    checks.check(
        "POST /api/dashboard/sim-calibration/apply writes the approved distribution and records audit",
        apply_response.status_code == 200
        and applied.get("approved") is True
        and (applied.get("distribution") or {}).get("dist") == suggested.get("dist")
        and abs(float((applied.get("distribution") or {}).get("mean", -1)) - float(suggested.get("mean"))) < 1e-6
        and applied.get("auditAction") == "sim.calibration.apply"
        and applied.get("auditRecorded") is True,
        f"auditRecorded={applied.get('auditRecorded')}, previous={short(previous, 100)}",
    )

    scenario_response = api_call(checks, client, headers, "GET", f"/api/sim/v1/scenarios/{SCENARIO_ID}")
    if scenario_response is not None:
        scenario = body_json(scenario_response) or {}
        station = find_station(scenario, STATION_ID) or {}
        cycle_time = (station.get("process") or {}).get("cycleTime") or {}
        same_after = (
            cycle_time.get("dist") == suggested.get("dist")
            and abs(float(cycle_time.get("mean", -1)) - float(suggested.get("mean"))) < 1e-6
            and abs(float(cycle_time.get("stdDev", -1)) - float(suggested.get("stdDev"))) < 1e-6
        )
        checks.check(
            "sim GET /api/sim/v1/scenarios/scn_inspection_line shows st_20.process.cycleTime updated",
            same_after,
            f"cycleTime={short(cycle_time, 160)}",
        )
        changed = short(cycle_time, 200) != short(previous, 200)
        checks.check(
            "st_20.process.cycleTime changed compared with the pre-apply distribution",
            changed,
            f"before={short(previous, 100)} -> after={short(cycle_time, 100)}",
        )


def section_dispatch(
    checks: Checks, client: httpx.Client, headers: Dict[str, str], example: Dict[str, Any], snapshot_id: Optional[str]
) -> None:
    print("\n== M6 parameter dispatch ==", flush=True)
    created = api_call(
        checks, client, headers, "POST", "/api/dashboard/dispatch/batches",
        json={"scenario": example, "snapshotId": snapshot_id, "note": "verify-live-mes"},
    )
    if created is None:
        return
    batch = unwrap(created) or {}
    batch_id = str(batch.get("id") or "")
    commands = batch.get("commands") or []
    devices = sorted({str(c.get("deviceId")) for c in commands})
    addresses = [c.get("address") for c in commands]
    checks.check(
        "POST /api/dashboard/dispatch/batches creates a DRAFT batch with generated commands",
        bool(batch_id)
        and batch.get("status") == "DRAFT"
        and batch.get("scenarioId") == SCENARIO_ID
        and len(commands) == 16
        and addresses[:4] == ["holding:40001", "holding:40002", "holding:40003", "holding:40011"]
        and all(devices),
        f"id={batch_id}, commands={len(commands)}, devices={devices}",
    )
    checks.check(
        "generated commands are covered by the seeded whitelist (create accepted, device resolved)",
        created.status_code == 200 and all(d in (SCENARIO_ID, "line-mes-01", "PLC-01") for d in devices),
        f"devices={devices}",
    )
    if not batch_id:
        return

    dry_run = api_call(checks, client, headers, "POST", f"/api/dashboard/dispatch/batches/{batch_id}/dry-run")
    if dry_run is not None:
        data = unwrap(dry_run) or {}
        events = data.get("events") or []
        dry_events = [e for e in events if e.get("type") == "DRY_RUN"]
        planned = ((dry_events[-1].get("detail") or {}).get("planned") if dry_events else None) or []
        checks.check(
            "dry-run validates the whitelist and emits planned commands without contacting devices",
            dry_run.status_code == 200 and data.get("status") == "DRY_RUN" and len(planned) == len(commands),
            f"status={data.get('status')}, planned={len(planned)}",
        )

    approved = api_call(
        checks, client, headers, "POST", f"/api/dashboard/dispatch/batches/{batch_id}/approve",
        extra_headers={"X-Approved-By": "live-test"},
    )
    if approved is not None:
        data = unwrap(approved) or {}
        checks.check(
            "approve (X-Approved-By: live-test) moves the batch to APPROVED",
            approved.status_code == 200 and data.get("status") == "APPROVED" and data.get("approvedBy") == "live-test",
            f"status={data.get('status')}, approvedBy={data.get('approvedBy')}",
        )
    else:
        return

    dispatched = api_call(
        checks, client, headers, "POST", f"/api/dashboard/dispatch/batches/{batch_id}/dispatch",
        timeout=120.0,
    )
    dispatch_status = ""
    if dispatched is not None:
        data = unwrap(dispatched) or {}
        dispatch_status = str(data.get("status") or "")
        cmds = data.get("commands") or []
        statuses = sorted({str(c.get("status")) for c in cmds})
        events = data.get("events") or []
        event_types = [e.get("type") for e in events]
        if dispatch_status == "FAILED":
            checks.check(
                "dispatch without a device gateway records per-command failures and batch FAILED (no 500)",
                dispatched.status_code == 200
                and statuses == ["FAILED"]
                and len(cmds) == len(commands)
                and all(str(c.get("errorMessage") or "").strip() for c in cmds)
                and "DISPATCH_START" in event_types
                and "DISPATCH_FAILED" in event_types,
                f"status={dispatch_status}, commandStatuses={statuses}, sampleError={short(cmds[0].get('errorMessage') if cmds else '', 90)}",
            )
        elif dispatch_status == "COMPLETED":
            checks.check(
                "dispatch with a live device gateway acknowledges all commands and batch COMPLETED",
                dispatched.status_code == 200 and statuses == ["ACKED"] and "DISPATCH_COMPLETED" in event_types,
                f"status={dispatch_status}, commandStatuses={statuses}",
            )
        else:
            checks.check(
                "dispatch returns a terminal batch status (FAILED or COMPLETED)",
                False,
                f"status={dispatch_status}, commandStatuses={statuses}",
            )

    rolled = api_call(checks, client, headers, "POST", f"/api/dashboard/dispatch/batches/{batch_id}/rollback")
    if rolled is not None:
        data = unwrap(rolled) or {}
        events = [e.get("type") for e in (data.get("events") or [])]
        ok_rollback = data.get("status") == "ROLLED_BACK" and "ROLLBACK" in events
        if dispatch_status == "COMPLETED":
            # With a real device gateway that is now unreachable, rollback may keep the batch FAILED.
            ok_rollback = data.get("status") in ("ROLLED_BACK", "FAILED") and any(
                e in events for e in ("ROLLBACK", "ROLLBACK_FAILED")
            )
        checks.check(
            "rollback transitions the batch to ROLLED_BACK",
            rolled.status_code == 200 and ok_rollback,
            f"status={data.get('status')}, events={events}",
        )

    fetched = api_call(checks, client, headers, "GET", f"/api/dashboard/dispatch/batches/{batch_id}")
    if fetched is not None:
        data = unwrap(fetched) or {}
        event_types = [e.get("type") for e in (data.get("events") or [])]
        expected_event = "DISPATCH_COMPLETED" if dispatch_status == "COMPLETED" else "DISPATCH_FAILED"
        required = ["CREATED", "DRY_RUN", "APPROVE", "DISPATCH_START", expected_event, "ROLLBACK"]
        checks.check(
            "GET /api/dashboard/dispatch/batches/{id} shows persisted commands and full event log",
            fetched.status_code == 200
            and len(data.get("commands") or []) == len(commands)
            and all(e in event_types for e in required),
            f"events={event_types}",
        )

    # Whitelist CRUD.
    device = f"live-verify-{uuid.uuid4().hex[:8]}"
    wl_created = api_call(
        checks, client, headers, "POST", "/api/dashboard/dispatch/whitelist",
        json={"deviceId": device, "addressPattern": "holding:402*", "dataType": "UInt16", "enabled": True, "remark": "verify"},
    )
    if wl_created is None:
        return
    wl = unwrap(wl_created) or {}
    wl_id = str(wl.get("id") or "")
    checks.check(
        "POST /api/dashboard/dispatch/whitelist creates a whitelist entry",
        bool(wl_id) and wl.get("deviceId") == device and wl.get("addressPattern") == "holding:402*",
        f"id={wl_id}",
    )
    if not wl_id:
        return
    try:
        wl_list = api_call(checks, client, headers, "GET", "/api/dashboard/dispatch/whitelist")
        if wl_list is not None:
            items = unwrap(wl_list) or []
            ids = {str(item.get("id")) for item in items if isinstance(item, dict)}
            checks.check(
                "GET /api/dashboard/dispatch/whitelist lists seeded rows and the new entry",
                wl_list.status_code == 200 and wl_id in ids and len(items) >= 7,
                f"count={len(items)}",
            )
        wl_updated = api_call(
            checks, client, headers, "PUT", f"/api/dashboard/dispatch/whitelist/{wl_id}",
            json={"deviceId": device, "addressPattern": "holding:402*", "dataType": "*", "enabled": True, "remark": "verify updated"},
        )
        if wl_updated is not None:
            data = unwrap(wl_updated) or {}
            checks.check(
                "PUT /api/dashboard/dispatch/whitelist/{id} updates the entry",
                data.get("dataType") == "*" and data.get("remark") == "verify updated",
                f"dataType={data.get('dataType')}, remark={data.get('remark')}",
            )
        wl_disabled = api_call(
            checks, client, headers, "PATCH", f"/api/dashboard/dispatch/whitelist/{wl_id}/enabled",
            params={"enabled": "false"},
        )
        if wl_disabled is not None:
            data = unwrap(wl_disabled) or {}
            checks.check(
                "PATCH /api/dashboard/dispatch/whitelist/{id}/enabled?enabled=false disables the entry",
                data.get("enabled") == 0,
                f"enabled={data.get('enabled')}",
            )
    finally:
        wl_deleted = api_call(checks, client, headers, "DELETE", f"/api/dashboard/dispatch/whitelist/{wl_id}")
        if wl_deleted is not None:
            checks.check("DELETE /api/dashboard/dispatch/whitelist/{id} returns 200", wl_deleted.status_code == 200)


def section_exceptions(checks: Checks, client: httpx.Client, headers: Dict[str, str]) -> None:
    print("\n== M6 exception grading ==", flush=True)
    rules_response = api_call(checks, client, headers, "GET", "/api/dashboard/exception-rules")
    if rules_response is not None:
        rules = unwrap(rules_response) or []
        by_id = {int(r.get("id")): r for r in rules if isinstance(r, dict) and str(r.get("id", "")).isdigit()}
        expected_levels = {1: "AUTO_RESOLVE", 2: "DEGRADE", 3: "DEGRADE", 4: "MANUAL"}
        priorities = [r.get("priority") for r in rules if isinstance(r, dict)]
        checks.check(
            "GET /api/dashboard/exception-rules lists the 4 seeded rules ordered by priority",
            rules_response.status_code == 200
            and all(by_id.get(rule_id, {}).get("level") == level for rule_id, level in expected_levels.items())
            and priorities == sorted(priorities, reverse=True),
            f"count={len(rules)}, ids={sorted(by_id)}",
        )

    # Rule CRUD round-trip (create -> update -> get -> delete).
    rule_name = f"verify-live-rule-{uuid.uuid4().hex[:8]}"
    rule_created = api_call(
        checks, client, headers, "POST", "/api/dashboard/exception-rules",
        json={
            "name": rule_name, "priority": 55, "enabled": True,
            "conditionJson": '{"liveVerifyFlag":true}', "level": "MANUAL", "actionConfig": '{"notify":false}',
        },
    )
    if rule_created is not None:
        rule = unwrap(rule_created) or {}
        rule_id = str(rule.get("id") or "")
        checks.check(
            "POST /api/dashboard/exception-rules creates a rule",
            bool(rule_id) and rule.get("name") == rule_name and rule.get("level") == "MANUAL",
            f"id={rule_id}",
        )
        if rule_id:
            try:
                updated_rule = api_call(
                    checks, client, headers, "PUT", f"/api/dashboard/exception-rules/{rule_id}",
                    json={
                        "name": rule_name, "priority": 56, "enabled": False,
                        "conditionJson": '{"liveVerifyFlag":true}', "level": "MANUAL", "actionConfig": '{"notify":false}',
                    },
                )
                if updated_rule is not None:
                    data = unwrap(updated_rule) or {}
                    checks.check(
                        "PUT /api/dashboard/exception-rules/{id} updates the rule",
                        data.get("priority") == 56 and data.get("enabled") == 0,
                        f"priority={data.get('priority')}, enabled={data.get('enabled')}",
                    )
                fetched_rule = api_call(checks, client, headers, "GET", f"/api/dashboard/exception-rules/{rule_id}")
                if fetched_rule is not None:
                    data = unwrap(fetched_rule) or {}
                    checks.check(
                        "GET /api/dashboard/exception-rules/{id} returns the updated rule",
                        data.get("priority") == 56 and data.get("enabled") == 0,
                        f"priority={data.get('priority')}, enabled={data.get('enabled')}",
                    )
            finally:
                rule_deleted = api_call(checks, client, headers, "DELETE", f"/api/dashboard/exception-rules/{rule_id}")
                if rule_deleted is not None:
                    checks.check("DELETE /api/dashboard/exception-rules/{id} returns 200", rule_deleted.status_code == 200)

    # 1) CRITICAL alarm -> seeded rule 1 -> AUTO_RESOLVE.
    case_auto = api_call(
        checks, client, headers, "POST", "/api/dashboard/exceptions/evaluate",
        json={
            "sourceType": "ALARM", "sourceId": "ALM-VERIFY-1", "deviceId": "DEV-001",
            "title": "verify: critical alarm", "detail": "critical device alarm",
            "facts": {"alarmLevel": "CRITICAL", "source": "device"},
        },
    )
    auto_case: Dict[str, Any] = {}
    if case_auto is not None:
        auto_case = unwrap(case_auto) or {}
        checks.check(
            "evaluate {alarmLevel: CRITICAL, source: device} -> AUTO_RESOLVE / AUTO_RESOLVED (rule 1)",
            auto_case.get("level") == "AUTO_RESOLVE"
            and auto_case.get("action") == "AUTO_RESOLVE"
            and auto_case.get("status") == "AUTO_RESOLVED"
            and str(auto_case.get("ruleId")) == "1"
            and auto_case.get("handledBy") == "system"
            and bool(auto_case.get("aiSuggestion")),
            f"id={auto_case.get('id')}, level={auto_case.get('level')}, status={auto_case.get('status')}",
        )

    # 2) Device FAULT -> seeded rule 2 -> DEGRADE (device marked degraded).
    case_degrade = api_call(
        checks, client, headers, "POST", "/api/dashboard/exceptions/evaluate",
        json={
            "sourceType": "DEVICE", "deviceId": "DEV-001",
            "title": "verify: device fault", "detail": "device fault facts",
            "facts": {"deviceStatus": "FAULT"},
        },
    )
    degrade_case: Dict[str, Any] = {}
    if case_degrade is not None:
        degrade_case = unwrap(case_degrade) or {}
        checks.check(
            "evaluate {deviceStatus: FAULT} -> DEGRADE / DEGRADED (rule 2)",
            degrade_case.get("level") == "DEGRADE"
            and degrade_case.get("action") == "DEGRADE"
            and degrade_case.get("status") == "DEGRADED"
            and str(degrade_case.get("ruleId")) == "2",
            f"id={degrade_case.get('id')}, level={degrade_case.get('level')}, status={degrade_case.get('status')}",
        )
        degraded = api_call(checks, client, headers, "GET", "/api/dashboard/exceptions/degraded")
        if degraded is not None:
            items = unwrap(degraded) or []
            match = [i for i in items if isinstance(i, dict) and i.get("deviceId") == "DEV-001"]
            checks.check(
                "GET /api/dashboard/exceptions/degraded includes DEV-001 with the case id",
                degraded.status_code == 200
                and any(str(i.get("caseId")) == str(degrade_case.get("id")) for i in match),
                f"count={len(items)}",
            )

    # 3) No rule match -> MANUAL fallback -> escalate -> resolve.
    case_manual = api_call(
        checks, client, headers, "POST", "/api/dashboard/exceptions/evaluate",
        json={
            "sourceType": "MANUAL", "title": "verify: manual fallback", "detail": "no rule matches",
            "facts": {"unmatchedFact": "verify"},
        },
    )
    manual_case: Dict[str, Any] = {}
    if case_manual is not None:
        manual_case = unwrap(case_manual) or {}
        checks.check(
            "evaluate unmatched facts -> MANUAL / OPEN fallback (ruleId null)",
            manual_case.get("level") == "MANUAL"
            and manual_case.get("action") == "MANUAL"
            and manual_case.get("status") == "OPEN"
            and manual_case.get("ruleId") is None,
            f"id={manual_case.get('id')}, status={manual_case.get('status')}",
        )
        manual_id = manual_case.get("id")
        if manual_id:
            escalated = api_call(
                checks, client, headers, "POST", f"/api/dashboard/exceptions/{manual_id}/escalate",
                json={"handledBy": "live-test", "remark": "verify escalate"},
            )
            if escalated is not None:
                data = unwrap(escalated) or {}
                checks.check(
                    "POST /api/dashboard/exceptions/{id}/escalate moves MANUAL OPEN -> ESCALATED",
                    data.get("status") == "ESCALATED" and data.get("handledBy") == "live-test",
                    f"status={data.get('status')}, handledBy={data.get('handledBy')}",
                )
            resolved = api_call(
                checks, client, headers, "POST", f"/api/dashboard/exceptions/{manual_id}/resolve",
                json={"handledBy": "live-test", "remark": "verify resolve"},
            )
            if resolved is not None:
                data = unwrap(resolved) or {}
                checks.check(
                    "POST /api/dashboard/exceptions/{id}/resolve moves ESCALATED -> RESOLVED",
                    data.get("status") == "RESOLVED" and data.get("handledBy") == "live-test" and bool(data.get("handledAt")),
                    f"status={data.get('status')}, handledAt={data.get('handledAt')}",
                )
            fetched = api_call(checks, client, headers, "GET", f"/api/dashboard/exceptions/{manual_id}")
            if fetched is not None:
                data = unwrap(fetched) or {}
                checks.check(
                    "GET /api/dashboard/exceptions/{id} shows the persisted RESOLVED case with facts",
                    data.get("status") == "RESOLVED" and (data.get("facts") or {}).get("unmatchedFact") == "verify",
                    f"status={data.get('status')}",
                )

    # Resolve the DEGRADED case so the in-memory degraded registry is cleared again.
    degrade_id = degrade_case.get("id")
    if degrade_id:
        resolved_degrade = api_call(
            checks, client, headers, "POST", f"/api/dashboard/exceptions/{degrade_id}/resolve",
            json={"handledBy": "live-test", "remark": "verify cleanup"},
        )
        if resolved_degrade is not None:
            data = unwrap(resolved_degrade) or {}
            checks.check(
                "resolve a DEGRADED case -> RESOLVED and cleared from degraded list",
                data.get("status") == "RESOLVED",
                f"status={data.get('status')}",
            )
        degraded_after = api_call(checks, client, headers, "GET", "/api/dashboard/exceptions/degraded")
        if degraded_after is not None:
            items = unwrap(degraded_after) or []
            checks.check(
                "GET /api/dashboard/exceptions/degraded no longer lists the resolved DEV-001 case",
                not any(isinstance(i, dict) and str(i.get("caseId")) == str(degrade_id) for i in items),
                f"count={len(items)}",
            )

    listed = api_call(checks, client, headers, "GET", "/api/dashboard/exceptions")
    if listed is not None:
        items = unwrap(listed) or []
        ids = {str(i.get("id")) for i in items if isinstance(i, dict)}
        expected_ids = {str(c.get("id")) for c in (auto_case, degrade_case, manual_case) if c.get("id")}
        checks.check(
            "GET /api/dashboard/exceptions lists the persisted cases",
            listed.status_code == 200 and bool(expected_ids) and expected_ids.issubset(ids),
            f"count={len(items)}, expected={sorted(expected_ids)}",
        )
    filtered = api_call(checks, client, headers, "GET", "/api/dashboard/exceptions", params={"status": "RESOLVED"})
    if filtered is not None:
        items = unwrap(filtered) or []
        manual_id = manual_case.get("id")
        checks.check(
            "GET /api/dashboard/exceptions?status=RESOLVED filters correctly",
            filtered.status_code == 200
            and all(isinstance(i, dict) and i.get("status") == "RESOLVED" for i in items)
            and any(str(i.get("id")) == str(manual_id) for i in items if isinstance(i, dict)),
            f"count={len(items)}",
        )


def section_websocket(
    checks: Checks, client: httpx.Client, headers: Dict[str, str], token: str, base_url: str
) -> None:
    print("\n== M5 real-time sync: Kafka mes-device-data -> WebSocket twin.point.update ==", flush=True)
    try:
        import websocket  # type: ignore
    except ImportError:
        checks.skip("WebSocket twin.point.update delivery", "python package websocket-client is not installed")
        return

    if base_url.startswith("https://"):
        ws_base = "wss://" + base_url[len("https://"):]
    elif base_url.startswith("http://"):
        ws_base = "ws://" + base_url[len("http://"):]
    else:
        ws_base = base_url
    ws_url = f"{ws_base.rstrip('/')}/api/ws/dashboard?token={token}"

    websocket_conn = None
    try:
        try:
            websocket_conn = websocket.create_connection(
                ws_url, timeout=10, origin="http://localhost:3000", suppress_origin=False
            )
        except Exception as exc:
            checks.check("WebSocket /api/ws/dashboard connects through the gateway with JWT", False, f"{type(exc).__name__}: {exc}")
            return
        checks.check("WebSocket /api/ws/dashboard connects through the gateway with JWT", True)

        telemetry = {
            "deviceId": BINDING_DEVICE,
            "status": "ONLINE",
            "dataType": "modbus-tcp",
            "data": {"holding": {"40001": BINDING_RAW}, "temperature": 42.5, "speed": 100},
        }
        try:
            produced = subprocess.run(
                [
                    "docker", "exec", "-i", KAFKA_CONTAINER,
                    "kafka-console-producer", "--bootstrap-server", KAFKA_BOOTSTRAP, "--topic", KAFKA_TOPIC,
                ],
                input=json.dumps(telemetry) + "\n",
                text=True,
                capture_output=True,
                timeout=30,
                check=False,
            )
        except (OSError, subprocess.SubprocessError) as exc:
            checks.check("Produce telemetry to Kafka topic mes-device-data", False, f"{type(exc).__name__}: {exc}")
            return
        if produced.returncode != 0:
            checks.check(
                "Produce telemetry to Kafka topic mes-device-data", False,
                f"exit={produced.returncode} {short(produced.stderr or produced.stdout, 160)}",
            )
            return
        checks.check("Produce telemetry to Kafka topic mes-device-data", True)

        found: Optional[Dict[str, Any]] = None
        deadline = time.time() + 25.0
        received = 0
        while time.time() < deadline:
            remaining = max(0.5, min(5.0, deadline - time.time()))
            try:
                websocket_conn.settimeout(remaining)
                raw = websocket_conn.recv()
            except Exception as exc:
                # recv timeout just means "no message yet"; keep polling until the deadline
                if "timed out" in str(exc).lower() or type(exc).__name__ == "WebSocketTimeoutException":
                    continue
                checks.check("Receive WebSocket messages", False, f"{type(exc).__name__}: {exc}")
                break
            if not raw:
                continue
            received += 1
            try:
                message = json.loads(raw)
            except Exception:
                continue
            if isinstance(message, dict) and message.get("type") == "twin.point.update" and message.get("deviceId") == BINDING_DEVICE:
                updates = message.get("updates") or []
                if any(
                    u.get("modelInstanceId") == BINDING_MODEL
                    and u.get("property") == BINDING_PROPERTY
                    and u.get("value") == BINDING_EXPECTED
                    and u.get("rawValue") == BINDING_RAW
                    for u in updates if isinstance(u, dict)
                ):
                    found = message
                    break

        checks.check(
            "WebSocket receives twin.point.update with st_20.speed = 12.0 (raw 120 * scale 0.1)",
            found is not None,
            f"messagesSeen={received}, message={short(found, 240)}" if found else f"messagesSeen={received}",
        )
    finally:
        if websocket_conn is not None:
            try:
                websocket_conn.close()
            except Exception:
                pass


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------

def parse_args(argv: Optional[List[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Live full-stack verification for Virtual Path MES via the API gateway (stack + sim must be running).",
    )
    parser.add_argument(
        "--base-url",
        default=os.environ.get("MES_GATEWAY_URL", "http://localhost:9090"),
        help="API gateway base URL (default: %(default)s)",
    )
    parser.add_argument("--username", default=os.environ.get("MES_USERNAME", "admin"), help="login username (default: %(default)s)")
    parser.add_argument("--password", default=os.environ.get("MES_PASSWORD", "admin123"), help="login password (default: admin123 / MES_PASSWORD)")
    parser.add_argument("--skip-ws", action="store_true", help="skip the Kafka -> WebSocket realtime check")
    parser.add_argument("--timeout", type=float, default=120.0, help="default HTTP timeout in seconds (default: %(default)s)")
    return parser.parse_args(argv)


def main(argv: Optional[List[str]] = None) -> int:
    args = parse_args(argv)
    checks = Checks()
    env_values = load_dotenv(ENV_FILE)
    if not EXAMPLE_SCENARIO.is_file():
        print(f"[FAIL] scenario example not found: {EXAMPLE_SCENARIO}", flush=True)
        return 1
    example = json.loads(EXAMPLE_SCENARIO.read_text(encoding="utf-8"))

    print(f"Virtual Path MES live verification -> {args.base_url}", flush=True)
    with httpx.Client(base_url=args.base_url, timeout=args.timeout, trust_env=False) as client:
        token, headers = section_login(checks, client, args.username, args.password)
        if not token:
            return checks.summary()

        sim_state: Dict[str, Any] = {}
        try:
            sim_state = section_sim(checks, client, headers, example)
        except Exception as exc:  # keep going with independent sections
            checks.check("Sim section completed without unexpected error", False, f"{type(exc).__name__}: {exc}")

        try:
            section_orchestrator(checks, client, headers)
        except Exception as exc:
            checks.check("Orchestrator section completed without unexpected error", False, f"{type(exc).__name__}: {exc}")

        binding_id: Optional[str] = None
        try:
            binding_id = section_bindings(checks, client, headers)
            if binding_id and not args.skip_ws:
                try:
                    section_websocket(checks, client, headers, token, args.base_url)
                except Exception as exc:
                    checks.check("WebSocket section completed without unexpected error", False, f"{type(exc).__name__}: {exc}")
            elif args.skip_ws:
                checks.skip("WebSocket twin.point.update delivery", "--skip-ws")
        except Exception as exc:
            checks.check("Bindings section completed without unexpected error", False, f"{type(exc).__name__}: {exc}")
        finally:
            try:
                delete_binding(checks, client, headers, binding_id)
            except Exception as exc:
                checks.check("Binding cleanup completed without unexpected error", False, f"{type(exc).__name__}: {exc}")

        try:
            section_calibration(checks, client, headers, env_values)
        except Exception as exc:
            checks.check("Calibration section completed without unexpected error", False, f"{type(exc).__name__}: {exc}")

        try:
            section_dispatch(checks, client, headers, example, sim_state.get("snapshotId"))
        except Exception as exc:
            checks.check("Dispatch section completed without unexpected error", False, f"{type(exc).__name__}: {exc}")

        try:
            section_exceptions(checks, client, headers)
        except Exception as exc:
            checks.check("Exceptions section completed without unexpected error", False, f"{type(exc).__name__}: {exc}")

    return checks.summary()


if __name__ == "__main__":
    sys.exit(main())
