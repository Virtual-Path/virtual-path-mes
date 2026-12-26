**English** | [简体中文](DEVELOPMENT.zh-CN.md)

# Virtual Path MES Development Guide

---

## 1. Project Overview

The Virtual Path MES system (MES) is based on a microservice architecture and supports 2,000+ concurrent device connections.

### 1.1 Project Structure

```
virtual-path-mes/
├── docs/                    # Guides, roadmap, database, brand kit, screenshots
├── mes-common/              # Shared module (Result, BaseEntity, security, exception handling)
├── mes-gateway/             # API gateway (9090)
├── mes-auth/                # Authentication service (8081)
├── mes-workorder/           # Work order service (8082)
├── mes-process/             # Process service (8083)
├── mes-quality/             # Quality service (8084)
├── mes-dashboard/           # Dashboard service (8085)
├── mes-device-gateway/      # .NET device gateway (5000)
├── mes-ai-service/          # Python AI service (8087)
├── mes-device-simulator-wpf/ # WPF device simulator
├── mes-frontend/            # Vue 3 frontend (3000)
├── sql/                     # init.sql + idempotent V*.sql migrations (through V21)
├── scripts/                 # Cross-platform dev launcher, headless simulator, CI smoke test and docs checker
├── infra/                   # EMQX auth/ACL configuration and Docker registry mirror example
├── .github/                 # CI, CodeQL, Dependabot, issue / PR templates
├── docker-compose.yml       # Infrastructure configuration
├── docker-compose.dev.yml   # Containerized Java services overlay
├── docker-compose.prod.yml  # AI service + frontend production overlay
├── package.json             # `npm run dev:*` entry points
├── Makefile                 # Traditional Unix command shortcuts
└── README.md                # Project overview
```

### 1.2 Technology Stack

| Layer | Technology | Version |
|------|----------|------|
| Frontend | Vue 3 + TypeScript + Element Plus + ECharts + Three.js | Vue 3.5 / Vite 6 |
| Backend | Java 17 + Spring Boot + Spring Cloud + MyBatis-Plus | Spring Boot 3.3.13 / Cloud 2023.0.6 |
| Device access | .NET 8 + MQTT + Modbus TCP + OPC UA + SECS/GEM (HSMS-SS) + Kafka | .NET 8 |
| AI service | Python 3.12 + FastAPI + PyMySQL + LightGBM + XGBoost | FastAPI 0.115 |
| Infrastructure | MySQL 8.0.33 + Redis 7 + Kafka 7.5.0 + EMQX 5.8 | - |

### 1.3 Environment Configuration

Sensitive information is configured through environment variables (not committed to git). **All Java services and the AI service require `JWT_SECRET` at startup** (length ≥ 32 characters, and all services must use the same value); startup fails if it is not set.

**Local development (recommended):** Java services have built-in `spring.config.import` support to automatically read the **project root `.env`**, and the AI service also loads the root `.env` at startup (`mes-ai-service/.env.local` is only used to override the Zhipu key when debugging the AI service standalone):

```bash
# Recommended: generate .env (with random local secrets filled in) and validate it in one step
npm run dev:init
# Or copy the template manually and fill in each value
cp .env.example .env
# Example of generating a random secret: openssl rand -base64 48 | tr '+/' '-_' | tr -d '='
```

**Production / containers:** injected through Docker Compose or system environment variables (higher priority than `.env`).

