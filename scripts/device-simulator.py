#!/usr/bin/env python3
"""Headless device simulator for local development and server demos.

Uses only the Python standard library (urllib) so it can run anywhere without
installing third-party packages. It logs in through the API gateway, loads
existing devices (or uses --devices) and periodically posts simulated telemetry
to ``POST /api/dashboard/device/simulate``.

Examples:
    python scripts/device-simulator.py --once
    python scripts/device-simulator.py --devices DEV-001,DEV-002 --interval 2
    MES_PASSWORD=... python scripts/device-simulator.py --limit 10
"""
from __future__ import annotations

import argparse
import json
import os
import random
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime
from typing import Any, Dict, List


def request_json(method: str, url: str, token: str = "", body: Any = None, timeout: float = 10.0) -> Dict[str, Any]:
    headers = {"Accept": "application/json"}
    data = None
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
            return json.loads(raw) if raw else {}
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"{method} {url} -> HTTP {exc.code}: {raw[:300]}") from exc
    except urllib.error.URLError as exc:
        raise RuntimeError(f"{method} {url} -> {exc.reason}") from exc


def login(api: str, username: str, password: str) -> str:
    res = request_json("POST", f"{api}/api/auth/login", body={"username": username, "password": password})
    token = (res.get("data") or {}).get("token")
    if not token:
        raise RuntimeError(f"Login failed: {res.get('message') or res}")
    return token


def fetch_devices(api: str, token: str) -> List[Dict[str, Any]]:
    res = request_json("GET", f"{api}/api/dashboard/devices", token=token)
    data = res.get("data")
    if isinstance(data, dict):
        data = data.get("data") or data.get("value") or data.get("records")
    return [d for d in (data or []) if isinstance(d, dict) and d.get("deviceCode")]


def simulate_round(api: str, token: str, devices: List[Dict[str, Any]], jitter: float) -> int:
    sent = 0
    for dev in devices:
        base_temp = float(dev.get("temperature") or 45.0)
        base_speed = float(dev.get("speed") or 1200.0)
        temperature = round(max(0.0, base_temp + random.uniform(-jitter, jitter)), 2)
        speed = round(max(0.0, base_speed + random.uniform(-jitter * 40, jitter * 40)), 2)
        status = dev.get("status") or "ONLINE"
        if status == "OFFLINE":
            speed = 0.0
        elif status == "ONLINE" and temperature > 70:
            status = "ALARM"
        payload = {
            "deviceCode": dev["deviceCode"],
            "deviceName": dev.get("deviceName") or dev["deviceCode"],
            "deviceType": dev.get("deviceType") or "CNC",
            "status": status,
            "temperature": temperature,
            "speed": speed,
            "lastHeartbeat": datetime.now().isoformat(timespec="seconds"),
        }
        request_json("POST", f"{api}/api/dashboard/device/simulate", token=token, body=payload)
        sent += 1
    return sent


def main() -> int:
    parser = argparse.ArgumentParser(description="Headless MES device simulator (HTTP channel)")
    parser.add_argument("--api", default=os.environ.get("MES_API_URL", "http://localhost:9090"),
                        help="API gateway base URL (default: http://localhost:9090)")
    parser.add_argument("--username", default=os.environ.get("MES_USERNAME", "admin"),
                        help="Login username (default: admin, or MES_USERNAME)")
    parser.add_argument("--password", default=os.environ.get("MES_PASSWORD", "admin123"),
                        help="Login password (default: admin123 for local demo, or MES_PASSWORD)")
    parser.add_argument("--devices", default="",
                        help="Comma-separated device codes to simulate (default: first N existing devices)")
    parser.add_argument("--limit", type=int, default=5,
                        help="Maximum number of existing devices to load when --devices is empty (default: 5)")
    parser.add_argument("--interval", type=float, default=2.0,
                        help="Seconds between simulation rounds (default: 2.0)")
    parser.add_argument("--jitter", type=float, default=1.5,
                        help="Temperature jitter in degrees Celsius (default: 1.5)")
    parser.add_argument("--once", action="store_true",
                        help="Send one simulation round and exit")
    args = parser.parse_args()

    api = args.api.rstrip("/")
    if args.interval < 0.2:
        parser.error("--interval must be >= 0.2 seconds")

    try:
        token = login(api, args.username, args.password)
    except Exception as exc:  # noqa: BLE001
        print(f"[device-simulator] {exc}", file=sys.stderr)
        return 1

    if args.devices.strip():
        codes = [c.strip() for c in args.devices.split(",") if c.strip()]
        devices = [{"deviceCode": c, "deviceName": c, "deviceType": "CNC", "status": "ONLINE"} for c in codes]
    else:
        try:
            devices = fetch_devices(api, token)[: max(1, args.limit)]
        except Exception as exc:  # noqa: BLE001
            print(f"[device-simulator] failed to load devices: {exc}", file=sys.stderr)
            return 1
    if not devices:
        print("[device-simulator] no devices found; create devices first or pass --devices", file=sys.stderr)
        return 1

    print(f"[device-simulator] simulating {len(devices)} device(s) via {api}: "
          + ", ".join(d["deviceCode"] for d in devices))
    total = 0
    try:
        while True:
            sent = simulate_round(api, token, devices, args.jitter)
            total += sent
            print(f"[device-simulator] {datetime.now().strftime('%H:%M:%S')} sent {sent} telemetry payload(s) (total {total})")
            if args.once:
                break
            time.sleep(args.interval)
    except KeyboardInterrupt:
        print("\n[device-simulator] stopped")
    except Exception as exc:  # noqa: BLE001
        print(f"[device-simulator] {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
