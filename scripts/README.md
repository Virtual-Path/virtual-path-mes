**English** | [简体中文](README.zh-CN.md)

# scripts — Utility Scripts

## dev.mjs

Cross-platform (Windows / macOS / Linux) local development one-click launcher, with zero third-party dependencies (uses only Node.js built-in modules, Node ≥ 18.18; 22 LTS recommended). Invoke it from the repository root via `npm run dev:*` or `node scripts/dev.mjs <command>`; no need to install `make`.

```bash
npm run dev              # Start infrastructure + 6 Java services + AI + .NET device gateway + frontend
npm run dev:init         # Generate/complete .env (auto-generates local random secrets, does not overwrite existing values)
npm run dev:doctor       # Check toolchain, .env and port usage
npm run dev:status       # View application processes, health checks and Docker container status
npm run dev:logs -- gateway -f   # View/follow logs (service aliases see below)
npm run dev:stop         # Stop application processes (keep Docker infrastructure)
npm run dev:down         # Stop applications and shut down infrastructure (append -- --volumes to clear data volumes)
npm run dev:restart -- --build   # Force recompile then restart applications
npm run dev:build        # Build Java backend + .NET device gateway separately
npm run dev:db -- init|migrate   # Fresh database initialization / execute SQL migrations by version
```

### Common Service Names

`auth` / `workorder` / `process` / `quality` / `dashboard` / `gateway` / `ai` / `device-gateway` / `frontend`; module names such as `mes-auth` are also accepted.

### Conventions and Boundaries

- **Secret security**: `.env` is always ignored by `.gitignore`. The first `npm run dev` or `npm run dev:init` generates `.env` from `.env.example` and fills in random local secrets (`JWT_SECRET` ≥ 32 characters, `MQTT_GATEWAY_PASSWORD`, `MQTT_DEVICE_PASSWORD`, etc.); for local development only — in production, inject secrets via environment variables or a secrets management service. Local runs automatically map `MQTT_GATEWAY_PASSWORD` to the .NET gateway's `Gateway__MqttPassword`.
- **Runtime artifacts**: Logs are written to `logs/dev/<service>.log`, process status to `var/dev/state.json`; both directories are ignored.
- **Background processes**: `up` starts services as independent processes with logs redirected, prints the access URLs, and returns immediately; use `npm run dev:stop` to stop them (on Windows `taskkill /T` terminates the process tree; on Unix-like systems process-group signals are used).
- **Port selection**: Backend/infrastructure use fixed ports (see `docs/DEVELOPMENT.md`); the frontend defaults to `3000`, and if it is occupied it automatically advances to the next free port with a notice; you can also specify it with `--frontend-port <N>` or the `FRONTEND_PORT` environment variable.
- **Database**: When a MySQL container is detected as healthy but `mes_db` does not yet have a `sys_user` table, automatically executes `sql/init.sql` and `sql/V*.sql` (sorted in natural version order); an existing database is not re-initialized — to upgrade, run `npm run dev:db -- migrate`.
- **Dependency preparation**: On first run, automatically runs `mvn package -DskipTests`, `dotnet build`, `npm ci`; if AI dependencies are missing, automatically creates a virtual environment in `mes-ai-service/.venv` and installs `requirements.txt` (`--no-build` can be used to skip automatic build/installation).
- **up options**: `--no-infra`, `--no-ai`, `--no-gateway`, `--no-frontend`, `--build`, `--no-build`, `--frontend-port N`, `--timeout N`; see `npm run dev:help` for full details.

## check-docs.mjs

Zero-dependency documentation checker (`npm run docs:check`). It validates:

- Every English Markdown document has a Simplified Chinese `.zh-CN.md` mirror (and vice versa)
- Each document pair contains a language switcher link at the top
- Relative Markdown links and local images resolve to existing files

```bash
npm run docs:check
```

The same check runs in GitHub Actions CI.

## device-simulator.py

Headless device simulator using only the Python standard library. It logs in through the gateway, loads existing devices (or uses `--devices`), and periodically posts telemetry to `POST /api/dashboard/device/simulate`.

```bash
python scripts/device-simulator.py --once
python scripts/device-simulator.py --devices DEV-001,DEV-002 --interval 2
MES_PASSWORD='<admin password>' python scripts/device-simulator.py --limit 10
```

## ci-smoke.sh

CI smoke test: actually starts the five services auth/workorder/process/quality/gateway, waits for each health check to become ready, then verifies the complete chain through the gateway: "login → access with token → request without token rejected with 401" (requires MySQL/Redis services).

```bash
# Invoked by .github/workflows/ci.yml in GitHub Actions; export JWT_SECRET locally first
export JWT_SECRET=your-secret-at-least-32-chars
bash scripts/ci-smoke.sh
```

## e2e_sim_orchestrator.py