| Environment Variable | Description | Default |
|----------|------|--------|
| `JWT_SECRET` | JWT signing secret (≥32 characters), **required**, identical across all services | None (startup fails if missing) |
| `MYSQL_PASSWORD` | Password used by business services to connect to MySQL when running directly locally (same as the root password) | Provided by `.env` / environment variables |
| `MYSQL_ROOT_PASSWORD` | MySQL root password initialized by docker-compose | Required in `.env` |
| `REDIS_PASSWORD` | Redis access password (container enables `--requirepass`) | Required in `.env` |
| `INFLUXDB_ADMIN_PASSWORD` | InfluxDB administrator password | Required in `.env` |
| `INFLUXDB_TOKEN` | InfluxDB access token (time-series storage for the dashboard service) | Required in `.env` |
| `EMQX_DEFAULT_PASSWORD` | EMQX console password | Required in `.env` |
| `MQTT_GATEWAY_PASSWORD` | MQTT password for the `mes-gateway` subscriber account (EMQX built-in database auth) | Required in `.env` |
| `MQTT_DEVICE_PASSWORD` | MQTT password for the `mes-device` publisher account (devices / simulators) | Required in `.env` |
| `ZHIPU_API_KEY` | Zhipu AI API key (LLM chat/insights degrade if left empty) | Empty (optional) |
| `CORS_ALLOWED_ORIGINS` | Gateway CORS whitelist (comma-separated) | `http://localhost:3000,http://localhost:5173` |
| `AUTH_REGISTRATION_ENABLED` | Enable public self-registration (disabled by default; admins create users) | `false` |
| `AI_HOST` / `AI_PORT` | AI service listen overrides (containers set `AI_HOST=0.0.0.0`) | `127.0.0.1` / `8087` |
| `AI_CONFIRM_TTL_SECONDS` | AI mutating-tool confirmation token lifetime | `300` |
| `AI_ALLOW_PICKLE_MODEL` | Allow legacy Pickle model fallback when ONNX is missing (not recommended) | `false` |
| `MQTT_BIND_ADDRESS` | Host bind address for EMQX MQTT 1883; set `0.0.0.0` only for LAN devices with TLS/firewall | `127.0.0.1` |

> **Security reminder:** No secrets have built-in public defaults. For local development, `npm run dev:init` / `npm run dev` generates random values and writes them to the ignored `.env`; in production, secrets must be injected through dedicated secret management or environment variables.
> **Upgrading existing containers:** If the local MySQL container still uses an old password, run `ALTER USER 'root'@'%' IDENTIFIED BY '<value of MYSQL_ROOT_PASSWORD in .env>';` or recreate the container so it matches `.env`.

---

## 2. Quick Start

### 2.1 Prerequisites

| Tool | Version | Description |
|------|------|------|
| JDK | 17+ | Java runtime environment |
| Maven | 3.9+ | Project build |
| Node.js | 22 LTS (≥18.18 supported) | Frontend development |
| Python | 3.12+ | AI service runtime |
| .NET | 8.0+ | Device gateway runtime |
| Docker | 24+ | Infrastructure containers (MySQL / Redis / Kafka / EMQX) |

### 2.2 Installing Dependencies

```bash
# Java (project root)
mvn clean install -DskipTests

# Python AI service
cd mes-ai-service
pip install -r requirements.txt
```

> **Note**: Python 3.12 requires `numpy>=2.0`; `requirements.txt` has relaxed version constraints. During the first install, make sure `pymysql` and `sniffio` are installed correctly.
> **AI service authentication**: All endpoints of the AI service (FastAPI) except `/api/v1/health` require a valid JWT (`Authorization: Bearer <token>`), using the same secret as the Java backend (`JWT_SECRET` environment variable). The AI service also verifies live account status, `tokenVersion` and backend RBAC permission codes; when the Agent calls backend APIs as tools, it automatically forwards the user's token.

### 2.3 Starting All Services (One Command, Cross-Platform)

The repository root provides a zero-dependency development launcher, `scripts/dev.mjs`, which works on Windows / macOS / Linux (Node.js ≥ 18.18 is required, 22 LTS recommended; `make` is not needed):

```bash
# Environment check (Docker / JDK 17+ / Maven / Node / optional Python + .NET, plus port usage)
npm run dev:doctor

# Generate/complete .env (automatically fills random local secrets; existing values are not overwritten)
npm run dev:init

# One-command startup: Docker infrastructure + automatic database initialization + Java backend + AI + .NET device gateway + frontend
npm run dev
```

Startup flow:

