**English** | [简体中文](DEPLOYMENT.zh-CN.md)

# Virtual Path MES Server Deployment Guide

> Goal: Deploy the complete MES system (microservices + frontend + AI) on a Linux server and enable the **dynamic device display** (3D digital twin).
> This document is written against the current actual behavior of the code; commands can be copied and run as-is.

---

## 1. Architecture Overview

```
Browser ──https──▶ Cloudflare Tunnel ──http──▶ mes-frontend (nginx:3000, container)
                                                  ├── Static assets (build output baked into image)
                                                  ├── /api/** ──▶ mes-gateway :9090
                                                  │   ├── /api/auth/**      → mes-auth :8081
                                                  │   ├── /api/workorder/** → mes-workorder :8082
                                                  │   ├── /api/process/**   → mes-process :8083
                                                  │   ├── /api/quality/**   → mes-quality :8084
                                                  │   ├── /api/dashboard/** → mes-dashboard :8085
                                                  │   ├── /api/ws/** (WS)   → mes-dashboard :8085
                                                  │   └── /api/ai/**        → mes-ai-service :8087 (StripPrefix=2)
                                                  └── /health (liveness probe)

Middleware: MySQL:3306  Redis:6379  Kafka:9092  Zookeeper:2181  EMQX:1883/18083  InfluxDB:8086
```

**Orchestration file responsibilities (three files layered together):**

| File | Contents | When to Use |
|------|------|--------|
| `docker-compose.yml` | Infrastructure: mysql / redis / influxdb / zookeeper / kafka / emqx + mes-network (can also be used alone for local development) | Required |
| `docker-compose.dev.yml` | 6 Java microservices (build + environment variable anchors) | Required when deploying the backend in containers |
| `docker-compose.prod.yml` | mes-ai-service + mes-frontend (build args) | Layered on for production deployment |

**Dynamic device display data flow:**

```
Device simulator ──HTTP──▶ mes-dashboard(/api/dashboard/device/simulate) ──Redis real-time cache──▶ WebSocket(/api/ws/dashboard) ──▶ frontend 3D twin
```

---

## 2. Server Requirements

| Item | Requirement |
|------|------|
| Operating system | Linux (Alibaba Cloud Linux / Ubuntu 22.04+ / Debian 12 all work) |
| Docker | 20.10+, with the compose v2 plugin |
| CPU | ≥ 4 cores |
| Memory | ≥ 8 GB (MySQL 512M + Kafka 512M + 6 Java services at 512M each + AI 1G + frontend build peak) |
| Disk | ≥ 20 GB available (needed for building frontend node_modules and image layers; 30 GB recommended) |
| Outbound network | AI LLM features need access to the Zhipu API; npm/pip/apt are already configured with Mainland China mirrors |

---

## 3. Quick Deployment (Fresh Server)

### 3.1 Get the Code

```bash
git clone https://github.com/Virtual-Path/virtual-path-mes.git
cd virtual-path-mes
```

> If a server in Mainland China cannot reach GitHub, you can package and upload the project from your local machine (exclude node_modules/.venv/.git, but **JARs must be uploaded separately**; see 3.3).

### 3.2 Configure Environment Variables

```bash
cp .env.example .env
vim .env   # Fill in all "Required for deployment" entries in .env.example (JWT_SECRET, MYSQL_ROOT_PASSWORD, REDIS_PASSWORD, INFLUXDB_TOKEN, INFLUXDB_ADMIN_PASSWORD, EMQX_DEFAULT_PASSWORD, MQTT_GATEWAY_PASSWORD, MQTT_DEVICE_PASSWORD); set ZHIPU_API_KEY as needed
```