Live end-to-end integration for the M4 AI orchestrator loop, with **no Docker required**: it starts the sibling `virtual-path-sim` jar (temporary scenario/run/snapshot dirs) and `mes-ai-service` (`LLM_PROVIDER=mock`, generated `JWT_SECRET`, temporary `ORCHESTRATOR_DATA_DIR`), creates the `scn_inspection_line` base scenario, runs `POST /orchestrator/scenarios:generate` with 2 variants + snapshot, and asserts candidates, sim runIds, real-sim aggregate KPIs, ranking/recommendation, snapshot persistence, trace retrieval and the approval endpoint (`POST /orchestrator/runs/{runId}/approve`). Only the MySQL/Redis lookups of the AI service's JWT auth are stubbed in memory by the script's internal `--serve-ai` launcher; the JWT signature/claims/RBAC checks are real. Requires Python 3.12 with `mes-ai-service` dependencies and Java 17+; if the sim jar is missing it is built once with `mvn -B -q -DskipTests package` in `../virtual-path-sim`.

```bash
py -3 scripts/e2e_sim_orchestrator.py
py -3 scripts/e2e_sim_orchestrator.py --sim-port 18095 --ai-port 18096 --keep-temp
py -3 scripts/e2e_sim_orchestrator.py --dump-fixtures mes-frontend/src/api/__fixtures__
```

Prints `[PASS]` / `[FAIL]` per check, exits non-zero on failure, and always terminates both child processes. `--dump-fixtures` re-captures the real response fixtures consumed by `mes-frontend/src/api/scenario.fixtures.test.ts`. See `mes-ai-service/README.md` for the full workflow and approval/audit details.

*Last updated: 2026-12-25*

## verify-live-mes.py

Live full-stack verification of the `gateway → services → infrastructure` chain. Unlike `e2e_sim_orchestrator.py` (which needs no Docker), this script assumes the **infrastructure containers are running** (`mes-mysql`, `mes-redis`, `mes-influxdb`, `mes-kafka`; EMQX is not required) and the application stack is already up: `virtual-path-sim` (:8090), `mes-auth` (:8081), `mes-dashboard` (:8085), `mes-gateway` (:9090) and `mes-ai-service` (:8087, `LLM_PROVIDER=mock`, `SIM_SERVICE_URL=http://localhost:8090`). It logs in through the gateway (`admin / admin123` by default, or `MES_USERNAME` / `MES_PASSWORD`), then verifies with a real JWT:

- **Sim API**: scenario list / create / validate, sim-runs + KPIs, NDJSON events (`?from=0&to=600&stationId=st_10`), comparisons and snapshots
- **M4 orchestrator**: `scenarios:generate` (2 variants + snapshot), run trace lookup and approval
- **M5 bindings & realtime sync**: binding CRUD + mapping dry-run; produces a telemetry message to Kafka `mes-device-data` and asserts a `twin.point.update` arrives on `/api/ws/dashboard` through the gateway
- **M5 InfluxDB calibration**: writes 40 `station_cycle_time` samples for `st_20`, calls `fit`, applies the approved `normal` distribution and confirms `st_20.process.cycleTime` changed in the sim scenario
- **M6 dispatch**: create → dry-run → approve → dispatch → rollback (with the .NET device gateway absent, every command is recorded as `FAILED` and the batch ends `FAILED`, never a 500) plus whitelist CRUD
- **M6 exception grading**: seeded rules, rule CRUD, evaluate `AUTO_RESOLVE` / `DEGRADE` / `MANUAL`, escalate/resolve, degraded list and persistence checks

```bash
py -3 scripts/verify-live-mes.py
py -3 scripts/verify-live-mes.py --base-url http://localhost:9090 --skip-ws
MES_PASSWORD='<admin password>' py -3 scripts/verify-live-mes.py
```

Requires Python 3.10+ with `httpx`, plus `websocket-client` for the WebSocket check and `docker` on `PATH` for the Kafka producer (`--skip-ws` skips the realtime check). InfluxDB settings are read from `INFLUXDB_URL` / `INFLUXDB_TOKEN` / `INFLUXDB_ORG` / `INFLUXDB_BUCKET` (environment or repo-root `.env`). Prints `[PASS]` / `[FAIL]` / `[SKIP]` per check and exits non-zero on failure. Note: it appends dispatch batches, exception cases and audit rows to `mes_db`, and updates the `scn_inspection_line` `st_20` cycle-time distribution in the running sim data directory; bindings, whitelist entries and test rules it creates are deleted afterwards.

---

## demo-reset.mjs

One-command demo data reset (`npm run demo:reset`). Recreates `mes_db` from `sql/init.sql` (latest schema + seed data). Uses the running Docker container `mes-mysql` when present, otherwise falls back to a local `mysql` client using `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_ROOT_PASSWORD` (or `MYSQL_BIN` to point at a specific executable).

```bash
npm run demo:reset
```

Default login after reset: `admin / admin123`. The script is destructive for the `mes_db` database only and requires `MYSQL_ROOT_PASSWORD` in `.env` or the environment.