1. Read `.env` (or generate it from `.env.example` on first run) and validate required secrets;
2. Start Docker infrastructure (MySQL, Redis, InfluxDB, Zookeeper, Kafka, EMQX) and wait until all services are healthy;
3. If `mes_db` is empty, automatically execute `sql/init.sql` and `sql/V*.sql` (sorted naturally by version number, idempotent); an existing database is never reset;
4. Build on demand: detect changes in Java sources/build artifacts and run `mvn -q -DskipTests package`, detect `.NET` source changes and run `dotnet build`, and run `npm ci` when `mes-frontend/node_modules` is missing; when AI dependencies are missing, install `requirements.txt` into `mes-ai-service/.venv`;
5. Start the 6 Java services, the AI service, the .NET device gateway, and the Vite frontend in the background, then poll each health check until ready;
6. Output access URLs, default accounts, and log locations.

```bash
npm run dev:status                 # Show app processes / health checks / container status
npm run dev:logs -- gateway -f     # View logs; -f follows in real time; omit the service name to show a full summary
npm run dev:restart                # Restart apps (keep infrastructure running)
npm run dev:restart -- --build     # Force backend recompile and restart
npm run dev:stop                   # Stop app processes (keep Docker infrastructure)
npm run dev:down                   # Stop apps and shut down infrastructure containers
npm run dev:down -- --volumes      # Also wipe Docker data volumes (use with caution)
npm run dev:build                  # Compile only the Java backend + .NET device gateway
npm run dev:db -- migrate          # Run incremental SQL migrations (init reinitializes from scratch and wipes business tables)
npm run dev:help                   # Show all options (--no-infra/--no-ai/--no-gateway/--no-frontend, etc.)
```

> **Conventions**: Application logs are written to `logs/dev/<service>.log`, and process state is stored in `var/dev/state.json` (both are ignored by `.gitignore`). The frontend defaults to port `3000`; if it is in use, it automatically moves to the next free port and reports it in the output. You can also specify a port with `--frontend-port <N>` or the `FRONTEND_PORT` environment variable. Random secrets in `.env` are for local development only; production must inject its own secrets separately.

### 2.4 Starting and Stopping Individually (Alternative: Makefile / IDE)

Makefile targets are still available in Unix environments; prefer the `npm run dev:*` commands above:

```bash
make dev          # Equivalent to npm run dev
make docker       # Start infrastructure only
make backend      # Compile and start only the Java backend
make ai           # Start only the AI service
make frontend     # Start only the frontend
make gateway      # Start only the Java gateway (must already be built)
make status       # Show port usage
make stop         # Stop Java processes (by PID files)
make clean        # Clean caches
```

You can also build directly and start each Spring Boot service from an IDE (the root `.env` is read automatically). To stop services, use `npm run dev:stop` (cross-platform termination by PID tree).

### 2.5 Starting the Frontend

```bash
cd mes-frontend
npm install
npm run dev
```

Open http://localhost:3000 (if the port is in use, Vite uses the next available port after 3000; the one-command launcher selects a port automatically and reports it in the terminal).

**Frontend API path conventions**: In development, `VITE_API_BASE_URL` is empty and browser requests are forwarded through the Vite proxy (`/api` → gateway 9090, `/auth` → 8081, `/ai` → AI service 8087, etc.). In production builds, `VITE_API_BASE_URL=/api` and all requests go through the gateway (Nginx must reverse-proxy `/api` to mes-gateway:9090 and also proxy WebSocket `/api/ws/**`).

---

## 3. Service Ports