See [§4](#4-environment-variable-reference) for the full environment variable list.

### 3.3 Build Java Service JARs [Critical]

The Dockerfiles for the 6 Java services use `COPY target/mes-*.jar` (**Maven does not run inside the image**, so the server does not need Maven or dependency downloads):

**Option A (recommended): Build locally + upload JARs**

```powershell
# Local machine (requires JDK 17 + Maven installed)
mvn package -DskipTests

# Upload the 6 JARs to the corresponding directories on the server
scp mes-*/target/mes-*-1.0.0-SNAPSHOT.jar admin@<SERVER_IP>:/home/admin/virtual-path-mes/
```

**Option B: Build directly on the server** (the server needs JDK 17 + Maven installed)

```bash
cd /home/admin/virtual-path-mes
mvn package -DskipTests
```

> **Common mistake:** When syncing code with rsync, `--exclude target` leaves the server without JARs and causes image builds to fail (`COPY failed: target/... not found`).

### 3.4 Start All Services

```bash
cd /home/admin/virtual-path-mes
docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod.yml up -d --build
```

The first run pulls base images and builds them (see [§5](#5-image-and-build-acceleration-mainland-china-servers) for mirror configuration).

### 3.5 Initialize the Database

**Fresh deployment**: Import only `sql/init.sql` (it already contains the latest structure for all 45 tables, including all fixes such as device_type and the M5/M6 tables):

```bash
docker exec -i mes-mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 mes_db' < sql/init.sql
```

**Upgrading an existing deployment**: Execute the `sql/V*.sql` migrations in natural version order (V2~V29, idempotent and safe to run repeatedly; a fresh installation imports only init.sql):

```bash
# Example: run only V14 (the same applies to the other V*.sql files, in ascending version order)
docker exec -i mes-mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 mes_db' < sql/V14__add_device_type.sql
```

### 3.6 Verify

```bash
docker compose ps                                # All containers should be healthy
curl http://localhost:3000/health                # Frontend nginx → OK
curl http://localhost:9090/actuator/health       # Gateway → {"status":"UP"}
curl http://localhost:8087/api/v1/health         # AI service → {"status":"healthy",...}
```

Open `http://<SERVER_IP>:3000` or your tunnel domain in a browser, log in, and verify: dashboard 3D twin, AI chat, and device data.

### 3.7 MQTT Authentication and Device Access

EMQX runs with username/password authentication (built-in database) and a default-deny ACL; anonymous MQTT clients are rejected.

| Account | Password source | Allowed operations |
|---------|-----------------|--------------------|
| `mes-gateway` | `MQTT_GATEWAY_PASSWORD` | Subscribe only to `mes/device/+/data` and `mes/device/+/status` |
| `mes-device` | `MQTT_DEVICE_PASSWORD` | Publish only to `mes/device/+/data` and `mes/device/+/status` |

- The container entrypoint renders `/opt/emqx/etc/auth-built-in-db-bootstrap.csv` from those two environment variables at startup; no MQTT password is committed to the repository or image.
- Port `1883` is bound to `127.0.0.1` by default (`MQTT_BIND_ADDRESS=127.0.0.1`). To connect LAN devices, set `MQTT_BIND_ADDRESS=0.0.0.0`, enable TLS (EMQX `8883` listener with certificates), and restrict access with firewall/security-group rules.
- The .NET device gateway reads `Gateway__MqttUsername=mes-gateway` and `Gateway__MqttPassword=<MQTT_GATEWAY_PASSWORD>` (or `MES_Gateway__*`); local `npm run dev` maps these automatically.
- Built-in database users are only imported when missing. After rotating `MQTT_GATEWAY_PASSWORD` / `MQTT_DEVICE_PASSWORD`, recreate EMQX with fresh anonymous volumes so the bootstrap CSV is re-imported: `docker compose up -d --force-recreate --renew-anon-volumes emqx`.

---

## 4. Environment Variable Reference

`docker compose` automatically reads `.env` from the repository root. All keys are listed in `.env.example`:

| Variable | Required | Default | Purpose |
|------|:---:|--------|------|
| `JWT_SECRET` | Yes | - | HS256 secret shared by the gateway / Java services / AI, ≥32 characters |
| `MYSQL_ROOT_PASSWORD` | Yes | - | MySQL root password (Java services and AI connect to the same MySQL) |
| `REDIS_PASSWORD` | Yes | - | Redis password (compose enables `--requirepass`, shared by the Java gateway/services and AI) |
| `INFLUXDB_ADMIN_PASSWORD` | Yes | - | InfluxDB administrator password (used for container initialization) |
| `INFLUXDB_TOKEN` | Yes | - | InfluxDB API token (the dashboard service reads/writes time-series data; compose refuses to start if missing) |
| `EMQX_DEFAULT_PASSWORD` | Yes | - | EMQX dashboard console password |
| `MQTT_GATEWAY_PASSWORD` | Yes | - | MQTT password for the `mes-gateway` subscriber account (EMQX built-in database auth + ACL) |
| `MQTT_DEVICE_PASSWORD` | Yes | - | MQTT password for the `mes-device` publisher account (devices / simulators) |
| `ZHIPU_API_KEY` | Recommended | - | Zhipu AI key; if left empty, LLM chat/insights degrade (predictions and analytics are unaffected) |
| `CORS_ALLOWED_ORIGINS` | - | See `mes-gateway` configuration | Gateway CORS whitelist (comma-separated, wildcards supported; override it with your own domain in production) |
| `AUTH_REGISTRATION_ENABLED` | - | `false` | Enable public self-registration; keep disabled unless self-service signup is explicitly required |
| `AI_HOST` / `AI_PORT` | - | `127.0.0.1` / `8087` | AI service listen overrides (containers set `AI_HOST=0.0.0.0` explicitly) |
| `AI_CONFIRM_TTL_SECONDS` | - | `300` | AI mutating-tool confirmation token lifetime in seconds |
| `AI_ALLOW_PICKLE_MODEL` | - | `false` | Allow legacy Pickle model fallback when ONNX is missing (not recommended) |
| `MQTT_BIND_ADDRESS` | - | `127.0.0.1` | Host bind address for EMQX MQTT 1883; set `0.0.0.0` only for LAN devices behind TLS/firewall controls |

> Container-to-container variables (`MYSQL_HOST`/`REDIS_HOST`/`KAFKA_BOOTSTRAP_SERVERS`/`MES_*_URI`, etc.) are injected centrally through the compose `x-common-env` anchor; **there is no need to set them in `.env`, and you should not**. For local development, you can use `npm run dev` to automatically generate random secrets in `.env` and orchestrate the infrastructure (see the [Development Guide](DEVELOPMENT.md)).

---

## 5. Image and Build Acceleration (Mainland China Servers)

| Dependency | Default Source | Configuration Location |
|------|--------|----------|
| npm | npmmirror (`registry.npmmirror.com`) | `mes-frontend/Dockerfile` ARG `NPM_REGISTRY` |
| pip | Official PyPI (`pypi.org`) | `mes-ai-service/Dockerfile` ARG `PIP_INDEX` (can be overridden to the Tsinghua mirror in Mainland China) |
| apt | Alibaba Cloud Debian mirrors | Built-in sed replacement in the 6 Java Dockerfiles |
| Docker base images | Docker Hub | Configure registry mirrors in `/etc/docker/daemon.json` on the server |

```json
// /etc/docker/daemon.json (run systemctl restart docker after editing)
{
  "registry-mirrors": ["https://docker.m.daocloud.io", "https://dockerproxy.net"]
}
```

### 5.1 Frontend Build Arguments

Build-time variables are injected through compose `build.args` (`.env.production` is not included in the image build context):

| Argument | Value | Description |
|------|-----|------|
| `VITE_API_BASE_URL` | `/api` | Global axios baseURL, the single source of the `/api` prefix |
| `VITE_AI_SERVICE_URL` | `/ai` | Relative path; combined to form `/api/ai/**` |

> **Path convention (important)**: Never set `VITE_AI_SERVICE_URL` to `/api/ai` — it will be concatenated twice with the baseURL into `/api/api/ai/**`, causing AI endpoints to return 404 or hang (a past incident).

### 5.2 AI Service Image

- Dependencies have been trimmed to match the actual imports in the code (**no torch/CUDA**); the image is a few hundred MB
- `requirements.txt` contains runtime dependencies only; training and ONNX export additionally require `pip install onnxmltools onnx` (optional)
- The image includes a built-in HEALTHCHECK (`/api/v1/health`); tables are created automatically on container startup (`CREATE TABLE IF NOT EXISTS`)
- Automatically degrades when MySQL/Redis are unavailable (conversation history caching is unavailable; LLM/prediction/analytics are unaffected)

---

## 6. Nginx and Cloudflare Tunnel

### 6.1 Container nginx (the Only Entry Point; No Extra Installation Needed)

`mes-frontend` bundles `nginx:alpine` (configured in `mes-frontend/nginx.conf`), which already includes:
- Vue history route fallback, 30-day static asset caching + gzip
- `/api/` reverse proxy to the gateway (standard WebSocket upgrade configuration, path `/api/ws/dashboard`)
- `X-Forwarded-Proto` pass-through for Cloudflare Flexible SSL (so the backend correctly detects https)
- `client_max_body_size 20m`, `server_tokens off`, `/health` liveness probe
- Security response headers: `Content-Security-Policy`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy` (also applied to static asset responses)

### 6.2 nginx Already Installed on the Host

**Option A (recommended)**: Disable it — the Tunnel connects directly to 3000, so host nginx is not needed:

```bash
sudo systemctl stop nginx && sudo systemctl disable nginx
```

**Option B**: Forward 80 → 3000 only:

```nginx
# /etc/nginx/conf.d/mes.conf
server {
    listen 80 default_server;
    server_name _;
    location / {
        proxy_pass http://127.0.0.1:3000;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 3600s;
    }
}
sudo nginx -t && sudo systemctl reload nginx
```

### 6.3 Cloudflare Settings

- The `cloudflared` tunnel points to **`localhost:3000`** (the container nginx, not port 80)
- **SSL/TLS mode must be Flexible** (CF proxies HTTPS → origin HTTP)
- The default CORS value is controlled by `CORS_ALLOWED_ORIGINS` (the `mes-gateway` docker profile includes the repository maintainer's default domain); when changing domains in production, set `CORS_ALLOWED_ORIGINS` explicitly

---

## 7. Dynamic Device Display (Digital Twin Data Source)

The 3D twin relies on the `mes-dashboard` WebSocket broadcasting device status every 5 seconds; device data can come from:
- **WPF simulator** (for local Windows development, `mes-device-simulator-wpf`)
- **Direct HTTP calls** (headless, recommended for servers): periodically POST to `/api/dashboard/device/simulate`
- **Full MQTT pipeline** (production-grade): device → EMQX → Kafka → dashboard (the .NET gateway must be containerized separately)

> **Headless simulator**: `scripts/device-simulator.py` uses only the Python standard library to log in through the gateway and periodically POST simulated telemetry to `/api/dashboard/device/simulate`:
>
> ```bash
> python scripts/device-simulator.py --once
> python scripts/device-simulator.py --devices DEV-001,DEV-002 --interval 2
> MES_PASSWORD='<admin password>' python scripts/device-simulator.py --limit 10
> ```

### 7.1 Industrial Protocol Adapters

The .NET device gateway can poll field equipment directly alongside MQTT. All adapters are optional, disabled in templates by default, and forward telemetry through the same cleansing / deduplication / Kafka pipeline. See the [Device Connectivity Guide](DEVICE_CONNECTIVITY.md) for the full configuration reference, address / SVID mappings, local WPF simulator test and troubleshooting.

| Protocol | Scope | Configuration entry |
| --- | --- | --- |
| Modbus TCP | FC01/02/03/04, UInt16 / Int16 / UInt32 / Int32 / Float32, scaling / offset / word swap | `ModbusTcp` |
| OPC UA | NodeId reads via official OPC Foundation client, optional username/password and Sign / SignAndEncrypt | `OpcUa` |
| SECS/GEM | HSMS-SS Active/Passive, Select/Linktest, S1F3/S1F4 status polling | `SecsGem` |

Reusable templates live in [`mes-device-gateway/templates/`](../mes-device-gateway/templates/README.md). Start the gateway with an external template file:

```bash
cd mes-device-gateway/src/MesDeviceGateway
Gateway__AdapterConfigFile="../../templates/local-wpf-simulator.json" dotnet run
```

Or copy adapter objects into `Gateway:Adapters` in `appsettings.json`. After editing hosts / addresses, set `"Enabled": true`. Inject secrets such as OPC UA passwords through environment variables (`Gateway__Adapters__0__OpcUa__Password`) or .NET user-secrets; never commit them to JSON files. Check `GET http://localhost:5000/api/adapters` for connection and poll status.

Security notes:

- Keep MQTT 1883 bound to `127.0.0.1` unless LAN devices require it with TLS / firewall controls.
- OPC UA `None` security is for evaluation / isolated networks; use `Sign` or `SignAndEncrypt` with trusted certificates in production.
- The SECS/GEM adapter baseline covers status polling; S6F11 event reports and full GEM host features are not implemented yet.

For local end-to-end testing, the WPF simulator exposes a Modbus TCP slave (default `127.0.0.1:1502`) and a passive HSMS-SS endpoint (default `127.0.0.1:5000`); enable them in its Protocol Simulation panel and use `templates/local-wpf-simulator.json`.

---

## 8. Daily Operations

```bash
# Check status/logs
docker compose ps
docker compose logs -f mes-dashboard
docker compose logs -f mes-ai-service

# Update deployment (after code changes)
git pull
# If Java source code changed → re-upload the 6 JARs (see 3.3)
docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod.yml up -d --build

# Rebuild only a single service (e.g. frontend changes)
docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod.yml up -d --build mes-frontend

# Cleanup (when disk space is low)
docker system prune -a -f     # Remove unused images/build cache
docker compose down           # Stop (keep data volumes)
docker compose down -v        # Stop and delete data volumes (use with caution, data will be lost)

# Data backup (uses the root password from the container's environment variables)
docker exec mes-mysql sh -c 'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 mes_db' > backup-$(date +%F).sql
```

---

## 9. Port Overview and Security

| Port | Service | Recommendation |
|------|------|------|
| 3000 | Frontend (nginx) | Public (via Tunnel) |
| 9090 | Gateway | Optional direct access; intranet only recommended |
| 8081-8085, 8087 | Backend/AI microservices | Container network only |
| 3306/6379/9092/2181/1883/18083/8086 | Middleware | Container network / loopback only; **never allow public access in the security group** |

> MySQL/Redis/Kafka/InfluxDB/EMQX console and MQTT 1883 are bound to `127.0.0.1` by default in compose. To connect LAN devices via MQTT, explicitly set `MQTT_BIND_ADDRESS=0.0.0.0` only after enabling TLS (port 8883 with certificates) and network firewall rules; EMQX enforces username/password authentication and default-deny ACL, so anonymous MQTT clients are rejected. AI binds to `127.0.0.1` by default; only the container explicitly listens on `0.0.0.0` behind the host loopback port mapping.

---

## 10. Troubleshooting

| Symptom | Cause | Resolution |
|------|------|------|
| Java image build reports `COPY failed: target/... not found` | JARs were not uploaded to the server | See [§3.3](#33-build-java-service-jars-critical) |
| Frontend build hangs | npm/pip/Docker pulling from official sources | See [§5](#5-image-and-build-acceleration-mainland-china-servers) |
| Batch device creation reports `Unknown column 'device_type'` | Old database is missing the column | `sql/V14__add_device_type.sql` (idempotent) |
| dashboard logs `Connection to localhost:9092` | Wrong Kafka advertised listener or environment variable name | Fixed in compose: `KAFKA_BOOTSTRAP_SERVERS=kafka:9092` + advertised `kafka:9092` |
| AI endpoints 404 / hang | Frontend double `/api/api/ai/` prefix | Fixed: `VITE_AI_SERVICE_URL=/ai`; old images must be rebuilt |
| WS real-time data does not refresh | Upgrade header not forwarded | Standard map configuration is built in; confirm you are using the repository version of nginx.conf |
| Upload/import returns 413 | Request body too large | `client_max_body_size 20m` is built in |
| Redirect issues / http warning after login | Protocol overwritten under Flexible SSL | `X-Forwarded-Proto` pass-through is built in |
| Site-wide 521/522 | Tunnel points to the wrong port | Point `cloudflared` to 3000; `curl http://localhost:3000/health` |
| AI service fails to restart | Unreachable database blocks startup | Fixed: init_db logs a warning and degrades instead of blocking |
| MQTT client cannot connect after upgrade | Anonymous access is now disabled | Use username `mes-gateway` / `mes-device` and the passwords from `MQTT_GATEWAY_PASSWORD` / `MQTT_DEVICE_PASSWORD`; after rotating passwords or changing the CSV, recreate EMQX with fresh anonymous volumes (`docker compose up -d --force-recreate --renew-anon-volumes emqx`) so the bootstrap CSV is re-imported (existing built-in database users are not overwritten) |
| Registration returns 403 | Public registration is disabled by default | Create accounts from the admin user management page/API, or explicitly set `AUTH_REGISTRATION_ENABLED=true` |
| Existing sessions are logged out after upgrade | Tokens without `tokenVersion` are rejected by design | Log in again; password/role/status changes revoke all previous tokens immediately |

---

## 11. Database Migration Notes

- `sql/init.sql`: full latest schema (45 tables); **fresh deployments import only this file**
- `sql/V2__*.sql` ~ `sql/V29__*.sql`: historical incremental migrations; existing deployments apply them in natural version order to catch up (scripts are idempotent and can be re-run)
- `V21__security_hardening.sql` adds `sys_user.token_version` (all existing sessions must log in again because legacy tokens without `tokenVersion` are rejected) and seeds the `basic:view` / `inventory:view` read permissions with built-in role assignments
- `V23__api_tokens.sql` creates `sys_api_token` for scoped integration tokens (hashed secrets, scopes, expiry, revocation); no default tokens are seeded
- For fresh deployments, you can run `npm run dev:db -- migrate` directly to verify migration idempotency; `npm run dev:db -- init --yes` rebuilds business tables (use with caution)

---

## 12. Integration, SSO, Audit and Observability

### Optional feature environment variables

| Area | Variables | Notes |
| --- | --- | --- |
| OIDC / SSO | `MES_OIDC_ENABLED`, `MES_OIDC_ISSUER_URI`, `MES_OIDC_CLIENT_ID`, `MES_OIDC_CLIENT_SECRET`, `MES_OIDC_REDIRECT_URI` | See [SSO_OIDC.md](SSO_OIDC.md); public callback is `/api/auth/oidc/callback` |
| Audit retention | `MES_AUDIT_RETENTION_DAYS` (default 180), `MES_AUDIT_RETENTION_CRON` | Stored in `sys_audit_log`; viewer at System -> Audit Logs |
| Webhooks | `MES_WEBHOOK_DISPATCH_DELAY_MS`, `MES_WEBHOOK_DELIVERY_DELAY_MS` | Outbox worker and delivery worker intervals in `mes-auth`; admin UI at System -> Webhooks |
| AI providers | `LLM_PROVIDER`, `OPENAI_BASE_URL`, `OPENAI_API_KEY`, `OPENAI_MODEL`, `OLLAMA_BASE_URL`, `OLLAMA_MODEL` | See [AI_OPERATIONS.md](AI_OPERATIONS.md); keep secrets in `.env` or Docker secrets |
| Observability | `OTEL_EXPORTER_OTLP_ENDPOINT`, `OTEL_SERVICE_NAME`, `MANAGEMENT_TRACING_SAMPLING_PROBABILITY` | Prometheus scrape `/actuator/prometheus` and AI `/metrics`; stack in `infra/observability/` (see [OBSERVABILITY.md](OBSERVABILITY.md)) |

### Database migrations V24-V29

- `V24__audit_log.sql`: append-only `sys_audit_log` table.
- `V25__outbox_webhooks.sql`: `sys_outbox_event`, `sys_webhook_subscription`, `sys_webhook_delivery`.
- `V26__user_permissions.sql`: `sys_user_permission` per-user ALLOW / DENY overrides.
- `V27__maintenance_proposals.sql`: `ai_maintenance_proposal`.
- `V28__twin_point_binding.sql`: `twin_point_binding` (M5 PLC / telemetry point → 3D twin model property bindings).
- `V29__dispatch_exceptions.sql`: `dispatch_batch`, `dispatch_command`, `dispatch_whitelist`, `exception_rule`, `exception_case` with demo whitelist rows (demo devices + shipped reference scenario ids) and 4 demo exception rules (M6; folded into `init.sql`).

All migrations are idempotent; `init.sql` is synced to the same 45-table schema. For a clean demo environment run `npm run demo:reset` (recreates `mes_db` from `sql/init.sql` using Docker `mes-mysql` or a local `mysql` client; default login admin / admin123).

### High availability and Helm

Use the reference Helm chart in `deploy/helm/virtual-path-mes` with externally managed HA MySQL, Redis, Kafka, InfluxDB and EMQX. The production topology, secrets injection, PDB/HPA guidance, backup and migration practices are documented in [HA_DEPLOYMENT.md](HA_DEPLOYMENT.md).
