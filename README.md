<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/brand/logo-dark.png" />
  <source media="(prefers-color-scheme: light)" srcset="docs/brand/logo.png" />
  <img src="docs/brand/logo.png" alt="Virtual Path MES" width="260" />
</picture>

**Open-source MES for discrete manufacturing — 3D digital twin, AI Agent and bilingual operations in one platform.**

[![Download v1.1.1](https://img.shields.io/badge/Download-v1.1.1-0A84FF?style=for-the-badge&logo=github&logoColor=white)](https://github.com/Virtual-Path/virtual-path-mes/releases/latest)
[![License MIT](https://img.shields.io/badge/License-MIT-3DA639?style=for-the-badge&logo=opensourceinitiative&logoColor=white)](LICENSE)
[![Quick Start](https://img.shields.io/badge/Quick_Start-5_minutes-161B22?style=for-the-badge&logo=readme&logoColor=white)](#quick-start)
[![Roadmap](https://img.shields.io/badge/Roadmap-v1.2.0_%7C_v1.3.0-0A84FF?style=for-the-badge&logo=githubprojects&logoColor=white)](docs/ROADMAP.md)
[![Good First Issues](https://img.shields.io/badge/Good_First_Issues-Contribute-7057FF?style=for-the-badge&logo=github&logoColor=white)](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue)

**English** · [简体中文](README.zh-CN.md)

<img src="docs/screenshots/demo.gif" alt="Virtual Path MES dynamic demo: dashboard, 3D digital twin, planning board, AI production assistant and EN / 中文 language switching" width="880" />

<sub>Product tour — Dashboard, 3D Digital Twin, APS Planning Board, AI Production Assistant, and instant EN / 中文 switching</sub>

</div>

---

<div align="center">

[![CI](https://github.com/Virtual-Path/virtual-path-mes/actions/workflows/ci.yml/badge.svg?branch=master)](https://github.com/Virtual-Path/virtual-path-mes/actions)
[![Release](https://img.shields.io/github/v/release/Virtual-Path/virtual-path-mes?style=flat-square&color=0A84FF)](https://github.com/Virtual-Path/virtual-path-mes/releases)
[![License](https://img.shields.io/github/license/Virtual-Path/virtual-path-mes?style=flat-square)](LICENSE)
[![Stars](https://img.shields.io/github/stars/Virtual-Path/virtual-path-mes?style=flat-square&color=0A84FF)](https://github.com/Virtual-Path/virtual-path-mes/stargazers)
[![Forks](https://img.shields.io/github/forks/Virtual-Path/virtual-path-mes?style=flat-square)](https://github.com/Virtual-Path/virtual-path-mes/forks)
[![Issues](https://img.shields.io/github/issues/Virtual-Path/virtual-path-mes?style=flat-square)](https://github.com/Virtual-Path/virtual-path-mes/issues)

[![Java](https://img.shields.io/badge/Java-17-ED8B00?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Cloud](https://img.shields.io/badge/Spring%20Cloud-2023.0-6DB33F?style=flat-square&logo=spring&logoColor=white)](https://spring.io/projects/spring-cloud)
[![Vue](https://img.shields.io/badge/Vue-3.5-42B883?style=flat-square&logo=vuedotjs&logoColor=white)](https://vuejs.org/)
[![TypeScript](https://img.shields.io/badge/TypeScript-5.9-3178C6?style=flat-square&logo=typescript&logoColor=white)](https://www.typescriptlang.org/)
[![Element Plus](https://img.shields.io/badge/Element%20Plus-2.14-409EFF?style=flat-square)](https://element-plus.org/)
[![Three.js](https://img.shields.io/badge/Three.js-0.187-000000?style=flat-square&logo=three.js&logoColor=white)](https://threejs.org/)
[![Python](https://img.shields.io/badge/Python-3.12-3776AB?style=flat-square&logo=python&logoColor=white)](https://www.python.org/)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.115-009688?style=flat-square&logo=fastapi&logoColor=white)](https://fastapi.tiangolo.com/)
[![.NET](https://img.shields.io/badge/.NET-8.0-512BD4?style=flat-square&logo=dotnet&logoColor=white)](https://dotnet.microsoft.com/)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=flat-square&logo=docker&logoColor=white)](https://www.docker.com/)

[Quick Start](#quick-start) · [Core Capabilities](#core-capabilities) · [Architecture](#architecture) · [Screenshots](#interface-preview) · [Roadmap](docs/ROADMAP.md) · [Documentation](#documentation)

</div>

---

## Overview

**Virtual Path MES** is an open-source, cloud-native Manufacturing Execution System built for discrete manufacturing. It connects shop-floor equipment to production management through an event-driven microservice backbone, a real-time 3D digital twin, and an LLM-powered AI Agent that can query, diagnose, and act.

The platform ships with a complete bilingual experience (**English / 简体中文**): every page, dialog, chart, Element Plus component and AI response follows the selected interface language in real time — no page reload required.

| 2,000+ | 10,000+/s | 6 | 95% | 2 | AI Agent |
|:---:|:---:|:---:|:---:|:---:|:---:|
| Concurrent devices | MQTT / Kafka throughput | Java microservices | Quality prediction accuracy | Built-in languages | Tool-calling assistant |

---

## Core Capabilities

| Capability | What it delivers |
| --- | --- |
| **Production Management** | Full work-order lifecycle — create, release, start, report, approve/reject, complete and close — with auto-numbering, report approval workflow, product/BOM linkage, material issue & return against BOM requirements with inventory postings, automatic finished-goods receipt, and an APS planning board (drag / resize / freeze / release / conflict detection / change log) |
| **Inventory & Master Data** | Material / BOM master data, multi-warehouse batch stock with locked quantities, inventory center with overview, low-stock alerts and transaction ledger, production lines / workstations, scheduling shifts & work calendar, and device master CRUD |
| **Process & Routing** | Process templates with versioning, operation steps, parameter definitions and server-side parameter validation; publish / copy / edit history |
| **Quality & Traceability** | Inspection records (IPQC / FQC / OQC plus legacy types), pending / pass / fail / rework flows, automatic defect records from reports, forward traceability by SN, and SPC with Western Electric rules and process capability indices |
| **Industrial IoT & 3D Twin** | MQTT (EMQX) plus built-in Modbus TCP / OPC UA / SECS-GEM (HSMS-SS) protocol adapters in the .NET 8 gateway, forwarding to Kafka; WebSocket push, InfluxDB time-series history, Three.js 3D factory and equipment digital twin, live status / speed / temperature / utilization |
| **Alarm Center** | Device state changes automatically create and resolve alarms, tiered alert levels, acknowledge / resolve / delete / CSV export, level & time-slot charts, AI root-cause analysis |
| **AI Production Assistant** | FastAPI inference service with LightGBM / XGBoost models (ONNX-ready), GLM-4 function-calling Agent, RAG device-manual search, conversation history, confirmation tokens for write tools, and page-aware assistants in every module |
| **Insightful Dashboard** | Executive overview with system health strip, live KPI cards, AI production insights, interactive 3D factory overview, device speed comparison, status distribution and a horizontal device strip |
| **Enterprise Security** | JWT authentication with shared Redis token blacklist, RBAC menu + button permissions, gateway rate limiting and CORS whitelist, password policy and BCrypt, explicit confirmation for AI write actions |
| **System Settings** | Per-user preferences synced to `/auth/settings`: language, dark / light theme, compact density, motion, work-order & report rules, device thresholds, quality defaults, notification switches, auto-refresh, data retention and log level |
| **Internationalization** | Complete English / Simplified Chinese UI built on `vue-i18n` with 1,700+ translation keys; instant language switching from the login page or system settings; Element Plus locale, page title and AI prompts follow the active language |
| **Developer Experience** | Zero-dependency cross-platform launcher (`npm run dev`), automatic `.env` secret generation, Docker infrastructure orchestration, one-click database bootstrap with idempotent `V*.sql` migrations, CI build + smoke tests |

---

## Interface Preview

> Fresh screenshots from **Virtual Path MES v1.1.0** — English UI, dark theme, real demo data.

<table>
<tr>
<td width="50%" valign="top">
<img src="docs/screenshots/dashboard.jpg" alt="Dashboard — 3D Factory Overview and AI Production Insights" width="100%" />
<br /><b>Production Dashboard</b><br />
<sub>Live system health, KPI cards, AI production insights, 3D factory overview and real-time device strip.</sub>
</td>
<td width="50%" valign="top">
<img src="docs/screenshots/device-monitor.jpg" alt="Device Monitoring — 3D Digital Twin" width="100%" />
<br /><b>3D Device Digital Twin</b><br />
<sub>Interactive Three.js plant scene with live equipment status, performance trends and alarm overlay.</sub>
</td>
</tr>
<tr>
<td width="50%" valign="top">
<img src="docs/screenshots/ai-assistant.jpg" alt="AI Production Assistant" width="100%" />
<br /><b>AI Production Assistant</b><br />
<sub>Natural-language agent with tool-calling capabilities, smart scenarios and bilingual responses.</sub>
</td>
<td width="50%" valign="top">
<img src="docs/screenshots/planning-board.jpg" alt="APS Planning Board" width="100%" />
<br /><b>APS Planning Board</b><br />
<sub>Gantt scheduling across workstations and work orders with drag-drop, auto scheduling, freeze / release and conflict detection.</sub>
</td>
</tr>
<tr>
<td width="50%" valign="top">
<img src="docs/screenshots/work-orders.jpg" alt="Work Order Management" width="100%" />
<br /><b>Work Order Management</b><br />
<sub>Status-oriented work-order cards with progress, priority, planned windows, report audit and AI actions.</sub>
</td>
<td width="50%" valign="top">
<img src="docs/screenshots/quality.jpg" alt="Quality Management" width="100%" />
<br /><b>Quality Management</b><br />
<sub>Inspection cards, defect tagging, traceability, SPC analytics and automatic quality notifications.</sub>
</td>
</tr>
<tr>
<td width="50%" valign="top">
<img src="docs/screenshots/alarm-center.jpg" alt="Alarm Management Center" width="100%" />
<br /><b>Alarm Management Center</b><br />
<sub>Active alarm queue, level and time-slot analytics, batch actions, CSV export and AI alarm analysis.</sub>
</td>
<td width="50%" valign="top">
<img src="docs/screenshots/settings.jpg" alt="System Settings — Language and Appearance" width="100%" />
<br /><b>System Settings &amp; i18n</b><br />
<sub>Instant English / 中文 switching, theme mode preview, density, motion, production, device, quality, notification and data preferences.</sub>
</td>
</tr>
</table>

---

## Architecture

```mermaid
flowchart TB
    subgraph UI["Presentation Layer"]
        direction LR
        FE1["Vue 3 + TypeScript<br/>Vite + Pinia"]
        FE2["Element Plus<br/>vue-i18n EN / 中文"]
        FE3["ECharts<br/>Dashboards"]
        FE4["Three.js<br/>3D Digital Twin"]
    end

    G["API Gateway :9090<br/>Spring Cloud Gateway<br/>JWT · Routing · Rate Limit · CORS"]

    subgraph MS["Microservices"]
        A["Auth Service :8081<br/>JWT · RBAC · Settings"]
        W["Work Order Service :8082<br/>Orders · APS · Reports"]
        P["Process Service :8083<br/>Templates · Steps · Parameters"]
        Q["Quality Service :8084<br/>Inspection · Trace · SPC"]
        D["Dashboard Service :8085<br/>Devices · OEE · WebSocket · Alarms"]
        AI["AI Service :8087<br/>FastAPI · Prediction · Agent · RAG"]
    end

    subgraph DATA["Data & Messaging"]
        DB[("MySQL 8.0")]
        RD[("Redis 7")]
        IDB[("InfluxDB 2.7")]
        KF["Kafka + Zookeeper"]
        MQ["EMQX MQTT Broker"]
    end

    subgraph EDGE["Device Edge"]
        GW[".NET 8 Device Gateway :5000<br/>MQTT · Modbus TCP · OPC UA · SECS/GEM → Kafka"]
        DEV["CNC · PLC · Robots · Sensors"]
        SIM["WPF Device Simulator"]
    end

    FE1 --- FE2 --- FE3 --- FE4
    FE4 ==>|"HTTPS / WSS"| G

    G -->|"/api/auth/**"| A
    G -->|"/api/workorder/**"| W
    G -->|"/api/process/**"| P
    G -->|"/api/quality/**"| Q
    G -->|"/api/dashboard/**"| D
    G -->|"/api/ai/**"| AI

    A --> DB
    W --> DB
    P --> DB
    Q --> DB
    D --> DB
    AI --> DB

    A -.->|"Token blacklist"| RD
    W -.->|"Sequence locks"| RD
    D -.->|"Device cache"| RD
    AI -.->|"Conversation cache"| RD

    D -->|"Telemetry"| IDB
    D <==>|"Device events"| KF

    DEV -->|"MQTT"| MQ
    SIM -->|"HTTP / MQTT"| MQ
    MQ -->|"Subscribe"| GW
    GW -->|"Forward"| KF

    classDef ui fill:#EEF6FF,stroke:#0A84FF,stroke-width:1.5px,color:#0A0B0D;
    classDef gw fill:#0A84FF,stroke:#0A84FF,color:#FFFFFF,stroke-width:2px;
    classDef svc fill:#F7F9FC,stroke:#0A84FF,stroke-width:1.5px,color:#0A0B0D;
    classDef data fill:#F2F0E9,stroke:#8D9198,stroke-width:1.5px,color:#0A0B0D;
    classDef edge fill:#F7F9FC,stroke:#8D9198,stroke-width:1.5px,color:#0A0B0D;
    class FE1,FE2,FE3,FE4 ui;
    class G gw;
    class A,W,P,Q,D,AI svc;
    class DB,RD,IDB,KF,MQ data;
    class GW,DEV,SIM edge;
```

### Tech Stack

| Layer | Stack |
| --- | --- |
| **Frontend** | Vue 3.5 · TypeScript 5.9 · Vite 6 · Pinia · Vue Router · Element Plus 2.14 · ECharts 6 · Three.js 0.187 · vue-i18n 11 |
| **Backend** | Java 17 · Spring Boot 3.3.13 · Spring Cloud 2023.0.6 · Spring Cloud Gateway · MyBatis-Plus 3.5.19 · Knife4j |
| **Data & Messaging** | MySQL 8.0 · Redis 7 · InfluxDB 2.7 · Kafka 7.5 · Zookeeper · EMQX 5.8 |
| **AI Service** | Python 3.12 · FastAPI 0.115 · LightGBM 4.5 · XGBoost 2.1 · ONNX Runtime · GLM-4 function calling · RAG (TF-IDF) |
| **Device Edge** | .NET 8 · MQTT · Modbus TCP · OPC UA · SECS/GEM (HSMS-SS) · Kafka · WPF device simulator |
| **DevOps** | Docker Compose · GitHub Actions CI · cross-platform Node.js dev launcher |

---

## Core Modules

| Module | Port | Responsibility |
| --- | :---: | --- |
| `mes-gateway` | `9090` | Unified API gateway — routing, JWT verification, CORS whitelist, rate limiting |
| `mes-auth` | `8081` | Login, JWT issuance, Redis token blacklist, RBAC users / roles / menus / permissions, profile and settings |
| `mes-workorder` | `8082` | Work orders, report approval & completion, APS planning board, scheduling logs and conflicts |
| `mes-process` | `8083` | Process templates, operations, parameter definitions, parameter check and publishing |
| `mes-quality` | `8084` | Inspection records, pass / fail / rework, quality traceability and SPC analysis |
| `mes-dashboard` | `8085` | Device status, WebSocket push, telemetry history, alarm center, BOM / material / production lines / workstations, OEE reports |
| `mes-ai-service` | `8087` | Failure / quality / capacity / energy prediction, SPC, LLM chat, AI Agent with tool calling and knowledge base |
| `mes-device-gateway` | `5000` | .NET 8 gateway: MQTT subscriber + Modbus TCP / OPC UA / SECS-GEM adapters → Kafka producer, with reusable edge config templates |
| `mes-frontend` | `3000` | Vue 3 single-page application with 3D digital twin and bilingual UI |
| `mes-device-simulator-wpf` | — | Windows WPF simulator with batch devices, scenarios, real-time curves, HTTP / MQTT reporting and local Modbus TCP / HSMS-SS protocol endpoints |

<details>
<summary><b>Project Structure</b></summary>

```text
virtual-path-mes/
├── docs/                           # Guides, roadmap, architecture, database, changelog, brand kit, screenshots
├── mes-common/                     # Shared entities, security, JWT, exceptions, MyBatis config
├── mes-gateway/                    # API Gateway (9090)
├── mes-auth/                       # Auth & RBAC service (8081)
├── mes-workorder/                  # Work orders, reporting & APS planning (8082)
├── mes-process/                    # Process templates, steps & parameters (8083)
├── mes-quality/                    # Quality inspection, traceability & SPC (8084)
├── mes-dashboard/                  # Devices, alarms, BOM, materials, OEE & WebSocket (8085)
├── mes-ai-service/                 # FastAPI prediction, LLM & AI Agent service (8087)
├── mes-device-gateway/             # .NET 8 device gateway: MQTT + Modbus TCP / OPC UA / SECS-GEM → Kafka (5000)
├── mes-device-simulator-wpf/       # WPF device simulator + extracted simulation core with Modbus / HSMS endpoints
├── mes-frontend/                   # Vue 3 + TypeScript frontend (3000)
│   └── src/i18n/                   # vue-i18n setup and EN dictionaries
├── sql/                            # init.sql + idempotent V*.sql migrations (through V21)
├── scripts/                        # Cross-platform dev launcher, headless simulator, docs checker & CI smoke test
├── infra/                          # EMQX auth/ACL configuration and Docker registry mirror example
├── .github/                        # CI, CodeQL, issue / PR templates
├── docker-compose.yml              # Infrastructure: MySQL, Redis, InfluxDB, Kafka, EMQX
├── docker-compose.dev.yml          # Containerized Java services overlay
├── docker-compose.prod.yml         # AI service + frontend production overlay
├── package.json                    # `npm run dev:*` entry points
└── Makefile                        # Traditional Unix command shortcuts
```

</details>

---

## Quick Start

### Prerequisites

| Tool | Version | Purpose |
| --- | --- | --- |
| Docker | 24+ with Compose v2 | MySQL / Redis / InfluxDB / Kafka / EMQX |
| JDK | 17+ | Java microservices |
| Maven | 3.9+ | Backend build |
| Node.js | 22 LTS (20+ supported) | Frontend & dev launcher |
| Python | 3.12+ | AI service *(optional)* |
| .NET SDK | 8.0+ | Device gateway & simulator *(optional)* |

> **Security first:** no default secrets are shipped. Copy `.env.example` to `.env` and provide
> `JWT_SECRET` (≥ 32 chars), `MYSQL_ROOT_PASSWORD`, `REDIS_PASSWORD`, `INFLUXDB_ADMIN_PASSWORD`,
> `INFLUXDB_TOKEN`, `EMQX_DEFAULT_PASSWORD`, `MQTT_GATEWAY_PASSWORD` and `MQTT_DEVICE_PASSWORD`. `npm run dev:init` generates strong local secrets automatically.
> For production, inject secrets through environment variables / secret manager. Public self-registration is disabled by default (`AUTH_REGISTRATION_ENABLED=false`).

### One-Command Launch (Recommended)

Requires **Node.js 20+, Docker, JDK 17+ and Maven 3.9+**. Python and .NET are optional — skip them with `--no-ai` / `--no-gateway`.

```bash
# 1) (Optional) Check environment and generate .env with random local secrets
npm run dev:doctor
npm run dev:init

# 2) Launch everything: Docker infra → DB schema → Java services → AI → gateway → frontend
npm run dev

# 3) Day-to-day commands
npm run dev:status              # Process, health-check and container status
npm run dev:logs -- gateway -f  # Tail a service log
npm run dev:restart             # Restart app processes (infra kept running)
npm run dev:restart -- --build  # Rebuild backend before restart
npm run dev:stop                # Stop app processes
npm run dev:down                # Stop app processes and infrastructure
```

What `npm run dev` does for you:

- Creates `.env` from `.env.example` (random secrets) when missing
- Starts infrastructure containers and waits for health checks
- Initializes a fresh database with `sql/init.sql` and applies `sql/V*.sql` migrations in version order
- Builds backend / gateway / frontend on demand and launches all services in the background
- Writes logs to `logs/dev/<service>.log` and PIDs to `var/dev/`

Frontend defaults to `http://localhost:3000`; if the port is busy it automatically picks the next free port (`FRONTEND_PORT=3001` or `npm run dev -- --frontend-port 3001` to force one).

### Manual Start (Alternative)

```bash
# 1) Build backend
mvn clean package -DskipTests

# 2) Start infrastructure
docker compose up -d

# 3) Start Java services (same JWT_SECRET everywhere; local services auto-read root .env)
export JWT_SECRET=your-jwt-secret-at-least-32-chars-long
java -jar mes-auth/target/mes-auth-1.0.0-SNAPSHOT.jar
java -jar mes-workorder/target/mes-workorder-1.0.0-SNAPSHOT.jar
java -jar mes-process/target/mes-process-1.0.0-SNAPSHOT.jar
java -jar mes-quality/target/mes-quality-1.0.0-SNAPSHOT.jar
java -jar mes-dashboard/target/mes-dashboard-1.0.0-SNAPSHOT.jar
java -jar mes-gateway/target/mes-gateway-1.0.0-SNAPSHOT.jar

# 4) Start .NET device gateway
cd mes-device-gateway/src/MesDeviceGateway && dotnet run

# 5) Start frontend
cd mes-frontend && npm install && npm run dev
```

### API Quick Check

```bash
# Sign in via gateway (port 9090)
curl -X POST http://localhost:9090/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username": "admin", "password": "admin123"}'

# Query work orders with the returned JWT
curl "http://localhost:9090/api/workorder/page?current=1&size=10" \
  -H "Authorization: Bearer <token>"
```

---

## Access & Demo Accounts

| Service | URL | Notes |
| --- | --- | --- |
| **Web UI** | http://localhost:3000 | Vue 3 application (EN / 中文) |
| API Gateway | http://localhost:9090 | Spring Cloud Gateway |
| Auth Service | http://localhost:8081/doc.html | Knife4j API docs |
| Work Order Service | http://localhost:8082/doc.html | Knife4j API docs |
| Process Service | http://localhost:8083/doc.html | Knife4j API docs |
| Quality Service | http://localhost:8084/doc.html | Knife4j API docs |
| Dashboard Service | http://localhost:8085/doc.html | Knife4j API docs |
| AI Service | http://localhost:8087/docs | FastAPI Swagger UI (disabled by default; set `AI_ENABLE_DOCS=true` and authenticate with JWT) |
| Device Gateway | http://localhost:5000 | ASP.NET Core |
| MySQL | `127.0.0.1:3306` | root / `MYSQL_ROOT_PASSWORD` in `.env` |
| Redis | `127.0.0.1:6379` | `REDIS_PASSWORD` in `.env` |
| EMQX Dashboard | http://localhost:18083 | admin / `EMQX_DEFAULT_PASSWORD` in `.env` |
| MQTT (EMQX) | `127.0.0.1:1883` | Authenticated MQTT broker (loopback only by default; see Deployment Guide for LAN/TLS) |

| System | Username | Password | Notes |
| --- | --- | --- | --- |
| Web UI | `admin` | `admin123` | Demo account — change immediately in production |
| EMQX | `admin` | `EMQX_DEFAULT_PASSWORD` from `.env` | MQTT broker console |
| MQTT device gateway | `mes-gateway` | `MQTT_GATEWAY_PASSWORD` from `.env` | Subscribe-only account (`mes/device/+/data`, `mes/device/+/status`) |
| MQTT devices / simulator | `mes-device` | `MQTT_DEVICE_PASSWORD` from `.env` | Publish-only account (`mes/device/+/data`, `mes/device/+/status`) |

**Built-in roles** (menu and button permissions are controlled by role / permission codes):

| Role | `role_code` | Scope |
| --- | --- | --- |
| Administrator | `ADMIN` | Full access to every menu and action |
| Production Manager | `MANAGER` | Production, planning, reporting, base data, inventory and alarms |
| Operator | `USER` | Basic shop-floor operations and base-data read access |
| Quality Inspector | `QC` | Quality inspection, traceability and base-data read access |
| Equipment Engineer | `ENGINEER` | Device monitoring, maintenance, base data and inventory read access |

<details>
<summary><b>Security Notes</b></summary>

- Gateway JWT authentication for all business APIs (CORS whitelist configurable via `CORS_ALLOWED_ORIGINS`); JWTs carry `tokenVersion`, and the gateway, Java services and AI service validate live account status, deletion flag and token version, so password resets, role changes and disabling revoke all previous tokens immediately
- Public self-registration is disabled by default (`AUTH_REGISTRATION_ENABLED=false`); administrators create accounts through the validated user-management API
- WebSocket through gateway `/api/ws/**` with token via `Sec-WebSocket-Protocol` (or `?token=` fallback)
- Shared Redis token blacklist for logout, also enforced by the AI service; blacklist checks fail closed by default when Redis is unavailable
- Explicit read permissions protect dashboard, device/alarm, report, base data and inventory endpoints (`dashboard`, `device:view`, `report:view`, `basic:view`, `inventory:view`); write operations are protected by `@RequirePermission` / `@RequireRole`; passwords are hashed with BCrypt and admin password creation/reset enforces the server-side password policy
- MQTT access requires authentication and is authorized by a default-deny ACL (no anonymous clients); port 1883 binds to `127.0.0.1` by default, and LAN access requires explicit `MQTT_BIND_ADDRESS=0.0.0.0` plus TLS/firewall controls
- AI service binds to `127.0.0.1` by default, checks live account status and backend RBAC permission codes on every endpoint, and reads business data through backend APIs with the user's token
- AI Agent mutating tools require single-use confirmation tokens bound to the user, tool, arguments and expiry; ONNX is the supported model format and the Pickle fallback is disabled unless explicitly enabled
- Login rate limiting, nginx security response headers (CSP, X-Frame-Options, nosniff, Referrer-Policy, Permissions-Policy), and all database/middleware secrets injected through `.env` / environment variables

</details>

---

## Bilingual by Design (i18n)

Virtual Path MES is built bilingual from the ground up — **English** and **Simplified Chinese** are first-class citizens.

- **Instant switching** — change language from the login page or **System Settings → Appearance → Language**; the whole UI updates without reload
- **Complete coverage** — navigation, dashboards, 3D twin labels, charts, tables, dialogs, validation messages, notifications, exports and API errors
- **Element Plus in sync** — pagination, date pickers and built-in components switch locale together with the app
- **AI answers in your language** — `Accept-Language` is attached to every API request; AI insights, device analysis, alarm analysis and the AI Agent receive explicit language instructions and localized prompts
- **Per-user persistence** — language preference is stored locally, saved to `/auth/settings` and restored on your next visit
- **Developer-friendly dictionaries** — Chinese source keys with typed English modules under `mes-frontend/src/i18n/locales/en-US/`, missing translations fall back gracefully

<table>
<tr>
<td width="55%" valign="middle">

### Brand Identity

The Virtual Path identity is a 45°-cut corner plate carrying three nested chevrons — *plan, execute, trace* — paired with a constructed `MES` wordmark whose blue **V** core echoes the mark.

| Token | Hex | Role |
| --- | :---: | --- |
| **Ink** | `#0A0B0D` | Dark surfaces, light-theme plate & type |
| **Paper** | `#F2F0E9` | Light surfaces, dark-theme plate & type |
| **Path Blue** | `#0A84FF` | Active route, emphasis & links |

</td>
<td width="45%" valign="middle">
<img src="docs/screenshots/login.jpg" alt="Sign-in experience" width="100%" />
</td>
</tr>
</table>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="mes-frontend/public/brand-wordmark-dark.svg" />
    <source media="(prefers-color-scheme: light)" srcset="mes-frontend/public/brand-wordmark.svg" />
    <img src="mes-frontend/public/brand-wordmark.svg" alt="Virtual Path MES wordmark" width="360" />
  </picture>
  <br />
  <sub>Full brand kit, SVG sources, social preview and Sigilgen scene files: <a href="docs/brand/README.md"><code>docs/brand/</code></a></sub>
</p>

---

## Roadmap & Good First Issues

| Resource | Purpose |
| --- | --- |
| [Roadmap](docs/ROADMAP.md) | Milestones v1.2.0 and v1.3.0, themes and status |
| [Public roadmap issue](https://github.com/Virtual-Path/virtual-path-mes/issues/78) | Pinned index with links to every roadmap initiative |
| [v1.2.0 milestone](https://github.com/Virtual-Path/virtual-path-mes/milestone/1) | Shop-floor experience, analytics and developer ecosystem |
| [v1.3.0 milestone](https://github.com/Virtual-Path/virtual-path-mes/milestone/2) | Enterprise integration, observability and AI operations |
| [Good First Issues](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) | Small, well-scoped tasks with clear acceptance criteria |
| [Help Wanted](https://github.com/Virtual-Path/virtual-path-mes/labels/help%20wanted) | Broader tasks where maintainers welcome contributions |

New contributors can browse the [`good first issue`](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) label. Each issue lists context, acceptance criteria and reference files.

---

## Documentation

| Document | Description |
| --- | --- |
| [Documentation Hub](docs/README.md) | Entry point for all project docs and module READMEs |
| [Roadmap](docs/ROADMAP.md) | Public roadmap, milestones and good first issues |
| [Development Guide](docs/DEVELOPMENT.md) | Local setup, architecture conventions, API debugging, ports |
| [Frontend Guide](docs/FRONTEND.md) | Frontend architecture, routing, permissions, stores, theming and i18n workflow |
| [Device Connectivity Guide](docs/DEVICE_CONNECTIVITY.md) | Industrial protocol adapters (Modbus TCP / OPC UA / SECS-GEM), configuration reference, edge templates and WPF simulator testing |
| [Integration Architecture](docs/INTEGRATION_ARCHITECTURE.md) | Integration modularization plan: contracts, event envelope, connector boundaries, security and phased roadmap |
| [Integration Contracts](contracts/README.md) | JSON Schema event envelope, device telemetry/status payload contracts, examples and contract tests |
| [Scoped API Tokens](docs/API_TOKENS.md) | API token format, scopes, admin API/UI, gateway/service/AI validation and security checklist |
| [Audit Log](docs/AUDIT_LOG.md) | Structured audit log, admin query/export API and UI, retention |
| [Webhooks](docs/WEBHOOKS.md) | Outbox, webhook subscriptions, HMAC signatures, retry/DLQ and replay |
| [SSO / OIDC](docs/SSO_OIDC.md) | Generic OIDC single sign-on setup and identity mapping |
| [AI Operations](docs/AI_OPERATIONS.md) | Pluggable LLM providers, anomaly/RUL, predictive maintenance, knowledge base, metrics and eval |
| [Observability](docs/OBSERVABILITY.md) | Prometheus metrics, OpenTelemetry tracing, Prometheus/Grafana dashboards |
| [HA Deployment](docs/HA_DEPLOYMENT.md) | Kubernetes HA reference topology and Helm chart (`deploy/helm/virtual-path-mes`) |
| [Deployment Guide](docs/DEPLOYMENT.md) | Docker Compose deployment, environment variables, production checklist |
| [Database Design](docs/DATABASE.md) | Schema, ER relationships, initialization and migrations |
| [Changelog](docs/CHANGELOG.md) | Full version history (current release **v1.1.1**) |
| [Brand Kit](docs/brand/README.md) | Logo concept, colors, typography, social preview and asset regeneration |
| [Contributing Guide](CONTRIBUTING.md) | Contribution workflow, coding standards, local checks and PR checklist |
| [Support Guide](SUPPORT.md) | Getting help, diagnostics, bug report contents and supported versions |
| [Security Policy](SECURITY.md) | Supported versions, private vulnerability reporting and coordinated disclosure |
| [Code of Conduct](CODE_OF_CONDUCT.md) | Community expectations |

Module-level READMEs live alongside each service: [`mes-common`](mes-common/README.md), [`mes-gateway`](mes-gateway/README.md), [`mes-auth`](mes-auth/README.md), [`mes-workorder`](mes-workorder/README.md), [`mes-process`](mes-process/README.md), [`mes-quality`](mes-quality/README.md), [`mes-dashboard`](mes-dashboard/README.md), [`mes-ai-service`](mes-ai-service/README.md), [`mes-frontend`](mes-frontend/README.md), [`mes-device-gateway`](mes-device-gateway/README.md), [`mes-device-simulator-wpf`](mes-device-simulator-wpf/README.md), [`sql`](sql/README.md), [`scripts`](scripts/README.md).

---

## Contributors

Thanks to the people who have contributed code, tests, documentation and issue reports:

- **xianshi3** — creator and maintainer
- **NeonKern3l** — frontend unit tests for dashboard data normalizers ([#79](https://github.com/Virtual-Path/virtual-path-mes/pull/79)) and i18n helpers ([#94](https://github.com/Virtual-Path/virtual-path-mes/pull/94))

Dependency updates were merged from Dependabot pull requests #80, #82, #83, #85, #87, #89, #90 and #91.

---

## Contributing

Contributions of all sizes are welcome — bug fixes, features, docs, translations and device adapters.

1. **Fork** the repository and create a branch from `master`
2. **Pick a task** from [Good First Issues](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) or the [Roadmap](docs/ROADMAP.md)
3. **Code** following the [Contributing Guide](CONTRIBUTING.md) and existing project conventions
4. **Verify** locally:
   ```bash
   # Documentation
   npm run docs:check
   # Frontend
   cd mes-frontend && npm run lint:check && npm run type-check && npm test && npm run build
   # Backend
   mvn test
   ```
5. **Submit** a Pull Request using the PR template and wait for review

[Report a bug](https://github.com/Virtual-Path/virtual-path-mes/issues/new/choose) · [Request a feature](https://github.com/Virtual-Path/virtual-path-mes/issues/new/choose) · [Get support](SUPPORT.md) · [Report a security issue](SECURITY.md)

---

## License

Released under the [MIT License](LICENSE). Free for learning, commercial use and further development — please keep the copyright and license notice.

---

<div align="center">

**If Virtual Path MES helps you, please give the project a star — it means a lot to the team.**

<sub>Built with Spring Cloud · Vue 3 · Three.js · FastAPI · .NET 8 · Event-driven Industrial IoT</sub>

</div>