| Service | Port | Description |
|------|------|------|
| Frontend | 3000 | Vue 3 application |
| API Gateway | 9090 | Spring Cloud Gateway (global JWT authentication + CORS whitelist) |
| Auth Service | 8081 | User login and account management (public self-registration disabled by default) |
| Work Order Service | 8082 | Work order management |
| Process Service | 8083 | Process templates |
| Quality Service | 8084 | Quality inspection and traceability |
| Dashboard Service | 8085 | OEE/WebSocket |
| AI Service | 8087 | Quality/production prediction, Agent assistant (loopback only by default; container sets `AI_HOST=0.0.0.0`) |
| .NET Device Gateway | 5000 | MQTT/Kafka data ingestion |
| Device Simulator | - | WPF desktop client (HTTP client + MQTT client, no listening port) |
| MySQL | 3306 | Database (root / MYSQL_ROOT_PASSWORD from .env) |
| Redis | 6379 | Cache / blacklist / rate limiting / online heartbeat / distributed sequence numbers |
| InfluxDB | 8086 | Time-series database (docker-compose.yml infrastructure, bound to 127.0.0.1 only) |
| MQTT | 1883 | Device communication (authenticated + ACL; bound to `127.0.0.1` by default) |
| Kafka | 9092 | Message queue |

> **Authentication chain**: The gateway's `JwtAuthGlobalFilter` validates `Authorization: Bearer <JWT>` on every request (whitelist: `/api/auth/login`, `/api/auth/register` — disabled by default, `/actuator/health`). Tokens must contain a numeric `tokenVersion` claim; after validation the gateway forwards `X-User-Id` / `X-User-Name` / `X-User-Role`. Each microservice re-validates through `TokenAuthFilter`, checks live account status / deletion flag / `token_version` against `sys_user`, and populates `UserContext`. Business endpoints enforce fine-grained authorization via `@RequireRole` / `@RequirePermission`, including explicit read permissions (`dashboard`, `device:view`, `report:view`, `basic:view`, `inventory:view`); ADMIN is fully allowed. Shared Redis token blacklist checks fail closed by default when Redis is unavailable (`mes.security.blacklist.fail-closed=true`).
>
> **WebSocket**: The frontend connects to `ws://localhost:9090/api/ws/dashboard` through the gateway (same-origin in development). Passing the token via the `Sec-WebSocket-Protocol: bearer, <JWT>` subprotocol is recommended (`?token=<JWT>` is also supported), and applies only to WS paths. The gateway routes `/api/ws/**` to the dashboard service, validates the token/blacklist during the handshake, and rejects unauthorized connections directly. If Nginx is used in production, configure `proxy_set_header Upgrade/Connection` for `/api/ws/**`.
>
> **Direct connections in development**: The frontend can connect directly to each service (8081-8085) through the Vite proxy, or route everything through the gateway (9090). The gateway `/api/**` route uses StripPrefix=1 (strips the `/api` prefix before forwarding), and `/api/ai/**` uses StripPrefix=2 (strips the `/api/ai` prefix before forwarding).

---

## 4. Default Accounts

| Service | Username | Password |
|------|--------|------|
| Frontend login | admin | admin123 (initial demo password; change it after your first deployment) |
| MySQL (root) | root | MYSQL_ROOT_PASSWORD from .env |
| EMQX Dashboard | admin | `EMQX_DEFAULT_PASSWORD` from `.env` |
| MQTT device gateway | mes-gateway | `MQTT_GATEWAY_PASSWORD` from `.env` (subscribe-only) |
| MQTT devices / simulator | mes-device | `MQTT_DEVICE_PASSWORD` from `.env` (publish-only) |

---

## 5. Module Descriptions

### 5.1 Java Backend Modules

| Module | Port | Responsibilities |
|------|------|------|
| mes-auth | 8081 | User authentication, JWT tokens |
| mes-workorder | 8082 | Work order lifecycle, work reporting |
| mes-process | 8083 | Process templates, parameter validation |
| mes-quality | 8084 | Quality inspection records, traceability |
| mes-dashboard | 8085 | Real-time dashboard, OEE |
| mes-gateway | 9090 | API routing, unified authentication |

### 5.2 .NET Device Gateway (mes-device-gateway)

| Component | Description |
|------|------|
| MqttConsumerService | MQTT consumer service with automatic reconnection |
| KafkaProducerService | Kafka producer using Channel for asynchronous processing |
| DataCleanseService | Data cleansing, deduplication and Kafka forwarding shared by MQTT and industrial adapters |
| IndustrialAdapterHostedService | Runs configured Modbus TCP / OPC UA / SECS-GEM adapters with per-adapter reconnect backoff |
| Protocol adapters | Modbus TCP (FC01–04), OPC UA NodeId reads and SECS/GEM HSMS-SS S1F3/S1F4 polling |
| GatewayConfig | Gateway configuration class (MQTT / Kafka / Redis / adapters) |

**Technical features:**
- Channel<T> high-throughput message queue
- MQTT automatic reconnection mechanism
- Kafka idempotent producer
- Optional industrial protocol adapters driven by `Gateway:Adapters` or `Gateway:AdapterConfigFile`; reusable templates live in `mes-device-gateway/templates/` (see [Device Connectivity Guide](../docs/DEVICE_CONNECTIVITY.md) and [mes-device-gateway README](../mes-device-gateway/README.md))
- Adapter runtime status at `GET http://localhost:5000/api/adapters`
- Health check support
- .NET test suite: `dotnet test mes-device-gateway/MesDeviceGateway.sln`

### 5.3 Shared Module (mes-common)

| Class | Description |
|-----|------|
| Result<T> | Unified response (code, message, data) |
| PageResult<T> | Paginated result |
| BaseEntity | Base entity (id, createTime, updateTime, deleted) |
| BizException | Business exception |
| ErrorCode | Error code enum |
| JwtUtils | JWT utility class (HS256/384/512 selected by key length; validates at startup that `JWT_SECRET` is ≥ 32 characters; refuses to start if missing) |
| TokenAuthFilter | Global token authentication filter (whitelist `/auth/login,/auth/register`; validates `tokenVersion` and live account status) |
| SecurityInterceptor | Authorization interceptor (reads `@RequireRole` / `@RequirePermission`; ADMIN is fully allowed) |
| PermissionService | Permission code resolution (role_id → sys_role_permission → sys_permission, 5-minute local cache) |
| TokenBlacklistChecker / RedisTokenBlacklistChecker | Token blacklist interface and Redis implementation (`auth:blacklist:<sha256>`; fail-closed by default when Redis is unavailable, configurable via `mes.security.blacklist.fail-closed`) |
| WebSocketTokenSupport | WebSocket handshake token extraction (`Sec-WebSocket-Protocol` / `?token=`, effective only on WS paths) |
| UserContext | Request-thread user context (userId / username / role) |
| GlobalExceptionHandler | Global exception handling (business exception 400, unauthenticated 401, system error 500) |

### 5.4 Redis Conventions

**General principle: When Redis is unavailable, degrade gracefully; never block the main flow.**

| Scenario | Key Design | TTL | Implementation | Degradation Strategy |
|------|----------|-----|----------|----------|
| Token blacklist | `auth:blacklist:{sha256(token)}` | Remaining TTL | mes-auth AuthService/JwtAuthFilter | Fail-closed by default (`mes.security.blacklist.fail-closed=true`) |
| Login failure lockout | `auth:fail:{username}` | 900s (locked after 5 failures) | mes-auth AuthService | Skip counting, no lockout |
| Work order number sequence | `wo:seq` (INCR) | Permanent | mes-workorder | Fall back to millisecond timestamp |
| Device online heartbeat | `device:online:{deviceId}` | 90s | .NET gateway DeviceHeartbeatService | Skip write |
| Analysis history cache | `analysis:recent:{user}:{device}` (zset) | 300s | mes-ai-service redis_store | Query MySQL instead |
| LLM result cache | `llm:cache:{hash}` | 3600s | mes-ai-service redis_store | Call the LLM directly |
| LLM rate limiting | `ratelimit:llm` | 60s window | mes-ai-service redis_store | No rate limiting |
| Dashboard data cache | `dashboard:*` | 30s | mes-dashboard | Query the database directly |
| Process template status | `template:status:{id}` | 24h | mes-process | Query the database directly |
| Device control commands | `device:control:{deviceId}` | 5min | mes-dashboard | Send commands directly to the device |

**Conventions:**
- All keys use the three-part `module:business:identifier` naming scheme, separated by `:`
- Client connections always set a timeout (Java/Python 1s, .NET 1s); indefinite waits are forbidden
- Cache writes and deletes are dual-written in sync (for example, saving/deleting analysis history must update the cache as well)
- The Python side must go through the `redis_store.py` wrapper; scattered raw Redis calls are forbidden

### 5.5 Frontend Pages (mes-frontend)

| Page | Route | Function |
|------|------|------|
| Login | /login | User login |
| Dashboard | /dashboard | Production overview, 3D factory twin and AI insights |
| Work Orders | /workorder | Work order CRUD, work reporting and report approval |
| Planning Board | /planning-board | APS auto-planning, drag-and-drop scheduling and conflict detection |
| Process | /process | Process templates, steps and parameter validation |
| Quality | /quality | Quality inspection records and forward/reverse traceability |
| Devices | /device | Device status monitoring and 3D digital twin |
| AI Assistant | /ai-assistant | AI Agent chat and traceable tool-call steps |
| Alarms | /alarm | Alarm center with ACK/resolve workflow |
| Reports | /report | Production reports and trend analysis |
| BOM / Materials | /bom, /material | BOM and material master data |
| Settings | /settings | System settings (appearance, production, notifications, data, about) |

---

## 6. Database Tables

### 6.1 Core Tables

| Table Name | Description |
|------|------|
| sys_user | User table |
| wo_work_order | Work orders table |
| wo_work_report | Work report records |
| proc_template | Process templates |
| proc_parameter | Process parameters |
| qms_quality_record | Quality inspection records |
| qms_traceability | Traceability data |
| dash_device_status | Device status |
| dash_production_stats | Production statistics |
| dash_oee_data | OEE data |

> The complete schema of all 45 tables, indexes and migration history is documented in [DATABASE.md](DATABASE.md).

---

## 7. API Endpoints

> Except for login/registration, all endpoints require `Authorization: Bearer <token>` (validated centrally by the gateway; missing/invalid tokens return 401).
> Write operations are controlled by permission codes/roles (such as `process:create`, `device:control`, `quality:delete`, ADMIN/MANAGER roles, etc.); the `sys_permission` table is the source of truth for permission codes.
> API docs: `http://localhost:{port}/doc.html` for each service (Knife4j, enabled only in development/test environments).

### 7.1 Auth Service

| Method | Path | Description |
|------|------|------|
| POST | /auth/login | User login (5 failures within a 15-minute window locks the account for 15 minutes) |
| POST | /auth/logout | User logout (token is added to the blacklist and invalidated immediately) |
| POST | /auth/register | User registration (disabled by default; only available when `AUTH_REGISTRATION_ENABLED=true`) |
| GET | /auth/info | Get user information |

### 7.2 Work Order Service

| Method | Path | Description |
|------|------|------|
| POST | /workorder | Create work order |
| GET | /workorder/{id} | Work order details |
| PUT | /workorder/{id} | Update work order |
| POST | /workorder/{id}/issue | Release work order |
| POST | /workorder/{id}/start | Start production |
| POST | /workorder/report | Submit work report |
| GET | /workorder/page | Paginated query |

### 7.3 Dashboard Service

| Method | Path | Description |
|------|------|------|
| GET | /overview | Production overview |
| GET | /devices | Device status |
| GET | /production/today | Today's statistics |
| GET | /oee/calculate | OEE calculation |
| GET | /device/{code}/history | Historical device time-series data (InfluxDB) |
| POST | /device/batch | Batch-create devices |
| POST | /device/simulate | Simulated data report (single device from simulator) |
| DELETE | /devices/all | Clear all devices |

### 7.4 AI Production Assistant (mes-ai-service /agent)

| Method | Path | Description |
|------|------|------|
| POST | /api/v1/agent/run | Agent execution (four-stage orchestration: task understanding → plan execution → knowledge augmentation → result delivery; supports `confirmed_actions` with HMAC confirmation tokens for mutating tools) |
| GET | /api/v1/agent/tools | Available tools list (19 MES tools; mutating tools include `requires_confirmation`) |
| POST | /api/v1/agent/kb/search | Knowledge base search (TF-IDF) |
| POST | /api/v1/agent/conversations | Create conversation / list / details / messages / delete |
| POST | /api/v1/agent/analysis | Analysis history CRUD |

> **Agent response structure**: `{success, content, steps(execution steps), plan(execution plan), report(structured delivery: summary/key_points/tables/recommendations/follow_ups), intent, intent_label}`.
> **Multi-turn interaction**: After `session_id` is passed, the Agent remembers the previous turn's device focus through Redis, so references (such as "that device") are inherited automatically.

---

## 8. Message Queue

### 8.1 Kafka Topics

| Topic | Description |
|------|------|
| mes-device-data | Device data |
| mes-workorder-event | Work order events |
| mes-quality-event | Quality events |
| mes-alarm-event | Alarm events |

### 8.2 MQTT Topics

| Topic | Description |
|------|------|
| mes/device/+/data | Device data (telemetry) |
| mes/device/+/status | Device status changes (forwarded by the gateway to Kafka `mes-alarm-event`) |
| mes/device/+/control | Control commands |

> **Simulator dual channel**: The WPF simulator uses both HTTP (`POST /api/dashboard/device/simulate`; batch uses `/api/dashboard/device/batch`) and MQTT (`mes/device/{deviceCode}/data`). MQTT payloads use the gateway protocol structure `{timestamp, dataType, status, data:{temperature, speed, ...}}`.
> **MQTT authentication/ACL**: EMQX requires username/password authentication; `mes-gateway` may only subscribe to `mes/device/+/data` and `mes/device/+/status`, and `mes-device` may only publish to those topics. All other actions are denied by default. Port 1883 binds to `127.0.0.1` by default; for LAN devices set `MQTT_BIND_ADDRESS=0.0.0.0` and enable TLS/firewall controls. Built-in database users are imported from the bootstrap CSV only when missing; after rotating MQTT passwords, recreate EMQX with fresh anonymous volumes (`docker compose up -d --force-recreate --renew-anon-volumes emqx`).

---

## 9. Notes

1. **First startup**: `npm run dev` automatically runs `sql/init.sql` and all `sql/V*.sql` on a fresh `mes_db`; for the manual approach, run `sql/init.sql` first, and upgrade older databases by running `sql/V*.sql` in natural version order (the scripts are idempotent and can be run repeatedly)
2. **Docker command**: On Windows, use `docker compose` (with a space)
3. **Frontend account**: admin / admin123
4. **AI models**: Sample models; replace them after training on real data
5. **Docker runs infrastructure only**: MySQL, Redis, InfluxDB, Kafka, Zookeeper, and EMQX are orchestrated together by `docker-compose.yml`, while Java services and other applications run directly on the host (`-f docker-compose.yml -f docker-compose.dev.yml` provides a containerized backend option)
6. **AI service port**: The AI service uses port 8087, resolving the port conflict with InfluxDB on 8086
7. **Docker image pulls**: `infra/docker/daemon.json` is preconfigured with working registry mirrors (daocloud/1panel/rat); if direct Docker Hub access times out, you can set up your own proxy. Note that mirrors such as USTC/163/Baidu/docker-cn have all been shut down
8. **Device simulator**: On startup, it automatically probes the API gateway and EMQX addresses (falling back to localhost on failure); after connecting to the API it automatically loads existing devices, and checking the "Participate in simulation" checkbox enables batch selection and control; data push frequency, scenarios, and parameters are automatically persisted to `%APPDATA%/MESDeviceSimulator/config.json`
9. **JWT secret**: All Java services and the AI service must be configured with the same `JWT_SECRET` (≥ 32 characters); startup fails if it is missing. Never deploy to production with a default or public key
10. **Password changes**: When an administrator creates/updates/resets a user in "User Management", the server-side password policy is enforced and the password is BCrypt-hashed before storage; password/role/status changes increment `token_version` and revoke existing tokens; login no longer supports plaintext fallback
11. **Stop commands**: `npm run dev:stop` terminates the application process tree based on the PIDs in `var/dev/state.json` (using `taskkill /T /F` on Windows and process-group signals on Unix-like systems), while keeping infrastructure running; `npm run dev:down` also shuts down the Docker containers. `make stop` can only be used when `make` is installed (and only handles Java PID files)

---

## 10. FAQ

### Q1: docker command not found
**A**: Install Docker Desktop and restart your computer.

### Q2: Frontend cannot log in
**A**: Check whether the database has been initialized and confirm that the account admin/admin123 exists; then confirm that the `JWT_SECRET` environment variable is the same across all services (a mismatch causes token parsing to fail).

### Q3: Microservices fail to start
**A**: Check port usage and make sure the infrastructure services are running properly; confirm that `JWT_SECRET` is set (if missing or shorter than 32 characters, services fail at startup and log a message).

### Q4: 404 from production APIs
**A**: The frontend production build uses `VITE_API_BASE_URL=/api`, so requests must be forwarded through the gateway (Nginx proxies `/api/**` to mes-gateway:9090). If deploying under a subpath, update both Nginx and `CORS_ALLOWED_ORIGINS` accordingly.

### Q5: WebSocket cannot connect
**A**: The frontend WebSocket connects through the gateway at `/api/ws/dashboard?token=<JWT>`; check that the gateway is running and the token is valid (expired tokens cause the handshake to be rejected with 401). In Nginx deployments, configure the WebSocket Upgrade headers.

---

*Last updated: 2026-12-22*

---

## 13. New Feature Development Notes

### Integration and platform features

- `mes-auth` owns audit log API/UI (`/auth/audit-log`), webhook subscriptions and delivery worker (`/auth/webhook`), OIDC login (`/auth/oidc`), API tokens (`/auth/api-token`) and per-user permission overrides (`/auth/user/{id}/permissions`). Scheduling is enabled on `AuthApplication` for audit retention and webhook workers.
- `mes-common` provides `AuditService`, `AuditLog`, `OutboxService`, webhook entities/mappers and permission override evaluation.
- `mes-gateway` exposes unified OpenAPI aggregation at `GET /api/openapi` (config `mes.openapi.services`); the frontend **API Docs** page renders the aggregated operations.
- `mes-workorder` supports batch actions (`POST /workorder/batch`) and predictive maintenance proposals (`/workorder/maintenance-proposal`); domain lifecycle operations emit outbox events.
- `mes-dashboard` production reports accept dimensions `day`, `shift`, `workstation`, `workOrder`, `product`; BOM comparison is available at `GET /dashboard/bom/compare`.
- `mes-ai-service` supports pluggable LLM providers (`LLM_PROVIDER`), predictive endpoints `/api/v1/predictive/anomaly` and `/api/v1/predictive/rul`, KB ingestion endpoints `/api/v1/agent/kb/documents`, `/metrics`, `/api/v1/metrics`, and the eval harness `py mes-ai-service/evals/run_eval.py`.
- Device gateway includes `MesDeviceGateway.Adapters.Sample` as a reference adapter and `templates/sample-adapter.json`.

### Frontend additions

New routes: `/operator` (PWA tablet mode + barcode scanner + offline report queue), `/workorder/:id/traveler` (printable traveler), `/maintenance`, `/knowledge-base`, `/audit-log`, `/webhook`, `/api-docs`, `/oidc/callback`. Component tests use the lightweight `mountComponent` helper (`src/test/mount.ts`, Vitest + happy-dom) — see `BarcodeScanner.test.ts` and `OperatorView.test.ts` (`npm test`). Run `npm run demo:reset` to reset demo data.
