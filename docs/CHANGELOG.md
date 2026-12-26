**English** | [简体中文](CHANGELOG.zh-CN.md)

# Changelog

## Project Overview

Virtual Path MES - The Virtual Path MES System

- **Created**: 2026-04-04
- **Tech Stack**: Java (Spring Cloud) + .NET 8 + Python + Vue 3 + WPF
- **Architecture**: Microservices architecture supporting 2000+ concurrent device connections

---

## Unreleased

### Integration, Operations, Shop-floor and AI Roadmap Delivery

- **Operator mode UI refresh**: redesigned `/operator` with dark/light theme tokens, header controls (online status, offline queue sync badge, theme/language/return), responsive three-column layout, progress ring and KPI tiles, quick report panel and traceability timeline; updated BarcodeScanner styling and OIDC callback theme tokens

- **Audit log foundation (#102)**: added `sys_audit_log` (`V24__audit_log.sql`), shared `AuditService`/`AUDIT` logging, audit hooks for login/OIDC/password, admin user changes, permission overrides, API tokens, webhooks, maintenance proposals and AI write confirmations; admin query page/CSV export (`/auth/audit-log`) with 180-day retention job and bilingual `docs/AUDIT_LOG.md`
- **Outbox and signed webhooks (#103)**: added `sys_outbox_event` / `sys_webhook_subscription` / `sys_webhook_delivery` (`V25__outbox_webhooks.sql`), `OutboxService` event emission from work order lifecycle, scheduled fan-out and delivery worker with HMAC-SHA256 signatures, timestamp/replay headers, retries/backoff/DEAD status, replay/test APIs and System -> Webhooks UI; bilingual `docs/WEBHOOKS.md`
- **Shop-floor experience (#74)**: PWA manifest/service worker and focused touch Operator Mode (`/operator`) with camera/keyboard barcode scanning, offline report queue and SN traceability lookup; OEE/report drill-down dimensions by shift and product model; saved report filters and CSV/Excel/PDF exports; batch work order actions; BOM version comparison (API + UI dialog); printable bilingual Work Order Traveler (`/workorder/:id/traveler`)
- **Developer platform (#77)**: unified gateway OpenAPI aggregation (`GET /api/openapi`) with API Docs page; Helm chart (`deploy/helm/virtual-path-mes`) and HA reference (`docs/HA_DEPLOYMENT.md`); `npm run demo:reset` seed reset script; reference sample protocol adapter project/template and tests; expanded frontend component testing with a lightweight Vue `createApp` mount helper (BarcodeScanner/OperatorView tests); GitHub Release workflow with generated contributor notes
- **Enterprise identity and observability (#75)**: generic OIDC authorization-code login in `mes-auth` with Redis state validation, auto-provisioned USER accounts, frontend SSO button and callback route (`docs/SSO_OIDC.md`); per-user ALLOW/DENY permission overrides (`sys_user_permission`, `V26__user_permissions.sql`, admin UI); Prometheus metrics (`/actuator/prometheus`, AI `/metrics`), Micrometer OpenTelemetry tracing bridge, observability compose stack (collector/Prometheus/Grafana provisioning) and overview dashboard (`docs/OBSERVABILITY.md`)
- **AI operations (#76)**: pluggable LLM providers (ZhipuAI, OpenAI-compatible, Ollama/vLLM, mock) with guardrails; configurable MAD/z-score anomaly detection and linear RUL endpoints with thresholds; predictive maintenance proposal -> approval -> automatic maintenance work order workflow (`ai_maintenance_proposal`, `V27__maintenance_proposals.sql`, `/maintenance` UI); knowledge base management UI with chunked ingestion/persistence (`/knowledge-base`); AI request/token/latency/guardrail metrics; evaluation harness (`mes-ai-service/evals/run_eval.py`) with dataset/tests; bilingual `docs/AI_OPERATIONS.md`
- **Database and tests**: schema verified fresh vs upgrade on MySQL 8.0.33 (45 tables, 585 columns, 172 index columns = 137 distinct indexes; markers V10_1/V20/V21/V22/V23/V24/V25/V26/V27/V28/V29; `V29__dispatch_exceptions.sql` folded into `sql/init.sql` with demo whitelist/exception seeds); full Maven, AI/contract pytest, .NET gateway (32) and frontend component tests/build pass. Live full-stack verification through the gateway (`scripts/verify-live-mes.py`: sim API, AI orchestrator, M5 bindings/InfluxDB calibration/WebSocket realtime sync, M6 dispatch/exceptions) passes against Docker MySQL/Redis/InfluxDB/Kafka

### Device Connectivity Layer

- **Industrial protocol adapters**: added a config-driven adapter framework to the .NET 8 device gateway with built-in Modbus TCP (FC01/02/03/04, UInt16/Int16/UInt32/Int32/Float32, scaling, offset, word swap), OPC UA (official OPC Foundation client, NodeId reads, username/password and optional Sign / SignAndEncrypt) and SECS/GEM HSMS-SS (Active/Passive, Select/Linktest, S1F3/S1F4 status polling) adapters; telemetry reuses the existing cleansing, deduplication, Redis heartbeat and Kafka pipeline with per-adapter reconnect backoff and `GET /api/adapters` status
- **Reusable edge gateway templates**: added `mes-device-gateway/templates/` with Modbus TCP PLC, OPC UA cell, SECS/GEM tool, mixed-line and local WPF simulator configurations; `Gateway:AdapterConfigFile` / `Gateway__AdapterConfigFile` loads template files directly, and `Gateway:Adapters` supports inline configuration and environment-variable binding
- **WPF simulator extraction, protocol endpoints and bilingual UI**: extracted `SimulatedDevice`, `SimulationScenario`, the new `DeviceSimulationEngine` and `SimulationSnapshotStore` into cross-platform `MesDeviceSimulator.Core`; added local Modbus TCP slave (default port 1502) and HSMS-SS passive endpoint (default port 5000) with a Protocol Simulation panel in the WPF UI; shared SECS-II / HSMS frame codec moved to `MesDeviceProtocols`; added runtime Simplified Chinese / English localization (`Localization.cs` + `{loc:Loc key}` XAML markup extension, top-bar language toggle, localized login dialog / dialogs / status messages / scenarios / device types, and persisted `Language` config)
- **Tests and CI**: added .NET test projects covering Modbus/SECS protocol codecs, fake-server polling, template/config validation, OPC UA value conversion and end-to-end gateway adapters against the simulator core servers; CI now runs device gateway and simulator core tests
- **Documentation**: added bilingual `docs/DEVICE_CONNECTIVITY.md` / `docs/DEVICE_CONNECTIVITY.zh-CN.md` covering architecture, protocol support matrix, full adapter configuration reference, address / SVID mappings, template usage, WPF simulator end-to-end testing, extension guide, security checklist and troubleshooting; linked from README, documentation hub, deployment / development guides and module READMEs

- **Device protocol tracking and frontend device management**: added `dash_device_status.protocol` (`sql/V22__device_protocol.sql`, synced `sql/init.sql`) with normalized values (`MQTT`, `MODBUS_TCP`, `OPC_UA`, `SECS_GEM`, `HTTP`, custom); the Kafka device-data consumer maps gateway `dataType` to the protocol field, device create/update APIs validate and persist it, and the Device Monitoring page now displays protocol badges, includes protocol in detail / search / AI context, and allows selecting or entering an access protocol in the device master dialog

### Integration Modularization Preparation

- **Architecture plan**: added bilingual `docs/INTEGRATION_ARCHITECTURE.md` / `.zh-CN.md` covering current integration inventory, target layered architecture, canonical event envelope draft, module boundaries, configuration/secret conventions, security baseline, observability, testing strategy, phased plan and open decisions
- **Phase 1 contracts and adapter projects**: extracted `MesDeviceGateway.Contracts` (`IDeviceProtocolAdapter`, `AdapterConfig`, `DeviceDataMessage`, `DeviceStatusMessage`) and split Modbus TCP, OPC UA and SECS-GEM adapters into `MesDeviceGateway.Adapters.*` projects; the host keeps configuration loading, validation, supervision and status endpoints while configuration templates, existing config keys and `/api/adapters` behavior remain compatible; all 29 gateway tests and 4 simulator core integration tests pass
- **Integration contracts**: added `contracts/` with Draft 2020-12 `event-envelope.schema.json`, `device-telemetry-payload.schema.json`, `device-status-payload.schema.json`, valid examples, bilingual contract documentation and 18 pytest contract tests (positive/negative coverage); CI installs `jsonschema` and validates contracts in the AI tests job
- **Scoped API tokens (#101)**: added `sys_api_token` (`sql/V23__api_tokens.sql`, synced `sql/init.sql`) and `mes_pat_<random>` tokens stored only as SHA-256 hashes with prefix, validated permission-code scopes, expiry, immediate revocation and last-used tracking; admin API (`/auth/api-token/list`, `POST /auth/api-token`, `DELETE /auth/api-token/{id}`) and System -> API Tokens UI (create with scope/expiry selection, copy-once token dialog, revoke), gateway Redis-cached token authentication, Java service DB-backed token validation with scope-only permissions, AI service direct token validation, structured `AUDIT` entries for token create/revoke/use (persistent audit viewer tracked in #102), bilingual `docs/API_TOKENS.md` and backend/AI tests

### Repository Cleanup and Open-Source Compliance

- Moved the Docker registry mirror example from root `docker-daemon.json` to `infra/docker/daemon.json`; updated bilingual development documentation, README / CONTRIBUTING repository maps and CODEOWNERS
- Removed emoji from device monitoring, planning board and AI assistant UI strings in favor of plain labels and Element Plus icons; updated English dictionary keys
- Deduplicated `.gitignore`, added missing Python / tool cache patterns and removed local cache, log and runtime artifacts; added MIT license badges and .NET project license / repository metadata; clarified Code of Conduct reporting contact

---

## v1.1.1 (2026-12-22)

> **Release theme: Security hardening, core MES operations and login refresh** — hardened MQTT / RBAC / token revocation and AI safeguards, completed core MES operations (shifts, inventory, work-order material flow), modernized dependencies and bilingual documentation, and redesigned the login page.

### Release Highlights

- **Security hardening**: EMQX authentication and default-deny ACL, MQTT loopback binding by default, public registration disabled, explicit read permissions, `token_version` revocation (`V21`), hardened admin user management, AI service live auth / RBAC / single-use confirmation tokens / error sanitization, and nginx security headers
- **Core MES operations**: shift and work-calendar management, Inventory Center, device master data, work-order BOM linkage with material issue / return / finished-goods posting (`V20`), and live production reports from approved work reports
- **UI and workflow completeness**: fixed admin user management and role permission tree, quality reverse traceability, real telemetry / report data for device AI analyses, Work Order CSV export (#69), Dashboard AI insight copy (#70), accessibility labels (#71), AI OpenAPI examples (#72), frontend contributor guide (#73), headless device simulator, Kafka dual-listener local fix, and redesigned login page
- **Dependencies, documentation and repository hygiene**: compatible Spring Boot 3.3.13 / Spring Cloud 2023.0.6 and frontend upgrades, Dependabot grouping, bilingual documentation structure, documentation checker, issue / PR templates, CODEOWNERS, roadmap and brand assets
- **Community**: Good First Issues #67 and #69–#73 completed; thanks to NeonKern3l for PRs #79 and #94, and Dependabot for PRs #80, #82, #83, #85, #87, #89, #90 and #91

### Security Hardening

- **MQTT/EMQX authentication and ACL**: EMQX now requires username/password authentication (`mes-gateway` subscriber, `mes-device` publisher) seeded from environment secrets through a container entrypoint wrapper, with default-deny topic ACL (`mes/device/+/data` / `mes/device/+/status` only), no anonymous access; MQTT 1883 binds to `127.0.0.1` by default (`MQTT_BIND_ADDRESS` opt-in for LAN devices with TLS/firewall guidance); device gateway and WPF simulator send credentials
- **Registration and RBAC**: public `/auth/register` is disabled by default (`AUTH_REGISTRATION_ENABLED=false`); added explicit read permissions (`dashboard`, `device:view`, `report:view`, `basic:view`, `inventory:view`) on dashboard, alarm, base-data, material, BOM, inventory and shift-calendar endpoints with matching frontend route/menu guards and role assignments
- **Token revocation and account state**: added `sys_user.token_version` (`sql/V21__security_hardening.sql`, synced `sql/init.sql`); JWTs carry `tokenVersion`; gateway/services/AI reject legacy tokens and validate live account status, deletion flag and token version; password change, admin password reset, role change and disabling revoke all previous tokens; Redis blacklist checks fail closed by default
- **Admin user management hardening**: replaced raw entity binding with validated DTOs, enforced `PasswordPolicy` on create/update/reset, validated role existence, restricted mutable fields, incremented token version on password/role/status changes, and blocked deleting the current account
- **AI service hardening**: live user status/token-version/RBAC permission checks on all AI endpoints; AI analysis reads device/process data through backend APIs with the user's token instead of direct MySQL queries; confirmation tokens are HMAC-bound to user + tool + args + expiry and single-use (replay protected); Pickle model fallback disabled by default and `.pkl` files removed from the repository; raw error/exception details sanitized; default bind address changed to `127.0.0.1` (containers explicitly set `AI_HOST=0.0.0.0`)
- **Frontend/infra**: nginx now sends CSP, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy` and `Permissions-Policy` headers; `.env.example`, `scripts/dev.mjs`, Docker Compose and CI updated for the new required MQTT secrets
- **Tests and docs**: added backend tests for token-version/status validation, registration gate, admin user security and fail-closed blacklist; added AI tests for confirmation token binding/expiry/replay, RBAC, backend API data access, error sanitization and Pickle opt-in; updated bilingual security/development/deployment/database/module documentation

### Frontend, UI & Login Refresh

- **Frontend/UI completeness**: fixed admin user management (password create/reset, role assignment by role code, inactive user listing, role display), role permission tree now exposes top-level button permissions such as `basic:view` / `inventory:view`, added reverse traceability dialog to Quality Management, and device SPC/fault/capacity analysis now uses real telemetry/production history instead of generated sample data
- **Contributor and workflow features**: added Work Order CSV export with localized headers and 1000-row safety cap, Dashboard AI insight copy button, accessible labels/tooltips for icon-only action buttons, OpenAPI summaries and request/response examples across AI routes, bilingual `docs/FRONTEND.md` architecture/i18n contributor guide, and a standard-library headless device simulator `scripts/device-simulator.py`
- **Local development pipeline**: Kafka compose listeners now advertise `kafka:9092` for containers and `localhost:9092` for host-run services via dual listeners, fixing host-side Kafka resolution errors in the MQTT -> Kafka -> dashboard flow
- **Login page redesign**: rebuilt the sign-in experience with a split layout (dark brand hero with wordmark, feature grid and ambient background on the left; login card with language / theme controls, live system status, rotating announcements and restyled form / captcha on the right), responsive mobile layout, reduced-motion and accessibility support, and matching English translations

### Contributors

Thanks to **NeonKern3l** for the frontend unit test contributions in [#79](https://github.com/Virtual-Path/virtual-path-mes/pull/79) (dashboard `toList` normalizer tests, #68) and [#94](https://github.com/Virtual-Path/virtual-path-mes/pull/94) (i18n helper tests, #67), and to Dependabot for dependency pull requests #80, #82, #83, #85, #87, #89, #90 and #91. Maintained by **xianshi3** with all Virtual Path MES contributors.

---

### 2026-12-21 — Basic MES Functional Completeness

- **Shift & work calendar management**: added shift and work-calendar CRUD APIs under `/workorder/shift` and `/workorder/calendar` with validation (unique codes/dates, non-identical start/end times, guard requiring at least one active scheduling shift) plus a bilingual "Shifts & Work Calendar" page with monthly calendar view and dialogs; the planning board consumes the maintained data directly
- **Inventory center**: added `GET /dashboard/inventory/overview` (all materials including unstocked ones, per-warehouse/batch quantities, locked/available stock, value, low-stock and out-of-stock flags, warehouse list) and paged `GET /dashboard/inventory/transaction/page` enriched with material code/name/unit; added a bilingual Inventory Center page with stat cards, low-stock banner, filters, stock initialization/adjustment dialogs and transaction ledger
- **Device master data UI & validation**: added device create/edit/delete actions in the device list, a master-data dialog with type/status/workstation/production-line/initial telemetry fields, and backend validation for device code uniqueness, allowed status values, immutable device code and clearing workstation/line assignments
- **Work order BOM linkage, material issue/return and finished-goods posting**: work orders can link `product_id` / `bom_id` (auto-matching the preferred published/released/validated BOM for a product and filling product name/model), show BOM requirements including scrap rate, net issued / returned quantities, remaining requirement and available stock; issuing deducts available stock (preserving locked quantities) and writes `ISSUE` transactions, returning restores stock with `RETURN` transactions, and completing a linked work order posts finished goods with a `RECEIVE` transaction guarded by `finished_stock_posted`
- **Schema migration V20**: added `sql/V20__work_order_material.sql` (idempotent columns/indexes on `wo_work_order` + new `wo_material_issue` table), synced `sql/init.sql` (32 tables) and documentation
- **Live production report source**: `GET /dashboard/report/production` now aggregates approved work reports (`wo_work_report` + `wo_work_order`) for output / qualified / defective / quality and combines daily OEE availability/performance from `dash_oee_data`, with date-range normalization and `dataSource: WORK_REPORT`
- **Tests**: added backend unit tests for shift/calendar CRUD, work-order material planning/issue/return/finished-goods posting, inventory overview/transactions, device validation and work-report production report; verified API end-to-end flows and new pages in a headless browser

---

### 2026-12-20 — Dependency Modernization, Documentation & Repository Hygiene

#### Dependency Modernization and Compatibility Optimization

- **Dependabot backlog cleanup**: Cleared all 11 stale dependency PRs #55–#66 (compatible updates landed directly or were merged via aggregated PRs #80 / #82; incompatible major versions were closed with reasons recorded), leaving zero open PRs; `dependabot.yml` now enables minor / patch grouping per ecosystem, ignores automatic major-version upgrades for npm / Maven, and adds the `dependencies` label
- **Backend compatibility upgrades**: Spring Boot 3.3.13, Spring Cloud 2023.0.6; MyBatis-Plus 3.5.19 (added the `mybatis-plus-jsqlparser` pagination dependency, migrated `IService` / `ServiceImpl` to the `mybatis-plus-spring` package, and manually initialized `TableInfo` in tests); MySQL Connector/J 8.4.0, Druid 1.2.28, fastjson2 2.0.66, Hutool 5.8.48, Kafka Clients 3.9.2, JJWT 0.13.0; fixed test method ambiguity caused by the `BaseMapper.insert` overload. Upgrading to Spring Boot 3.5+ requires switching to the Spring Cloud 2024/2025 release train accordingly, so it is ignored in the Dependabot configuration and deferred for manual evaluation
- **Frontend compatibility upgrades**: Element Plus 2.14.10, Axios 1.22.0, Vue 3.5.48, Vue Router 4.6.5, Vue ECharts 8.4.0, Three.js 0.187.0, @types/three 0.187.0, TypeScript 5.9.3, Marked 18.4.2, Vite 6.4.6, Vitest 5.1.2, Vue-TSC 3.4.3, DOMPurify 3.5.1, Happy DOM 21.0.4, jsdom 30.1.3, Sass 1.109.0, etc. (the last 4 of which were merged via Dependabot aggregated PR #80); fixed unused references and numeric type issues exposed by vue-tsc 3 strict checks
- **Security and CI**: frontend `npm audit` dropped from 10 vulnerabilities (2 critical / 2 high) to only 5 moderate in the ESLint dev chain, with 0 vulnerabilities in production dependencies; GitHub Actions upgraded `actions/setup-java@v6` and `github/codeql-action@v4`

#### Documentation Internationalization

- **Bilingual documentation structure**: every documentation file now ships an English default (`*.md`) and a Simplified Chinese mirror (`*.zh-CN.md`) with a language switcher at the top; covers `docs/`, root community guides (`CONTRIBUTING`, `SECURITY`, `CODE_OF_CONDUCT`), all module READMEs, `sql/README` and `scripts/README`
- **Documentation consistency check**: fixed stale schema documentation (added V14–V18 migration history, `sys_user.settings` and `wo_work_report` audit fields), closed an unclosed code fence and corrected anchors; added the missing `wo_work_report` audit columns to `sql/init.sql` so fresh installs match V18 migrations, and localized issue / PR templates

#### Documentation Cleanup and Accuracy Refresh

- **Removed obsolete portfolio documents**: deleted `docs/COMPETITION.md`, `docs/INTERVIEW.md` and `docs/PPT_OUTLINE.md` together with their Simplified Chinese mirrors (6 files), and cleaned their entries from the documentation hub
- **Version and project metadata refresh**: updated supported versions to `v1.1.x`, contribution branch guidance to `master` (plus `mvn test` / `npm run lint:check` / bilingual documentation checks), Spring Boot 3.3.13 references, GitHub Pages stack chips, clone URL (`Virtual-Path/virtual-path-mes`), migration range (`V2 ~ V18`), Node.js `>= 18.18` requirements and removed the completed Good First Issue #68 from the roadmap
- **Module and API documentation fixes**: corrected routes and permissions for work orders (report approval and planning board), process templates/parameters/steps, quality forward/reverse traceability, authentication lockout window and personal settings, gateway rate limiting/whitelist, dashboard alarm table names, AI Agent confirmation-token flow and `kb/categories`, common-module test count, frontend versions/routes and AI service dependency versions
- **Database documentation rebuilt against the real schema**: documented all 30 tables with actual fields, types, defaults and indexes (added material, BOM, inventory, production line, workstation, device status, production stats and OEE tables; fixed `qms_traceability`, `wo_work_order`, `proc_template`, `proc_parameter` and `mes_workstation`), refreshed the ER diagram and index summary, and aligned demo seed counts with a fresh `sql/init.sql` import

#### Open-source Repository Hygiene

- **Standards and metadata**: added `.gitattributes` (LF normalization plus binary asset rules), `.nvmrc` and `.python-version` toolchain pins, `.github/CODEOWNERS`, bilingual `SUPPORT.md` / `SUPPORT.zh-CN.md` support guide, issue template chooser contact links, private vulnerability reporting link with coordinated disclosure / safe harbor in the security policy, and repository metadata in `package.json` / `mes-frontend/package.json` / `pom.xml`
- **CI and dependency automation**: CI now uses least-privilege `contents: read` permissions, run concurrency cancellation, manual `workflow_dispatch`, strict `npm run lint:check`, a new `scripts/check-docs.mjs` documentation check, and a dedicated AI service `pytest` job; Dependabot now also covers `pip`, Docker base images and NuGet dependencies with grouped minor / patch updates
- **Contributor experience**: expanded the bilingual contributing guide with a repository map and shared frontend component guidance, documented the documentation checker in `scripts/README.md`, and aligned PR template checks with local / CI commands

#### UI Fixes

- **Dropdown text alignment**: Fixed the `el-select` dropdown option box model and overridden line-height so option labels and the selected checkmark stay vertically centered and are no longer clipped or misaligned in dark and light themes

#### Basic Data and Database Hardening

- **Basic data backend validation and integrity**: standardized material type codes (`RAW/SEMI/FINISHED/SUPPLY`), validated statuses / codes / stock ranges / scrap rates, trimmed and normalized fields, enforced unique codes, and blocked deletion while production lines, workstations, materials, BOM items, inventory or transactions still reference the record; BOM item endpoints now require and verify the `bomId` path, and BOM validation detects circular references
- **Inventory and schema alignment**: material list responses now include stock aggregated across warehouses; inventory adjustments record valid `RECEIVE` / `ISSUE` transactions with reference type `ADJUST` and never write the generated `available_quantity` column; added `V19__basic_data_fixes.sql` (`bom_item.update_time`, legacy Chinese material type migration, status / reference comment alignment, `schema_migration_marker` normalization) and synced `sql/init.sql` with the full `V2 ~ V19` upgrade path (31 tables)
- **Basic data UI fixes**: fixed pagination / filtering and numeric ID handling on the production line, workstation, material and BOM pages; standardized BOM scrap rates as percentages, cleared stale form IDs after create / edit, displayed aggregated inventory quantity, and gated write actions to `ADMIN` / `MANAGER` consistent with backend authorization
- **Inventory management UI**: completed the material inventory dialog with per-warehouse / batch stock records, new inventory record creation for materials without stock rows, locked and available quantities, transaction history, and inbound / outbound adjustments with remarks; outbound adjustments now reserve locked stock on the backend so available quantity cannot go negative
- **Basic-data edit dialogs and AI input check**: rebuilt the production line, workstation, material, BOM and BOM item edit dialogs with wider two-column layouts, grouped sections, field hints, status choices and responsive spacing; exposed workstation capacity / bottleneck editing and material selection for BOM output; added a reusable AI input check panel backed by `/api/v1/form-check/run` (deterministic field / range / cross-field rules plus optional LLM review) with local fallback checks when the AI service is unavailable
- **Dialog vertical centering**: enabled Element Plus global dialog `alignCenter` so all popups and nested dialogs are centered vertically instead of being pushed down by the default `15vh` top margin
- **Basic-data list spacing and buttons**: unified vertical section gaps to 16px across the production line, workstation, material and BOM lists; standardized table card borders/shadows, cell padding (13px vertical / 16px horizontal) and pagination footers; added icon buttons, query / reset actions, result count chips and consistent row action buttons with larger column widths for all lists
- **Frontend component extraction**: added reusable `PageHeader`, `StatCard`, `DataTableCard`, `ResultCount` and entity-dialog building blocks (`EntitySummaryBar`, `EntityFormSection`, `EntityDialogFooter`, `MaterialSummaryCard`), refactored the four basic-data list views onto them (removing duplicated markup and scoped styles), and extracted the shared `idKey` helper into `utils/id.ts`
- **Tests**: added backend unit tests for basic-data services, BOM controller item paths and BOM / inventory logic

---

### 2026-12-19 — Community and Brand Presence

- **GitHub roadmap and starter tasks**: Added `docs/ROADMAP.md`, the `roadmap` label, the `v1.2.0` / `v1.3.0` milestones, and a pinned public roadmap Issue (#78); broke down 4 roadmap themes and created 7 `good first issue` items with acceptance criteria
- **README hero upgrade**: Changed to a "Live Demo + One-Liner + Download" structure; added a 10-second real-usage GIF `docs/screenshots/demo.gif`, a Download badge button, and links to the roadmap and starter tasks
- **Brand and social preview**: Generated the 1280×640 social preview image `docs/brand/social-preview.png`, and filled in GitHub About info and the repository homepage
- **Documentation hub**: `docs/README.md` and the brand guidelines now also include the roadmap, demo GIF, and social preview assets

---

## v1.1.0 (2026-12-18)

> **Release theme: Internationalization and experience upgrades** — site-wide Chinese/English switching, full delivery of the system settings center, site-wide neutral UI refresh, reworked dashboard and AI insights, and a cross-platform one-click dev launcher.

### Release Highlights

- **Bilingual i18n**: Instant Simplified Chinese / English switching (login page and system settings), Element Plus locale synchronization, and matching AI reply language
- **System Settings Center**: Appearance (language / theme / compact / animations), production scheduling and work-report approval, device monitoring thresholds, quality management, notification center, and data/log preferences are all configurable
- **Site-wide UI Refresh**: Neutral Graphite + Path Blue design system, grouped sidebar navigation with a `Ctrl/Cmd + K` command palette, and dark/light themes
- **3D Digital Twin + AI**: Linked 3D factory overview and device digital twin, bulleted AI production insights, and multi-step tool calling in the AI Agent production assistant
- **Developer experience**: Zero-dependency cross-platform `scripts/dev.mjs` one-click launcher (`npm run dev`) and safer default configuration
- **Brand and documentation**: Introduced the new Virtual Path MES brand logo, rewrote the bilingual Chinese/English README (English by default, with new core-feature screenshots), removed unused components / API wrappers / DTOs and redundant orchestration files, and updated GitHub About and the v1.1.0 Release

### Developer Experience / Open-Source Engineering Standards

- **One-click dev launcher**: Added a zero-dependency cross-platform `scripts/dev.mjs` and root `package.json` (`npm run dev` / `dev:init` / `dev:doctor` / `dev:status` / `dev:logs` / `dev:stop` / `dev:down` / `dev:restart` / `dev:build` / `dev:db`), working on Windows / macOS / Linux with no `make` required
- **Works out of the box**: Automatically generates local random secrets in `.env` (local development only, never overwrites existing values, `.env` stays gitignored), brings up Docker infrastructure and waits for health, automatically runs `init.sql` + `V*.sql` on a fresh database (natural version sort), builds Java/.NET/frontend dependencies on demand, and stores background process logs and PIDs under `logs/dev/` and `var/dev/`
- **Port and process management**: Automatically shifts and reports the frontend port when occupied (supports `FRONTEND_PORT` / `--frontend-port`); stops the process tree cross-platform when halting apps; `down` can also shut down infrastructure (`--volumes` clears data volumes)
- **Infrastructure orchestration**: Added InfluxDB to `docker-compose.yml` (unifying local dev and production overlay orchestration); fixed `docker compose up` blocking caused by the Zookeeper `ruok` 4lw whitelist and the EMQX `emqx ctl status` health check; added persistent volumes for Zookeeper data/txn log, fixing Kafka cluster id inconsistency after `down/up`
- **Documentation and collaboration**: Updated the README Quick Start, `docs/DEVELOPMENT.md`, `docs/DEPLOYMENT.md`, `CONTRIBUTING.md`, `scripts/README.md`, and `sql/README.md` in sync; added delegation targets such as `make dev` to the Makefile; CI now includes launcher syntax checks and compose config validation

### UI Experience (Site-wide UI Refresh)

- **Design system**: Added `src/styles/ui-refresh.scss` to unify dark/light theme palettes, Element Plus CSS variable mappings, scrollbars, focus rings, NProgress, loading overlays, dialog/drawer/dropdown/message styles, and button/tag/table/pagination styles; the dark theme uses a neutral graphite base with a single brand-blue accent, removing large purple gradients and glow shadows for a more restrained, minimal look
- **Main shell**: Grouped sidebar with neutral active state, top breadcrumb bar, user avatar and role tag, pill-shaped tabs, ambient-light content background, and page transition effects; fixed sidebar height overflow and updated the version number display
- **Font clarity**: Removed `backdrop-filter` frosted glass from the top bar/dialogs/device HUD, `will-change` from cards and Gantt bars, and hover `filter: brightness()`; restored the native system font stack and subpixel rendering, fixing blurry text under Windows display scaling
- **Page experience**: Unified title icon badges and filter bars across pages; reworked BOM/material table column widths, code/status/inventory pills, and semantic action buttons; quality cards now map PASS/FAIL/PASSED/FAILED and show defect descriptions; the AI assistant gained an empty-conversation welcome state and quick scenario cards; production reports gained empty-data placeholders for charts; workstation/production-line/report metric cards now share consistent corner radii and hover effects
- **Launcher enhancements**: The auto-shifted frontend port is now written into the backend CORS allowlist; port probing checks both IPv4/IPv6 loopback, fixing conflicts with other services listening only on `::1`

### Full Implementation of System Settings

- **New settings UI**: System Settings is now a left grouped navigation + right settings panel layout (Appearance / Production Management / Device Management / Quality Management / Notification Settings / Data Settings / About), with unsaved-changes prompts, restore defaults, theme preview cards, and mobile responsiveness
- **Appearance**: Theme mode (dark/light preview switching), compact mode (globally reduces sidebar/content spacing and table row height), and animation toggle (disables global transitions and page-switch animations)
- **Production management**: Work order auto-numbering can be disabled so the work order number is entered manually (backend validates uniqueness); the default process template reads the real process template list and is preselected when creating work orders; work-report approval (added `V18` work-report approval fields, a pending-review list, and approve/reject endpoints; quantities count toward completion only after approval; the work order page gained a review queue dialog); auto-close on report (automatically completes the work order when planned quantity is reached)
- **Device management**: Heartbeat timeout and temperature alarm thresholds apply in real time to temperature highlighting, heartbeat timeout warnings, and alarm notifications on device monitoring cards; the WebSocket real-time push toggle can switch to polling; disabling device control permissions hides remote start/stop buttons
- **Quality management**: New quality inspections default to the configured inspection type; when a work report contains defective quantity, a failed inspection record is generated automatically and a quality abnormality notification is shown; disabling quality traceability disables traceability entry points
- **Notification center**: Added a notification bell and notification panel to the top bar (unread count, mark all read, clear); pushes device offline/heartbeat timeout/temperature exceeding limits, work order updates, failed inspections, and system announcements according to toggles; device alarms trigger on state changes and support aggregated notifications to avoid spam
- **Data and About**: Auto-refresh interval applies uniformly to the dashboard, work orders, quality, devices, alarms, and other pages (can be disabled); history retention is used to clean up local notification history; log level filters browser console output; the About page version is unified to the current release version (v1.1.0), shows open-source author xianshi3, the open-source repository, MIT license, contributor info, and community links, and adds Check for Updates (GitHub Release/Tag comparison), system documentation, and technical support dialogs

### Chinese/English Internationalization (i18n)

- **Site-wide Chinese/English switching**: Introduced `vue-i18n`, using the original Chinese text as message keys and splitting English dictionaries by business module (`src/i18n/locales/en-US/*.ts`), with missing English automatically falling back to Chinese; covers all pages and dialogs including the login page, main shell and sidebar menus, command palette, notification center, dashboard and 3D factory overview, AI production assistant, work orders/process/quality/BOM/materials/devices/digital twin/alarms/scheduling/reporting/base data/system management, etc.
- **Instant effect and language entry points**: Select Simplified Chinese / English from the top-right corner of the login page or from "System Settings → Appearance → Language"; switching updates the UI, Element Plus component locale (pagination, dates, etc.), and browser title synchronously without reloading; the language is saved with settings to `/auth/settings` and cached locally, persisted across refresh and login
- **Reactive copy and layout adaptation**: Status mappings, validation rules, dialog titles, and chart labels in scripts now update reactively via `computed`/`t()`, redrawing charts and prompts immediately on language switch; sidebar subtitles, settings group hints, metric card hints, and form placeholders were tuned for English copy length to avoid truncation in the English UI
- **AI reply language compatibility**: API requests uniformly send `Accept-Language`; dashboard AI insights, device AI suggestions, alarm AI analysis, the AI Agent assistant, and quick scenarios select prompts by the current UI language and inject language instructions; English responses support parsing by line/number into insight points
- **Multilingual data and messages**: Error prompts, confirmation dialogs, exported/copied content, and notification messages all support English; legacy Chinese material units (个/张/米/件/桶 — pieces/sheets/meters/items/drums) and inspection types (巡检/首检/全检/抽检 — patrol/first-article/full/sampling) are supported for English display, and built-in shift names (白班/夜班/中班 — day/night/middle shift) switch with the UI language

### Dashboard Homepage Optimization

- **3D factory overview enriched**: Header now shows online rate (progress bar), average/max temperature, and average speed metrics; the 3D scene adds a floating card for abnormal devices (clickable to jump to device details), device code labels, an auto-rotate toggle, and a reset-view button; hover tooltips include the device code; bottom chart titles include average speed and operating-rate summaries
- **Themed 3D factory overview**: Removed leftover purple grid/frame styling in favor of a neutral base + brand-blue wireframe that follows light/dark themes; moved the camera closer, tightened the grid, and added loading and empty-data placeholders; legends and operation hints now use solid pill bars that are clearly readable in light theme; removed duplicate device status stats from the 3D header and summary cards
- **Unified stat definitions**: Device status summaries now include "Maintenance"; the 2×2 stat cards are now Total Devices / Running (operating rate) / Idle Standby / Abnormal Devices (alarms + maintenance split), ensuring all states sum to the total device count
- **AI production insights**: The initial state now has four states — Pending analysis / Analyzing / Online / Offline — displayed as a status pill, and insights generate immediately once data and system health checks are ready, avoiding the initial false "AI service not connected" message; loading now uses skeletons; results are a restrained neutral bulleted list layered as "Title + Body" with automatic categorization of business titles, using only red/yellow dots to flag health risks and alarm anomalies and removing decorative colored side bars, colored icon blocks, numbers, and expand arrows; the footer combines quick follow-up questions, model/time info, and a custom question input; the empty state adds 3 quick analysis directions and a retry entry
- **Chart semantics and readability**: "Production Trend" became a "Device Speed Comparison" bar chart, sorted by speed descending, colored by device status, and showing a dashed average reference line; the x-axis uses three-character short codes, and the tooltip shows device name, code, speed, status, and temperature; "Device Status Distribution" became a compact donut chart without external labels, showing the total device count in the center and a fixed status legend on the right with counts and percentages, while tooltips keep percentage info; chart tooltip backgrounds are now neutral, with placeholder hints when data is empty
- **Device status monitoring**: Bottom device cards are now a horizontally scrolling single row with the harsh system scrollbar hidden, replaced by left/right arrows, edge fade hints, and a 3px thin progress indicator, plus mouse-wheel horizontal scrolling; device names are fully displayed with hover hints for device code/status/click-to-navigate and temperature threshold highlighting; status summaries now include Maintenance
- **Sidebar menu redesign (Linear / Raycast style)**: Custom grouped navigation replaces Element Plus nested menus, with consistent left alignment, smaller group-title font size and line height, no left blue bar or hover shift decorations, and a neutral-filled rounded active state; groups collapse and persist, and the group containing the current page auto-expands; kept the original VIRTUAL PATH + MES wordmark layout with reworked collapse button and collapsed icon rail; added a "Search" entry and `Ctrl/Cmd + K` command palette (live filtering, arrow-key selection, Enter to navigate, ESC to close), with icon tooltips on hover in collapsed state
- **Welcome bar and polish**: Time-of-day greeting with corrected Chinese punctuation, date/time shown as pill labels; unified top button heights, added tooltip and accessibility labels to the refresh button, and improved stat label contrast
- **Responsive behavior**: Below 1280px the left column is 300px and the system health strip wraps automatically; below 1024px it switches to a natural-height single-column layout; below 640px the welcome bar and device summary wrap automatically

### Bug Fixes

- **Quality inspection creation validation failure**: The new quality inspection dialog now has a required "Linked Work Order" dropdown (the quality service added the read-only `/quality/workorder-options` options endpoint so quality-inspector roles can select work orders without work-order menu permission), auto-filling work order number/product model/status; fixed missing `workOrderId` errors on submit; backend `checkResult` validation now allows `PENDING` (pending inspection), and the list filter adds a "Pending inspection" option
- **Work order info completion and interaction fixes**: Added the work-report records endpoint `GET /workorder/{id}/reports`; the detail dialog shows full work-report records (approval status, quantity, SN range, remarks) plus scheduling order and created/updated times; cards now show product model; the work-report dialog adds SN end, fill-all-report shortcut, and automatic good/defective quantity linkage; fixed pending-quality-inspection work orders incorrectly showing the "Report" action and pending-quality-inspection work orders not being closable; added planned end-time validation, edit validation, and duplicate-submission prevention
- **Unified list and form interactions**: Work orders, process, quality, BOM, materials, users, roles, menus, permissions, production lines, workstations, alarms, production reports, and other pages now have consistent filter-bar Enter/clear query, query button loading, and reset behavior; forms add required/format validation, submit loading, duplicate-submission prevention, Enter submit, disabled close-on-overlay-click, and clearing validation state plus input length limits on open; the user list adds keyword/status filters and result count, and role permission assignment and alarm resolution add submit loading

### Security Hardening and Redundancy Cleanup

- **Authentication and API security**: Gateway and services share a Redis token blacklist; WebSocket supports subprotocol/query-parameter tokens (effective only on WS paths); login endpoint rate limiting, password policy, and BCrypt verification hardened; mutating AI Agent tools now require a human confirmation token and validate server-side permissions and data provenance
- **Dependencies and configuration**: Removed unused dependencies (Seata/Sentinel/Java ONNX Runtime, etc.) and the invalid Spring Cloud Alibaba BOM; all database/middleware passwords and `JWT_SECRET` are now required environment variables with no public defaults; AI model ONNX and pickle files were both committed to the repository, with fallback when ONNX is missing
- **Dead code cleanup**: Deleted unused frontend components `ChartCard.vue` / `DeviceCard.vue` / `Device3DScene.vue`, the AI service's `feature_engineering.py`, and common-module `MesConstants.java`; renamed `sql/V6__seed_data.sql` to `sql/V6_1__seed_data.sql` (fixing version ordering), and added idempotent migrations V15/V16/V17
- **Documentation sync**: Updated default credentials, migration versions, ports, and script instructions in the deployment/development/database/security/module docs, and removed references to deleted files and classes

---

## v1.0.51 (2026-08-16)

### Dashboard Comprehensive Upgrade

- **Single-screen grid layout**: Single-row welcome bar (title + time on the same line), single-row system status strip, left column (2×2 stats + AI insights), right column 3D twin, and bottom horizontal mini device cards — verified to fit without scrolling
- **Three-in-one 3D factory overview** (FactoryTwin): 3D scene + bottom row of production trend/status distribution chart cards; facility wireframe, status-colored device array, breathing alarm lights, auto-rotation, and click-to-jump devices
- **AI production insights**: A single LLM call generates 3 insights as cards (auto-matched theme icons: health=red/capacity=purple/alarm=orange), typewriter output, and a bottom meta bar (model/time/elapsed) + smart quick follow-up questions (dynamically generated from real-time data)
- **System health monitoring**: 7 services health-checked via 15s polling (latency/online stats); a service counts as online as soon as it is reachable
- Animated rolling-number stat cards and frosted-glass data overlays

### Alarm Center Upgrade

- **Real data pipeline**: Device status changes automatically create/resolve alarms (entering ALARM auto-creates temperature-graded alarms; after recovery, SYSTEM auto-resolves them); a fallback scan at startup backfills existing alarming devices
- List polish: severity pills/status pills (pulsing red dot for active)/row color bars/relative time/multi-column sorting
- New features: severity distribution donut chart, today's alarm hourly bar chart, batch acknowledge/resolve, CSV export, detail drawer + AI alarm analysis (root cause/remediation suggestions)
- Fixed: missing `/alarm` route in the Vite proxy, mismatched detail field names, and llm_service context injection only recognizing fixed keys (with alarm/generic-key fallback)

### Login Page Redesign (Enterprise-Grade)

- Removed self-service registration/forgot password (accounts are provisioned centrally by administrators)
- Canvas graphical captcha (interference lines + noise + click to refresh), enterprise announcement carousel (6s), real-time system status detection (15s polling), demo account quick fill, and remember last account
- Left brand area: real logo + gradient glow + grid + floating particles + 4 feature cards, theme-compatible

### Sidebar and Experience

- Sidebar: gradient brand area/selected indicator bar/hover effects/bottom version info, supporting a custom `public/logo.png` logo (falls back to the built-in icon on failure)
- AI assistant integrated into 7 pages (work orders/scheduling/process/quality/reports/devices/alarms), with page-level session isolation (autoNew)
- Agent adds 4 tools (process templates/quality inspection records/scheduling board/production reports); LLM context injection has a generic fallback
- Agent timeout protection (execution 100s/report 30s/frontend 150s), Vite proxy crash protection (ECONNRESET), and actuator dependency added to 5 business services

---

## v1.0.50 (2026-08-14)

### Open-Source Standards Refinement

#### Security

- **Zero dependency vulnerabilities**: `npm audit` fixed 5 vulnerabilities (brace-expansion/js-yaml/nanoid high-severity transitive dependencies + echarts 5.6 moderate); echarts upgraded `5.6.0 → 6.1.0` and vue-echarts upgraded `7.0.3 → 8.1.0` (type-check/build/tests all pass); happy-dom upgraded to 20.x to fix CVE-2026 (VM escape)
- **CodeQL static security scanning**: Added `.github/workflows/codeql.yml` (Java/JS/Python, on push/PR/weekly schedule)
- **Dependabot automated dependency updates**: Added `.github/dependabot.yml` (npm monthly / Maven monthly / GitHub Actions weekly, manual verification for echarts major versions)

#### Testing

- **Backend unit tests**: mes-common now includes `spring-boot-starter-test`; added `JwtUtilsTest` (key validation/issue-and-parse/tamper protection/cross-key rejection) and `ResultTest` (unified response/pagination), 10 test cases total
- **Frontend unit tests**: Introduced Vitest + happy-dom; added `markdown.test.ts` (XSS escaping/heading levels/lists/code) and `auth.test.ts` (remember-me token storage), 10 test cases total
- **CI integration**: Frontend job adds an `npm test` step; backend `mvn package` runs unit tests automatically
- **Real bug fixed along the way**: `mdToHtml` rendered ordered lists as unordered (numbers were consumed, making ol/ul indistinguishable); switched to a `data-ord` marker for detection

#### Compliance and Documentation

- **LICENSE attribution**: Added maintainer `xianshi3` and contributors
- **CONTRIBUTING**: Pre-commit checks now include `mvn test` / `npm test` / `pytest`, and note that auth changes require syncing the checklist
- `.gitignore` now covers `coverage/` and other test artifacts

#### To Do (Repository Owner Action Required)

- Release versions: git tags only go up to `v1.0.41` while CHANGELOG is at v1.0.50; recommended to tag matching versions per CHANGELOG and create GitHub Releases
- Enable GitHub Security features: Settings → Code security → turn on Dependabot alerts / CodeQL scanning / Secret scanning

---

## v1.0.49 (2026-08-14)

### Remaining Medium/Low-Risk Remediation (Exception Handling / Concurrency / Validation / Frontend Security)

#### Backend

- **Error messages no longer leak internal details**: `GlobalExceptionHandler` 500 responses no longer return the underlying cause message (logged only); `server.error.include-message` changed to `never` in 5 services
- **Controllers stop swallowing exceptions and leaking `e.getMessage()`**: All endpoints in `PlanningBoardController` had try/catch removed and are delegated to the global handler (business conflicts `IllegalStateException` still return 400 with the message; other exceptions return a generic 500 message); same for `WorkOrderController.create`, and `detail` returns 404 when not found
- **Business exceptions standardized**: `RuntimeException` in process/quality/dashboard (template not found/published, quality inspection record not found, BOM/inventory/device not found, insufficient inventory, etc.) all changed to `BizException` → returns 400 instead of 500
- **Inventory adjustment concurrency protection**: `adjustInventory` now uses a conditional update (succeeds only when `quantity >= |delta|`), so concurrent adjustments no longer overwrite each other; conflicts prompt the user to refresh and retry
- **Kafka consumption race dropping messages**: `findOrCreateDevice` catches unique-constraint conflicts then re-queries and retries instead of swallowing the concurrent first message; removed debug-level full-message logging
- **Dead cache cleanup for process templates**: Removed writes to the write-only, never-read, never-invalidated `mes:process:template:{id}` cache
- **Immediate permission cache invalidation**: `PermissionService.evictAll()` is now called after role permission assignment/permission-code add/delete, and `evict(userId)` after user role changes (previously up to 5 minutes of delay)
- **Parameter validation completed**: Added `@NotBlank/@Size/@Min/@Max/@Pattern` to `CreateWorkOrderDTO`/`SubmitReportDTO`/`CreateTemplateDTO`/`CreateQualityRecordDTO` and `@Valid` to controllers; `size` capped at ≤ 100 on three pagination endpoints
- **SQL parameterization**: Work-report quantity accumulation `setSql` now uses the `{0}` placeholder, eliminating string-concatenation risk
- **OEE safeguards**: Empty `deviceId` returns empty data (avoiding multi-row exceptions from a full-table selectOne); empty `idealCycleTime`/`totalProducts` no longer cause NPE/division by zero
- **InfluxDB line protocol escaping**: Escaped quotes/backslashes/newlines in the status field value to prevent breaking the line protocol
- **WebSocket resource cleanup**: `DashboardWebSocketHandler` gains `@PreDestroy` to shut down the broadcast scheduler thread pool
- **Health check allowlist**: `TokenAuthFilter` allowlist adds `/actuator/` (health probes need no token) and supports directory prefix matching

#### Frontend

- **3D label XSS fix**: External data such as device name/status in `DigitalTwinScene.vue` is now uniformly escaped with `escHtml` before being concatenated into innerHTML (scripts could previously be injected via the device name)
- **Retry on permission load failure**: `permissionStore.loadCurrentPermissions` no longer sets `loaded=true` on first failure, automatically retrying on the next route navigation
- **Markdown heading levels**: `####` renders as h5 and `#####` renders as h6 (previously both level-3/level-4 output h4)

---

## v1.0.48 (2026-08-14)

### Security Hardening + Production Usability Fixes (Code Review Remediation)

#### Critical Security

- **JWT secret forced into environment variables**: Removed hardcoded default secrets from `JwtUtils` / gateway filters; startup fails if `JWT_SECRET` is empty or shorter than 32 characters; defaults in all services' application.yml are blanked, and compose/CI/scripts inject a development secret
- **Gateway zero-auth fix**: Added `JwtAuthGlobalFilter` (WebFlux); all requests except login/register/health checks must carry a valid Bearer Token, and headers such as X-User-Id are forwarded to services
- **CORS tightened**: Gateway `allowedOriginPatterns: "*" + allowCredentials: true` changed to a whitelist (defaults to localhost:3000/5173, overridable via `CORS_ALLOWED_ORIGINS`)
- **Permission annotations completed**: Added `@RequirePermission` / `@RequireRole` to process/quality/dashboard/menu/alarm/bom/material/inventory/base-data controllers, closing the "log in and access everything" privilege escalation (delete endpoints no longer trust the spoofable `X-User-Id` header and use `UserContext` instead)
- **Plaintext password storage fix**: `UserController.create/update` now uniformly applies BCrypt; `AuthService` removed the plaintext comparison fallback branch
- **InfluxDB Token / Zhipu API Key cleanup**: Dashboard default token blanked (graceful degradation when unconfigured), docker-compose.dev.yml switched to a new random token + environment variables; the real API Key was removed from workspace `.env.local`
- **WebSocket authentication**: Handshake interceptor validates the `?token=` JWT and rejects unauthorized connections; added gateway `/api/ws/**` WebSocket route
- **AI service authentication**: Added `src/security.py` (HS256 JWT verification using the standard library); all business endpoints (except /health) require a valid JWT; Agent tool calls to the backend forward the user's JWT

#### Functional Bugs

- **Double `/api` prefix in production endpoints**: Removed the `/api` prefix from all frontend URLs (working with `VITE_API_BASE_URL=/api` and the gateway StripPrefix), restoring BOM/alarm/production line/workstation APIs; `agent.ts` reuses the shared axios interceptor (with token/401 handling)
- **Inventory adjustment 500**: `Inventory.availableQuantity` is a database STORED generated column and is now marked `@TableField(exist=false)` so it is no longer written
- **SQL migration scripts made idempotent**: V2/V4/V5_5/V9/V10/V11 now use stored-procedure conditional checks (skip when column/index exists); V5_5 fixed incorrect column names (`param_name`/`report_time`); V7/V8 use `CREATE TABLE IF NOT EXISTS` (no longer DROP and lose data); V9 removed "reset all passwords in the database to admin123"; V11 process-step seeds deduplicate by (template_id, step_no); V6 inventory seed adds `batch_no='INIT-BATCH'` so the unique key can deduplicate
- **Cross-user pollution in scheduling undo stacks**: `PlanningBoardServiceImpl` undo stacks are now isolated per user (ConcurrentHashMap)
- **RoleController**: `assignPermissions` no longer swallows exceptions (the whole transaction rolls back); `list` no longer writes to the database on GET or overrides the description field
- **aiChat always-true filter**: Multi-turn conversation history now carries only persisted messages and no longer re-sends the current message

#### Medium/Low Risk

- **WebSocket frontend**: Singleton reference counting (disconnects only after all pages unsubscribe), default URL changed to same-origin gateway WS + automatic token attachment, and `rememberMe` checkbox now takes effect (sessionStorage/localStorage)
- **docker-compose**: Added healthcheck and `depends_on` conditions for MySQL/Redis/Zookeeper/Kafka/EMQX/InfluxDB; added a persistent volume for Kafka; unified gateway port to `9090:9090`; removed unused Nacos/Seata services
- **Database password unified to `123455`** (compose/application.yml/CI/docs), overridable via the `MYSQL_ROOT_PASSWORD` environment variable
- **CI**: The `Lint Frontend` step now actually runs `npm run lint` and no longer uses `continue-on-error`; added a standalone type-check step; smoke scripts inject `JWT_SECRET`
- **docker-daemon.json**: Replaced 4 defunct registry mirrors
- **Makefile stop**: Now kills processes by port (no longer depends on window titles)
- **MenuController**: Filters menus by the current user's permission codes; non-ADMIN users no longer see all admin menus
- **Trend endpoint**: `days` limited to 1~366 to prevent N+1 loop queries

---

## v1.0.47 (2026-08-14)

### Permission System Refactor + Fix for Features Hidden by Missing Permission Codes

#### Backend (mes-common)

- **AOP aspect → Spring MVC interceptor**: `SecurityAspect` (which depended on aspectjweaver) replaced by `SecurityInterceptor` (`HandlerInterceptor`) + `SecurityWebConfig` auto-registration, with identical behavior (`@RequireRole` / `@RequirePermission` at class/method level, 401/403), **zero AspectJ dependency** — fixing the failure of all services to start when the runtime environment lacked `aspectjweaver`
- Removed `spring-boot-starter-aop` / `aspectjweaver` dependencies
- Fixed mes-process / mes-quality `@MapperScan` missing `com.mes.common.mapper` (`SysUserAuthMapper`, which PermissionService depends on, could not be injected)

#### Database (sql/V13)

- Added `V13__sync_permission_codes.sql` (idempotent): fills in 19 missing permission codes in `sys_permission` (`workorder:view/create/edit/delete`, `process:view`, `quality:view`, `device:view`, `report:view`, `role:manage`, `permission:manage`, etc.) and reassigns role permissions for ADMIN/MANAGER/USER/QC/ENGINEER
- Cleaned up one-off fix scripts: deleted `fix_charset.sql` / `fix_charset2.sql` / `fix_password.sql` / `add_alarm_menu.sql` (all content already merged into init.sql / V5 / V6)

#### Frontend (mes-frontend)

- `hasPermission` now allows ADMIN unconditionally, matching backend `PermissionService` semantics — fixing admin menus being filtered out and hidden when `sys_permission` data was incomplete

#### CI (GitHub Actions)

- Added the `smoke` job: after MySQL + Redis are ready, **actually starts** the five services auth/workorder/process/quality/gateway, waits for each to be ready, then verifies the full chain through the gateway: "login → access dashboard with token (200) → blocked without token (401)", preventing "compiles but crashes at runtime" regressions
- `setup-java` upgraded to v5

---

## v1.0.46 (2026-08-13)

### Production Scheduling Board (APS Scheduling) Fully Live

Added the enterprise-grade operation-level production scheduling board `Production Scheduling Board` (/planning-board), delivering the full closed loop of "drag-and-drop scheduling + auto-planning + conflict detection + freeze/release + change audit".

#### Database (sql/V10 + V11)

- **V10 scheduling base tables**: `wo_schedule` (schedule details at operation level, including planned_start/end, status PLANNED/FROZEN/RELEASED, sort_order, operator_id), `wo_schedule_log` (change log with action/action_desc/operator_id/create_time), `mes_shift` (shift table, DAY 08-18 / NIGHT 20-06), `mes_work_calendar` (60-day work calendar)
- **V11 process operations and capacity**: Added the `proc_step` operation table (17 seed operations); `mes_workstation` adds `capacity_per_hour` (hourly capacity) and `is_bottleneck` (bottleneck flag) columns; `work_orders` adds `sort_order` (scheduling order); work orders link to process templates
- V10.1 demo data: backfilled planned times for machining-type work orders and showcases every scheduling status

#### Backend (mes-workorder + mes-common)

- **Entities and Mappers**: `ScheduleItem`/`ScheduleLog`/`Shift`/`WorkCalendarDay`/`ProcStep` entities + 5 mappers
- **APS core service** `PlanningBoardServiceImpl`:
  - Board aggregation: device groups (with load rate/bottleneck flag), unscheduled work order pool, shifts, work calendar, time conflicts, change log
  - `auto-plan` automatic scheduling: sort by priority + due date, split process templates into operations, `pickLowestLoadWs` load balancing, find free slots under work-calendar + shift constraints, and mark bottleneck operations
  - `move` drag adjustment: move a single operation or an entire order, switch across devices, time snapping (30min), `checkConflict` conflict detection (overlapping-interval calculation), `force` force save
  - `freeze/unfreeze/release`: Freeze/unfreeze/release by work order/operation/device scope; frozen and released operations disallow any movement (including force)
  - `undo` undo stack (50 entries in memory, thread-safe), `unassign` returns a schedule to the pool
  - Audit logging: all operations are written to `wo_schedule_log`, using application local time (fixing the MySQL UTC 8-hour offset)
- **Snowflake ID precision fix**: All Long ID fields in scheduling VOs are serialized to strings via `@JsonSerialize(ToStringSerializer)`, fixing the root cause of "schedule detail not found" during drag-and-drop when 19-digit IDs exceed JS Number safe integers
- **Exception handling**: `GlobalExceptionHandler` adds an `IllegalStateException` handler to pass through business conflict/freeze-block messages (400 instead of 500 internal server error)
- `WorkOrderApplication` now also scans `com.mes.common.mapper`

#### Frontend (New PlanningBoardView.vue + Theming)

- **Gantt board**: Device swimlane rows (operation bars grouped by work order), two-level time scale (month + day/hour), default 28-day window, horizontal + vertical scrolling (sticky header/device labels)
- **Zoom controls**: −/+/Reset buttons in the toolbar, daily pixel width adjustable from 42px to 300px
- **Drag interactions**: Drag operation bars to adjust time/across devices (mouse anchor tracking + 30min snapping), resize duration with left/right handles, drag unscheduled cards onto devices, drag ghost indicator (absolutely positioned, following the target row), Esc to cancel; movement <5px counts as a click and does not start a drag
- **Selection and details**: Click an operation bar/lane header to select (any status is selectable, including frozen); right-side detail panel (10+ fields, operations list for the same work order, adjust time/move whole order/release/unassign actions)
- **Context menu**: Adjust time, freeze/unfreeze, release, unassign, device-level freeze
- **Auto-scheduling**: Unscheduled only / reschedule all (rescheduling protects frozen and released work orders from being split), plus an undo button
- **Optimistic updates**: On successful drag, move locally without a full-page refresh; on failure, roll back and show the backend's specific reason (conflict/not found, etc.)
- **Theme compatibility**: Switched entirely to global CSS variables (dark/light adaptive), minimal flat style (no glow), with status colors/gradients/radii consistent with the rest of the app; workstation labels use a three-row layered layout (name + status dot / code + bottleneck + load / thin load bar)
- **Details**: 30s polling (paused while dragging), selection preserved after refresh, `user-select: none` + `dragstart` interception (eliminating the drag copy cursor), API interceptor preserves `response.data` so business layers can read backend messages

#### Other

- Removed the unused `vue-draggable-plus` dependency
- Cleaned up duplicate `.status-tag` style definitions and entrance animations in the process/quality views
- `.gitignore` now ignores local `var/` runtime artifacts

---

## v1.0.45 (2026-08-11)

### Enterprise-Grade Completion of Four Core Business Modules (Work Orders / Process / Quality / Production Reports)

#### Work Order Management (mes-workorder + WorkOrderView.vue)

- **Work order closing loop**: Added `POST /workorder/{id}/close`; orders in any status other than CLOSED/PENDING_QC can be closed, and cannot be reported against after closing
- **Expanded editing capabilities**: `UpdateWorkOrderDTO` adds product name/model, planned quantity, workstation, process template, and planned start/end time fields; business info is editable only in CREATED status
- **Frontend rewrite**: Clicking a card opens the detail dialog (10+ fields including resolved workstation/template names), edit mode, dynamic dropdowns (workstation list + paginated process template query), a Close button, PENDING_QC filter support, report validation (good + defective = reported quantity), and debug logs removed

#### Process Management (mes-process + ProcessView.vue)

- **Operation step management**: Added the `proc_step` table + `ProcessStep` entity/`ProcessStepMapper`; aggregated template detail VO (`TemplateDetailVO` = template + parameters + operations)
- **Template copy**: `POST /template/{id}/copy` copies to a draft copy in one click, cascading parameters and operation steps, with "-副本" ("-copy") automatically appended to the code
- **Parameter/operation CRUD**: Full `GET/POST/PUT/DELETE` endpoints (by template/by parameter ID/by step ID); modifications are forbidden after publishing (PUBLISHED), uniformly enforced by `assertTemplateEditable`
- **Frontend rewrite**: Detail dialog (parameter table + operation step table, editable in draft), parameter validation dialog (enter each parameter's value → pass/fail details), copy button, and status filter (draft/published) queried on mount

#### Quality Management (mes-quality + QualityView.vue)

- **Traceability contract fix**: Rewrote the `forwardTrace` response as `TraceDetailVO` (sn/work order ID/work order number/inspection result/time + `steps[]` operation chain) and added `TraceStepVO` (operation/material batch/device/operator/parameter snapshot/time); fixed traceability always showing empty data because the backend previously returned an array while the frontend rendered it as a single object
- **Failed-inspection closed loop**: Added the PENDING (awaiting inspection) status flow — create a pending record → inspector marks "Pass"/"Fail" (failure reason required; `POST /record/{id}/fail` wired to the frontend)
- **Frontend upgrade**: Card actions are split into "Trace / Pass / Fail / Delete"; the traceability dialog timeline shows the full operation chain (operator/material batch/device/parameter snapshot)

#### Production Reports (mes-dashboard + ReportView.vue)

- **OEE display fix**: Rate columns in `dash_production_stats` store 0-1 decimals and the old implementation output them directly, causing the frontend to show `0.9%`; now uniformly converted to percentages
- **OEE breakdown**: Reports now include Availability A / Performance P / Quality Q daily values and averages; the frontend adds an OEE breakdown card (three-color progress bars) and A/P/Q columns in the detail table
- **Aggregation dimension**: `GET /report/production` adds a `dimension` parameter (day by day / workstation by workstation / workOrder by work order); daily stats automatically fill in dates with no data
- **Trend visualization**: Output/good-product bar chart overlaid with OEE and yield-rate dual lines (dual Y axes + legend)
- **Detail pagination**: Local table pagination (10/20/50); CSV export includes dimension/OEE breakdown columns

### Other Fixes

- **JWT expiry 401**: `GlobalExceptionHandler` adds `ExpiredJwtException`/`JwtException` handling, returning 401 "Login expired" instead of 500 when expired (requires restarting each service to take effect)
- **AI service proxy fix**: `tools.py` sets `trust_env=False`, eliminating 502 errors when accessing localhost backends through a system proxy (Clash)
- **Frontend session race fix**: The router guard `beforeEach` now renders only after `await getUserInfo()`, fixing AI chat history loss when records were written under `default` due to a userId race
- **init.sql completion**: Added the `proc_step` table definition

---

## v1.0.44 (2026-08-10)

### Full AI Production Assistant Agent Capabilities (mes-ai-service + mes-frontend)

- **Task understanding**: Added `task_planner.py` — rule + entity-extraction intent recognition (8 classes: device monitoring/health overview/alarm diagnosis/work orders/knowledge/analysis/inventory/chitchat), automatically extracting entities such as device codes and generating a step-by-step execution plan; strong-signal keywords are prioritized, fixing "how to deal with excessive temperature" being misclassified as device monitoring
- **Orchestration**: `agent_service.py` refactored into a four-stage pipeline (task understanding → plan execution → knowledge augmentation → result delivery); the execution plan is injected into the system context to guide tool calls; non-repeatable tools are deduplicated to prevent the LLM from calling the same tool repeatedly
- **Tool calling**: `tools.py` adds the unified executor `execute_tool` (timeout protection + normalized errors + never propagates exceptions upward); all 15 tools now use fault-tolerant requests (structured errors instead of 500 when the backend is down); added the `get_work_order_detail` work order detail tool; added TOOL_META metadata (category/knowledge-fallback flag)
- **Knowledge augmentation**: `knowledge_base.py` retrieval upgraded — Jaccard → TF-IDF (Chinese bigram weighting + title-hit reranking), with 6 built-in seed documents + custom documents in `knowledge/` merged and deduplicated by id; added `retrieve_context()` context injection, pre-injected for knowledge tasks and automatically used as a knowledge-base fallback when device diagnosis tools fail
- **Multi-turn interaction**: Session focus memory (Redis `agent:focus:{session_id}`, 30-minute TTL), so "what is that device's temperature now" automatically inherits the device code from the previous turn
- **Result delivery**: Added `report_builder.py` — the LLM generates a structured delivery report (summary/key conclusions/data table/remediation suggestions/follow-up questions), with an automatic rule-based fallback when JSON parsing fails (extracting key info from execution steps)
- **API extension**: `/agent/run` responses add `plan` (execution plan), `report` (structured delivery), and `intent`/`intent_label` (intent) fields, backward compatible
- **Frontend upgrade**: AI assistant messages add an "Execution Plan" display (step number/tool/purpose) and a "Delivery Report" card (summary/key conclusions/data table/remediation suggestions)

### Other

- Fixed AI conversation save 500 (`lastrowid` was reset to 0 by PyMySQL after UPDATE; now read immediately after INSERT)

---

## v1.0.43 (2026-08-10)

### Device Simulator Comprehensive Upgrade (mes-device-simulator-wpf)

- **SCADA HMI UI redesign**: Dark industrial console style (deep blue background #0B1120 + Consolas monospace for data), dual-channel status indicators (API/MQTT shown separately), live device list, and four-color parameter sliders (temperature orange/speed cyan/pressure purple/power green)
- **Batch simulation**: One-click batch creation of N devices (`POST /api/dashboard/device/batch`) with multiple devices running dynamically at once; fixed the batch simulation bug where only the first device ran dynamically (HTTP push previously sent only the first device; now pushes each device individually)
- **Scenario presets**: One-click switching among 5 production scenarios (Normal Operation / Full-Load Production / High-Temperature Alarm / Sudden Fault / Maintenance Shutdown), with each scenario driving parameter curves and device status
- **Real-time curves**: Built-in 120-point rolling curve panel plotting temperature/speed in real time (no longer relies on external chart libraries)
- **Frequency control**: Adjustable data push interval (0.5s ~ 5s)
- **Config persistence**: API/MQTT addresses, device parameters, push frequency, and scenario selection are automatically saved to `%APPDATA%/MESDeviceSimulator/config.json` and restored on restart
- **Device list checkbox control**: Each device can be checked to "Participate in simulation"; simulation/push/curves/scenarios apply only to checked devices, automatically degrading to single-device mode when none are checked; after connecting to the API, existing backend devices are loaded into the local list; added a "Clear" button to batch take devices offline
- **Auto-discovery**: Automatically probes API gateway and EMQX addresses on startup (falls back to default localhost if discovery fails)
- **Theme switching**: Light/dark dual themes, light by default; refactored with DynamicResource to fix a series of issues including scrambled colors on theme switch, XamlParseException self-reference crashes, frozen brush read-only exceptions, and white-on-white tooltips; added custom scrollbar styles

### Digital Twin Enhancements (mes-frontend DigitalTwinScene.vue)

- **LOD tiered rendering**: ≤12 devices use detailed models; 13~40 use simplified models (about 10 Meshes); >40 use minimal models (about 4 Meshes, labels hidden) — significantly improving frame rates in large-scale device scenes
- **Dynamic enhancements**: Spindle speed linked to real-time data, device LED breathing lights, and tower light colors following status; tooltip fixes (occlusion/white-on-white)
- **Incremental updates**: Data refresh now uses updateNodes incremental updates instead of rebuilding the whole scene, paired with a temperature trend sparkline panel

### New Dashboard Service Endpoints (mes-dashboard)

- **Device history data**: `GET /api/dashboard/device/{code}/history` queries InfluxDB time-series history
- **Batch device creation**: `POST /api/dashboard/device/batch` registers devices in batch
- **InfluxDB zero-config startup**: Connection parameters (URL/Token/org/bucket) are baked into application.yml defaults with environment-variable overrides; fixed `LocalDateTime` serialization (injecting Spring ObjectMapper) and Flux query pivot errors (switched to row-based queries)

### Other Fixes

- **WPF cross-thread fix**: Simulator UI updates now go through the Dispatcher, eliminating random crashes
- **Repository cleanup**: Removed 310MB+ of build artifacts (Maven target / .NET bin,obj / frontend dist / Python __pycache__), 10MB of runtime logs, leftover root-level aedes node_modules and Python .venv (all covered by .gitignore; the git repository itself has zero redundancy)

---

## v1.0.42 (2026-08-10)

### Device Data Pipeline Completion (MQTT → Kafka → Dashboard End-to-End)

- **docker-compose adds EMQX**: Infrastructure previously lacked an MQTT Broker (present in the README architecture diagram but not in compose), so the MQTT device ingestion path could not run locally — added the `emqx/emqx:5.8.3` service (ports 1883 + 18083 dashboard, default admin/public, 256M memory limit)
- **WPF simulator dual-channel publishing**: Added MQTT server configuration input (default localhost:1883); connects to EMQX alongside the API; simulated data is pushed every 2 seconds via both HTTP (`POST /api/dashboard/device/simulate`) + MQTT (topic `mes/device/{deviceCode}/data`, using the gateway protocol structure); MQTT connection failure does not block and degrades to HTTP only
- **Kafka data consumer field parsing fix**: `KafkaDeviceDataConsumer` previously read only the nested `params` structure, while the .NET gateway forwards the nested `data` structure (`{deviceId, timestamp, dataType, data:{temperature, speed}}`), causing all telemetry data to be dropped and device status to never update — now compatible with three structures: nested `data`/`params` + flat, falling back to `deviceCode` when `deviceId` is missing
- **Kafka alarm consumer added**: `mes-alarm-event` previously had no consumer (a dead-letter topic), so all device status changes forwarded by the gateway were lost — added `KafkaAlarmEventConsumer`, which writes ALARM status to `dash_alarm_event` and syncs `dash_device_status`; supports multiple time formats (epoch/ISO/DateTime)
- **init.sql adds alarm table**: `dash_alarm_event` previously existed only in the V5 migration script, so after a fresh install (CI only runs init.sql) the `/alarm` API reported the table missing — added to init.sql and verified against a real MySQL full run

### Documentation and Configuration

- **docker-daemon.json**: Removed 4 defunct Chinese registry mirrors (USTC closed in 2024; 163/Baidu/docker-cn closed earlier), restoring direct Docker Hub access and fixing image pull failures
- **README comprehensive upgrade**: Hero section (centered title + tagline + badges + skillicons tech logos), table-of-contents navigation, core metric stat cards, tabular features, grouped UI preview layout, one-click start front and center, docs directory table, and a Star call-to-action footer — all emoji removed
- **Architecture diagrams upgraded to Mermaid**: Replaced ASCII diagrams with a README overall architecture diagram (6 layers + layered colors + completed dashboard/AI service and messaging pipeline) and a DATABASE table-relationship diagram (erDiagram)
- **README screenshots restored**: Moved three project screenshots into the repository at `docs/screenshots/` and referenced them by relative path (the original user-attachments external links returned 404)
- **Open-source standard files**: Added CONTRIBUTING.md / CODE_OF_CONDUCT.md / SECURITY.md / Issue templates / PR template; fixed the CI branch (main→master) + added database initialization verification steps; added 10 topics to the repository; published the first Release v1.0.41

---

## v1.0.41 (2026-08-08)

### Build and Runtime Fixes (mes-frontend)

- **System Settings page Vite build failure**: `saveSettings` was declared twice in `SettingsView.vue` (one for theme-switch save + one for the save-button submit, accidentally duplicated during UI consolidation); `vue-tsc` type checking did not report an error, but `vite build` failed at compile time — removed the redundant declaration (keeping theme-switch auto-save)
- **Role Management page blank at runtime**: `RoleView.vue` used `reactive` but its import only included `ref/computed/onMounted`, causing a runtime `ReferenceError` in setup and a blank page (same root cause as the v1.0.40 BOM page, both missed by `vue-tsc` global type declarations) — completed the import

### Security Fixes (mes-auth / sql)

- **Plaintext passwords leaked in logs**: The `AuthService` login failure log was `"密码验证失败 - 输入: {}, 存储: {}"`, writing the user's plaintext password and stored password (plaintext or BCrypt) directly to logs — now logs only the username
- **init.sql fake BCrypt hash**: Seed user password hashes were invalid concatenated values; testing showed `admin123` failed BCrypt verification, making fresh installs unable to log in — replaced with a real generated `$2a$10$` hash and verified it matches
- **Plaintext password storage fallback**: The `V9__schema_fix.sql` seed user INSERT, the step-8 full UPDATE, and `fix_password.sql` all stored plaintext `admin123` (relying on the login logic's plaintext fallback branch) — now uniformly BCrypt hashes, eliminating plaintext storage; the AuthService plaintext fallback branch is retained for compatibility with existing databases

---

## v1.0.40 (2026-08-02)

### Frontend UI System-Wide Unified Optimization

#### Theme Alignment Across 5 Pages (Roles / Menus / Permissions / Settings / Profile)

- **Role Management (RoleView)**: Full rewrite — 3 stat cards (total/enabled/disabled, click to filter) + skeleton loading + card grid (five-color icons for admin/manager/user/qc/engineer) + fixed permission-tree dialog save (half-checked parent nodes now use `getCheckedKeys()+getHalfCheckedKeys()` so they are no longer lost)
- **Menu Management (MenuView)**: Full rewrite — tree table + menu icon rendering + cell-code + edit dialog with parent selection
- **Permission Management (PermissionView)**: Full rewrite — tree table + type tags (three-color pills for MENU/BUTTON/API) + edit dialog with permission type dropdown
- **System Settings (SettingsView)**: Header aligned to the theme + added a Save button (previously only theme switching triggered persistence; other toggles were never saved) + `v-loading` loading state
- **Profile (ProfileView)**: Header aligned to the theme + fixed the dead button (Edit → wired to the `updateProfile` API + edit dialog) + completed the missing `User` icon import

#### Previous Batch (Production Lines / Workstations / Materials / BOM)

- **Production lines/workstations**: Stat cards + filter-bar + skeleton + themed tables
- **Material Management**: filter-bar + skeleton + empty-state copy
- **BOM Management**: filter-bar + skeleton + empty-state copy + material dropdown selection for BOM line items + scrap_rate precision fix
- **BOM blank page bug fix**: Missing `computed` import caused a runtime `ReferenceError` in setup and a blank page; root cause was `vue-tsc` global type declarations missing the check — established a headless Chrome CDP all-route runtime verification workflow

### Database Schema Completion

- **`sys_user` adds 8 missing columns**: nickname, avatar, employee_no, department, position, manager_id, hire_date, role_id (previously only a single admin user existed and the missing columns caused `/auth/info` to return 5004)
- **`sys_permission` adds the `icon` column**
- **`sys_role_permission` adds the `sort` column**
- **`sys_user.uk_username` fix**: Changed to a `(username, deleted)` composite unique key, eliminating conflicts when re-creating a same-name user after soft deletion
- **Added seed users**: 4 users zhangsan/lisi/wangwu/zhaoliu, all with password `admin123`
- **`init.sql` completion**: All table definitions updated to the full standardized schema (including deleted_time/deleted_by/version/role_id/sort/icon/uk fixes)
- **V9 migration script**: Added `V9__schema_fix.sql`, using stored procedures for idempotent ALTERs (safe to run repeatedly)

---

## v1.0.39 (2026-08-02)

### Enterprise-Grade Redis Integration (Auth Security / Distributed Sequence Numbers / AI Cache / Device Online)

#### AI Service Redis Cache + Rate Limiting (mes-ai-service)

- **Unified wrapper**: Added `redis_store.py` (1s connection timeout, `decode_responses`, all operations with fallback); when Redis is unavailable, automatically falls back to MySQL/direct connections without affecting business logic
- **Analysis history cache**: ZSET caches the latest 50 entries (key `analysis:recent:{user}:{device}`, TTL 300s); saves/deletes dual-write to keep them in sync; listing reads cache first and falls back to MySQL when empty or on error so new entries are not masked
- **LLM result cache**: Content-addressed (first 32 characters of the hash of message + context + history + model), reused directly on hit; successful results cached for 1 hour
- **LLM rate limiting**: Sliding window INCR+TTL 60s; over-limit returns "Service busy" (configurable `rate_limit`, default 60 requests/minute)

#### Authentication Security Enhancements (mes-auth)

- **Token blacklist**: After logout/password change, the token's SHA-256 is written to `auth:blacklist:{hash}` with TTL=remaining validity; `JwtAuthFilter` returns 401 on a hit during verification (added `POST /auth/logout`)
- **Login failure lockout**: 5 consecutive failures lock the account for 15 minutes (`auth:fail:{username}`, INCR+TTL); while locked, even the correct password is rejected; resets automatically on successful login
- **Fallback principle**: When Redis is unavailable, skip blacklist/lockout checks (without blocking login) and leave the original flow unaffected; `JwtUtils` adds `getRemainingMillis`

#### Distributed Work Order Number Generation (mes-workorder)

- **Concurrent unique sequence**: `wo:seq` Redis INCR generates the `WO+yyyyMMddHHmmss+4位序号` pattern (WO + timestamp + 4-digit sequence), replacing the millisecond timestamp (concurrent creations within the same millisecond collided); falls back to timestamps when Redis is unavailable
- **Atomic work reporting**: `completed_quantity` now increments atomically in SQL (`+=`), fixing the read-modify-write race under concurrent reports, and re-reads the latest progress to decide whether to transition to pending QC

#### Device Online Heartbeat in Redis (mes-device-gateway)

- **Heartbeat writes**: On every device data/status message, writes `device:online:{deviceId}` (value contains time+status, TTL 90s); Redis connection failures degrade automatically without affecting the gateway's main flow
- **Configuration**: `RedisServer/RedisPort/RedisPassword/DeviceHeartbeatTtlSeconds` (appsettings + environment variables); added the `StackExchange.Redis` dependency

#### Infrastructure

- **docker-compose**: Redis memory 128M → 256M, adding `--maxmemory 256mb --maxmemory-policy allkeys-lru --appendonly yes` (evict least-recently-used entries when full, preventing OOM write rejections)
- **Error codes**: Added `USER_LOCKED(5005)`

> **Note**: The missing sys_user column issue discovered by this release's smoke tests was fixed in v1.0.40 via the V9 migration; see above.

---

## v1.0.38 (2026-08-02)

### Enterprise-Grade Device Analytics Upgrade (SPC / Energy Optimization / Analysis History)

#### AI Analysis History MySQL Persistence

- **Data table**: Added `ai_analysis_history` (V8 migration), isolated by `user_id` + `device_code`
- **Backend**: `conversation_store.py` adds `save_analysis` / `list_analyses` / `delete_analysis`; Agent routes add `POST/GET /api/v1/agent/analysis` + `DELETE /api/v1/agent/analysis/{id}` (validates user_id to prevent unauthorized access)
- **Frontend**: Device page automatically loads history on mount/panel open; history records support **deletion** (hover button, three-tier sync across MySQL + localStorage + memory)
- **Per-device isolation**: Each device shows only its own history (backend `device_code` filtering + frontend `filteredHistory` as double protection)
- **Storage fallback**: Automatically falls back to localStorage when MySQL is unavailable, surviving refresh

#### Energy Optimization — Enterprise-Grade Implementation

- **Real data integration**: Reads real telemetry (temperature/speed/status/device type) from `dash_device_status`, falling back to request parameters only if not found
- **Four-dimensional optimization strategy**: Parameter tuning (grid search under process constraints) + peak shaving/valley filling (time-of-use rates: peak 1.15 / flat 0.73 / valley 0.38 CNY) + standby management (auto power-off) + preventive maintenance
- **Financial estimates**: Monthly electricity/cost savings, annualized savings, CO₂ reduction (0.581kg/kWh), and investment payback period
- **Implementation roadmap**: P1 quick wins (1-2 weeks) → P2 systematic optimization (1-3 months) → P3 continuous improvement (3-6 months), including acceptance KPIs
- **Frontend dashboard**: Four-quadrant KPI grid, strategy composition bar chart, parameter comparison table, peak/flat/valley tariff card, roadmap timeline, and risk notes

#### SPC Statistical Analysis — Enterprise-Grade Implementation

- **Real specification limits**: Reads process parameter LSL/USL/target values from `proc_parameter`, estimating from a 6σ window when absent
- **Complete 8 Western Electric rules** (ISO 8258): beyond limits/9 consecutive points on the same side/6-point trend/14-point alternation/2σ warning/1σ bias/stratification too stable/mixed shifts
- **Full process capability**: CP/CPK + PP/PPK (long-term) + Cpm (target) + CPK 90% confidence interval + capability grade
- **Normality test**: Jarque-Bera (skewness/kurtosis) and control chart type recommendation (I-MR / Xbar-R)
- **5M1E recommendations**: Generated grouped by hit rule type (machine/material/method/environment/measurement), including monitoring sampling plans
- **Frontend visualization**: SVG control chart (six reference lines + out-of-limit points in red), histogram, rule detection grid, and hit details

#### Digital Twin AI Integration

- **Added 4 Agent tools**: `get_device_digital_twin` / `get_all_device_health` / `get_device_alarms` / `get_device_trend`
- **Device page URL parameter**: `?device=DEV-001` automatically selects the device and switches to the 3D view
- **AI message linking**: `DEV-XXX` in replies is automatically turned into a 3D view link
- **Analysis panel redesign**: History + per-type panels (SPC/energy/capacity/AI suggestions) + dedicated history + device card

#### Interactions and Fixes

- **Device list entry points**: Device cards/detail dialog add quick buttons for SPC Analysis, Energy Optimization, and AI Suggestions
- **3D title fix**: After clicking "Energy Optimization" and similar buttons, the panel title follows the entry type (previously it always showed "AI Suggestions")
- **AI suggestion typography**: Styled all Markdown elements (headings/tables/lists/code blocks/quotes/links)
- **Temperature precision**: Simulator rounds values before sending + frontend displays uniformly to 1 decimal place (`87.44609665427511` → `87.4`)

---

## v1.0.37 (2026-07-28)

### AI Production Assistant — Offline Notice + Python 3.12 Compatibility + UI Upgrade

#### AI Service Offline Notice

- **Auto detection**: Pings `/ai/api/v1/agent/tools` on component mount to check AI service status
- **Banner notice**: When the AI service is offline, a red banner appears at the top of the chat area with a startup command and a retry button
- **Automatic recovery**: After a message is sent successfully, the status switches back to online and the banner disappears (with a transition animation)
- **Replaces silent failures**: No longer fails silently; users can see service status at a glance

#### Python 3.12 Compatibility

- `numpy` version constraint relaxed from `==1.26.4` to `>=1.26,<3.0` (Python 3.12 removed `np.long`)
- `scikit-learn` version constraint relaxed from `==1.5.2` to `>=1.5`
- Added the `pymysql>=1.1.0` dependency for MySQL connections

#### Full UI Upgrade

- **Unified icon library**: Replaced all inline SVGs with Element Plus icon components (`MagicStick`, `Delete`, `Close`, `ArrowRight`, `CircleCheck`, `CircleClose`, `User`)
- **Welcome cards**: Welcome messages render as 4-color icon cards (Monitor / Warning / Document / Notebook), replacing Markdown bullets
- **Sidebar capability cards**: Replaced emoji with Element Plus icons (`Monitor`, `Warning`, `Document`, `Notebook`, `TrendCharts`, `Setting`)
- **Two-column page layout**: In page mode, the left side shows the Agent introduction + capabilities + chat history list, and the right side is the conversation area

---

## v1.0.36 (2026-07-28)

### AI Production Assistant — Conversation History + MySQL Persistence

#### Conversation History Feature

- **MySQL persistence**: Migrated conversation records from SQLite to MySQL `mes_db`, adding two InnoDB tables `ai_chat_conversations` + `ai_chat_messages`
- **User association**: Conversations are isolated by `user_id`, obtaining the logged-in username via Pinia `useUserStore`; each user sees only their own conversations
- **History management**: The sidebar shows the conversation list (title/time/delete) and supports creating, switching, and deleting conversations
- **Auto title**: The first user message automatically has its first 30 characters taken as the conversation title
- **Soft delete**: Conversations use `deleted=1` soft deletion, so data is recoverable

#### Frontend-Backend Integration

| Layer | Changes |
|---|---|
| Python Backend | `conversation_store.py` switched to PyMySQL direct MySQL connections; API endpoints add the `user_id` query parameter |
| Vue Frontend | Added `stores/aiChat.ts` Pinia store; `AiAssistant.vue` fully switched to store-managed messages |
| Database | Added the `V7__ai_chat_history.sql` migration file; `init.sql` creates the tables in sync |

#### Enterprise Architecture

```
mes-frontend → Pinia AiChatStore → Python mes-ai-service → PyMySQL → MySQL mes_db
                                              ↕
                                   mes-ai-service exclusively owns ai_chat_* tables
                                   Java microservices each own their business tables
                                   Each service owns its data — standard microservice pattern
```

---

## v1.0.35 (2026-07-28)

### AI Agent Production Assistant

#### Agent Architecture

Industrial Agent based on GLM-4 function calling, supporting natural language → tool calls → closed-loop task execution.

```
User input → Intent understanding → Tool calls → Result processing → Multi-step reasoning → Final response
                          ↓
                    MES REST API (devices/work orders/inventory)
                          ↓
                    RAG knowledge base (equipment manuals/quality standards)
```

#### Backend Agent Service

- **Tool definition layer** (`src/services/tools.py`): 10 MES tools, including
  - `list_devices` / `get_device_detail` — device status queries
  - `list_work_orders` / `create_work_order` — work order management
  - `list_production_lines` / `list_workstations` — production lines/workstations
  - `list_boms` / `list_materials` / `get_inventory` — BOM/materials/inventory
  - `query_device_docs` — knowledge base document retrieval
- **Agent orchestration** (`src/services/agent_service.py`): based on GLM-4 function calling, supports up to 8 steps of iterative reasoning
- **RAG knowledge base** (`src/services/knowledge_base.py`): lightweight keyword retrieval, with 6 built-in preset documents (CNC operation manual, temperature anomaly handling, quality inspection standards, SPC standards, work order specifications, maintenance plan)
- **Agent API** (`src/router/agent.py`): `POST /api/v1/agent/run` + knowledge base search + tool list query

#### Frontend AI Assistant

- **AiAssistant component**: triggered by floating button, conversation bubbles, supports Markdown rendering
- **Execution step visualization**: parameters and results of each tool call can be collapsed/expanded
- **Quick commands**: one-click send for device status, device diagnostics, create work order, look up manual

---

## v1.0.34 (2026-07-28)

### Enterprise Standardization Refactoring

#### Backend Architecture Layering Standardization

- **Added Service layer**: created dedicated Service interfaces and implementations for ProductionLine and Workstation
  - `ProductionLineService` / `ProductionLineServiceImpl`
  - `WorkstationService` / `WorkstationServiceImpl`
- **Eliminated direct Mapper calls from Controllers**: `BaseDataController` now injects Services instead of Mappers
- **Unified CRUD pattern**: all modules follow Controller → Service (interface) → ServiceImpl → Mapper layering

#### Unified Fix for Logical Delete

- **Removed global `logic-delete-field`**: cleaned from all 4 modules' `application.yml`
  - `mes-dashboard` / `mes-auth` / `mes-workorder` / `mes-quality`
- **Unified physical delete**: `deleteById()` executes `DELETE` instead of `UPDATE SET deleted=1`
- **All create methods uniformly call `setDeleted(0)`**: ProductionLine / Workstation / Material / BOM
- **All list methods uniformly filter `.eq(Deleted, 0)`**: avoid returning deleted data
- Fixed unique constraint conflicts caused by logical delete (create → delete → recreate raised DuplicateKey)

#### DTO and Entity Normalization

- Added `@TableField(exist = false)` to `BaseEntity.deletedTime` / `deletedBy`, eliminating MyBatis mapping exceptions
- Added BOM code auto-generation fallback in `BomServiceImpl.createBom()` (`BOM-YYYYMMDD-XXXX` format)

### 3D Digital Twin Device Monitoring

#### Frontend Engineering

- **3D scene component**: added `DigitalTwinScene.vue` based on Three.js
  - Vertical machining center CNC model (enclosed cabinet, sliding door window, control panel, stack light, tool magazine)
  - Dynamic factory environment (floor/safety lines/columns/trusses/walls adaptively scaled to device count)
  - Real-time effects: spindle rotation, conveyor material flow, LED breathing lights, fault pulse rings
  - Multi-point raycast click detection (±6px tolerance) improves interaction
  - Multi-view preset switching (perspective/top/front views)
- **Enterprise control room layout**: three-column design (KPI capsules + 3D scene + HUD panels)
- **BOM management page**: added `BomView.vue` bill of materials page

#### Architecture Optimization

- **ESLint + Prettier**: added `.eslintrc.cjs`, lint/format scripts
- **Code splitting**: Vite manualChunks configuration, index chunk reduced from 1810kB to 52kB
- **WebSocket**: millisecond-level device data push, real-time mapping to 3D scene
- **JWT authentication**: AuthController refactored to obtain token via HttpServletRequest
- **JwtAuthFilter**: added authentication filter

---

## v1.0.33 (2026-07-27)

### New Features

#### Digital Twin Device Monitoring

- **3D digital twin scene**: factory workshop 3D visualization built with Three.js
  - Vertical machining center CNC model (enclosed cabinet, sliding door window, control panel, stack light, tool magazine)
  - Dynamic factory environment (floor/safety lines/columns/trusses/walls adaptively scaled to device count)
  - Real-time effects: spindle rotation, conveyor material flow, LED breathing lights, fault pulse rings
  - Multi-point raycast click detection (±6px tolerance) improves interaction
  - Multi-view preset switching (perspective/top/front views)
- **Enterprise control room layout**: three-column design
  - Top KPI capsule status bar (total devices/running/idle/fault)
  - Full-screen main 3D scene
  - HUD overlay panels: alert list (top right), performance trend chart (bottom left), device details (bottom right)
  - View switching: 3D twin / list card dual mode
- **Device info panel**: temperature color highlighting (green<55°C<orange<70°C<red), six metrics + utilization progress bars, AI prediction/SPC/energy quick buttons

#### Frontend Engineering

- **ESLint + Prettier**: added `.eslintrc.cjs`, lint/format scripts
- **Code splitting**: Vite manualChunks configuration (vendor-vue/vendor-ui/vendor-chart/vendor-three), index chunk reduced from 1810kB to 52kB
- **Menu optimization**: all expanded by default (`:default-openeds`)

### Fixes

- **Port conflict fix**: AI service 8086→8087, eliminating port conflict with InfluxDB
- **Missing ONNX model**: added fallback logic for output prediction, no longer crashes when model is missing
- **JWT secret**: removed hardcoded default, relies only on environment variable `JWT_SECRET`
- **MQTTnet version**: 4.3.6.992→4.3.6.1152, eliminating NuGet warnings
- **docker-compose profile**: mes-process `dev`→`docker`, consistent with other services
- **3D view pagination**: list pagination shown only in list mode
- **Camera auto-rotation**: disabled by default in 3D scene
- **Device name field**: DigitalTwinScene fixed dataLabel field mapping (`deviceName`→fallback to `name`)
- **Button clicks**: alert/details/chart panels no longer overlap, placed in left/right zones
- **Missing closing tag**: fixed missing `</div>` in `dt-scene-wrap`
- **HUD theme**: all panels use CSS variables, compatible with light/dark theme switching
- **List cards**: reduced min-width (280→220px), increased pageSize (12→50), more devices displayed per page

### Optimization

- **CNC model redesign**: upgraded from simple blocks to realistic vertical machining center (cabinet/sliding door/internal worktable+spindle/control panel/stack light/tool magazine/chip removal drawer)
- **Ceiling trusses**: changed to translucent thin lines (opacity 0.25), no longer obfuscating devices
- **Dynamic safety lines**: automatically scale with device grid count
- **Raycaster optimization**: collision detection only on deviceNodes, excluding factory element interference

---

## v1.0.32 (2026-07-27)

### New Features

#### BOM + Material Management

- **Database**: added 5 tables (material/bom/bom_item/inventory/inventory_transaction)
- **Backend**: 5 Mappers + BomService + BomServiceImpl + 3 Controllers (Material/Bom/Inventory)
  - Material CRUD + search filtering
  - BOM CRUD + nested detail management + material existence validation + circular reference detection
  - Inventory query + inventory adjustment + transaction record traceability
- **Frontend**: MaterialView.vue material list/create/edit/delete
- **Routing**: /material, /bom added to routes and menu

### Frontend Optimization

- Removed animationDelay from all views (eliminated page stutter)
- Deleted 3 dead components (PageHeader/DataTable/SearchBar)
- CSS deduplication of 269 lines, created useChartTheme composable
- Unified padding across 8 views, fixed 16 hardcoded colors
- Material management list: minimalist enterprise style, adaptive column widths, inventory alerts, unitLabel Chinese/English mapping

---

## v1.0.31 (2026-07-27)

### Fixes

- **Invisible frontend cards**: `.template-card`/`.order-card`/`.stat-item`/`.device-card` in 3 views used `animation: fadeInUp` but `@keyframes fadeInUp` was undefined, and `animation-fill-mode: forwards` caused permanent `opacity: 0`
- **Page stutter**: removed `animationDelay` inline styles from all views (each card animating sequentially caused stutter)
- **Vite proxy 404**: `/process` proxy `rewrite` incorrectly stripped `/process` prefix causing 404
- **Element Plus dark theme**: imported `dark/css-vars.css` so ElTable/ElDialog and other components support theme switching
- **Swallowed data loading errors**: added `?.` optional chaining to `res.data.records` to prevent TypeError from being swallowed by `catch`

### Optimization

- Deleted 3 dead components (PageHeader/DataTable/SearchBar)
- CSS deduplication of 269 lines (removed duplicate page-header from 7 views; merged stats-grid into global; status-tag unified to CSS variables)
- Created `useChartTheme` composable, 3 views reuse chart colors
- Unified padding across 8 views to MainLayout.el-main's 24px
- Fixed 16 hardcoded colors, switched to CSS variables
- Table status tags switched to variables like `var(--success-light)` instead of hardcoded `rgba()`

---

## v1.0.30 (2026-07-27)

### Changes

- Removed `start-all.bat` and `clean.bat`, switched to `Makefile` (cross-platform compatible)
- Start command: `start-all.bat` → `make all`

---

## v1.0.29 (2026-07-27)

### Documentation Updates

- Updated README.md, DEVELOPMENT.md, DATABASE.md, DOC_DB_VERSION.md to latest project state
- Removed non-existent DESIGN.md references
- Updated database migration records to V5

---

## v1.0.28 (2026-07-27)

### Architecture Adjustments

- **Docker runs infrastructure only**: MySQL, Redis, Kafka, Zookeeper, Nacos use Docker; Java services run on host via `java -jar`
- **Gateway officially enabled**: routes `/api/**` (StripPrefix=1) and `/api/ai/**` (StripPrefix=2) both effective
- **Frontend Vite proxy**: `/ai` → `localhost:8086` (rewrite strips `/ai`); `/api` → `localhost:9090`; added `/dashboard` → `localhost:8085`
- **AI service port conflict**: port 8086 conflicts with InfluxDB, need `docker stop mes-influxdb` before starting
- **SciPy pinned to 1.14.1**: for compatibility with NumPy 1.26.4

### Bug Fixes

#### Batch 1 (commit 484d352)

- **Dockerfile COPY paths**: all Dockerfiles corrected to proper context paths
- **docker-compose.yml**: added Zookeeper, Kafka, Nacos, InfluxDB; set memory limits (mysql: 512M, kafka: 512M, redis: 128M, zk: 128M)
- **WebSocket URL**: frontend switched to `import.meta.env.VITE_WS_URL` environment variable
- **Vite `/ai` proxy**: fixed rewrite stripping prefix
- **Dashboard `@RequestMapping`**: changed from `/api/dashboard` to `/dashboard` to match Gateway StripPrefix=1
- **Gateway routes**: added `/ai/**` route, created `application-docker.yml`
- **nginx proxy**: fixed `api` request proxying to Gateway :9090
- **userStore import path**: fixed import error in `permission.ts`
- **`env.d.ts` removal**: replaced with `src/vite-env.d.ts`
- **`request.ts` removal**: dead code replaced by `src/api/index.ts`
- **`package-lock.json` tracking**: `.gitignore` updated to keep under version control
- **SQL migration naming**: renamed `V5__fix_unique_constraint.sql` to `V5_5__fix_unique_constraint.sql`

#### Batch 2 (commit 4a70d94)

- **`docker-compose.dev.yml`**: added `mes-auth` service (previously missing)
- **Network connectivity**: all infrastructure services in `docker-compose.yml` joined `mes-network`; Kafka added `depends_on: zookeeper`
- **ProcessController path**: `@RequestMapping("/template")` → `/process/template`, matching Gateway StripPrefix=1
- **auth mapper-locations**: fixed indentation, merged two `classpath` paths under the same key
- **Gateway AI route**: path from `/ai/**` → `/api/ai/**`, StripPrefix 0 → 2, correctly forwards to AI service `/api/v1/…`
- **AI route dual config**: also added to `application-docker.yml`
- **Frontend AI_BASE_URL**: default changed from `/ai` to `/api/ai`
- **nginx proxy**: `/api/ai/…` goes through `/api` rule→Gateway→AI service, production chain complete
- **Vite `/dashboard` proxy**: added rule to fix 404 for `dashboard.ts` API calls
- **Removed duplicate `getDeviceStatus`**: duplicate function in `services.ts` deleted
- **start-all.bat**: AI service working directory `mes-ai-service\src` → `mes-ai-service`; added Gateway start/stop/status; paths changed to `%~dp0`
- **Security**: removed real API key from `mes-ai-service/.env.local`
- **Stack trace leakage**: removed `include-stacktrace: always` and `include-exception: true` from 5 services' `application.yml`
- **`wsConnected` lifecycle**: set `wsConnected = true` on WebSocket `onopen`
- **protobuf dependency**: added to `requirements.txt`
- **AI model file**: removed unused `import os`
- **GlobalExceptionHandler**: removed duplicate `HttpServletRequest` import
- **DashboardServiceImpl**: fixed outdated comment
- **docker-compose-minimal.yml**: removed deprecated `version: '3.8'`

### Known Issues

- **Docker proxy blocks image pulls**: mirror accelerators configured in daemon.json as temporary workaround. `openjdk:17-jdk-slim` and `seataio/seata-server` cannot be pulled via Docker.

---

## v1.0.27 (2026-05-05)

### New Features

#### 1. Production Line Management

- Added ProductionLine entity class (mes-common/entity/ProductionLine.java)
- Added ProductionLineMapper interface (mes-common/mapper/ProductionLineMapper.java)
- Added production line management frontend page (mes-frontend/src/views/production/ProductionLineView.vue)
- Added /api/dashboard/production-line REST API

#### 2. Workstation Management

- Added Workstation entity class (mes-common/entity/Workstation.java)
- Added WorkstationMapper interface (mes-common/mapper/WorkstationMapper.java)
- Added workstation management frontend page (mes-frontend/src/views/workstation/WorkstationView.vue)
- Added /api/dashboard/workstation REST API

#### 3. Base Data Controller

- Added BaseDataController (mes-dashboard/controller/BaseDataController.java)
- Fixed @MapperScan configuration, added com.mes.common.mapper scanning

#### 4. Permission Management Enhancements

- Backend RoleController added "production line management" and "workstation management" permission initialization
- Frontend permission.ts added corresponding menu configuration
- Frontend MainLayout.vue fallback menu added production line management and workstation management

### Bug Fixes

- Fixed frontend form initialization issue, added default values to prevent undefined issues
- Fixed DashboardApplication @MapperScan only scanning dashboard.mapper

---

## v1.0.26 (2026-05-04)

### New Features

#### 1. MES AI Prediction Enhancements

Implemented the following features per the MES AI feature development prompt:

##### File 1: schemas/prediction.py
- QualityPredictionRequest - quality prediction request model
- QualityPredictionResponse - quality prediction response model
- BatchPredictionRequest - batch prediction request model
- BatchPredictionResponse - batch prediction response model
- ModelInfoResponse - model info response
- DeviceFaultPredictionRequest - device fault prediction request
- DeviceFaultPredictionResponse - device fault prediction response
- ProcessParamRecommendationRequest - process parameter recommendation request
- ProcessParamRecommendationResponse - process parameter recommendation response
- AnomalyDetectionRequest - anomaly detection request
- AnomalyDetectionResponse - anomaly detection response

##### File 2: services/quality_predictor.py
- Feature engineering: numeric normalization, encoding, feature combinations
- Model loading: load ONNX or Pickle models
- Inference: returns prediction results and confidence
- Error handling: graceful degradation and caching

##### File 3: router/prediction.py
- POST /api/v1/predict/quality - quality prediction
- POST /api/v1/predict/batch - batch prediction
- GET /api/v1/predict/model/info - model info
- POST /api/v1/predict/device/fault - device fault prediction
- POST /api/v1/predict/process/recommend - process parameter recommendation
- POST /api/v1/predict/anomaly - anomaly detection

##### File 4: models/train.py
- Data loading: supports CSV and synthetic data
- Feature engineering: feature combinations, normalization
- LightGBM training: binary classification model
- Model saving: PKL and ONNX formats

##### File 5: tests/test_prediction.py
- All 18 test cases passed
- Request/response model tests
- Endpoint tests
- Inference accuracy tests

### File Updates

1. mes-ai-service/README.md - updated API documentation
2. mes-ai-service/requirements.txt - added pytest, joblib, onnx dependencies
3. mes-ai-service/Dockerfile - added models and tests directories

### Issue Fixes

#### 1. Logical Delete Fix
- Disabled @TableLogic, switched to physical delete
- Fixed issue where data with the same code could not be created after deletion
- Removed redundant documentation

#### 2. Menu and Permission Management
- Added MenuView.vue menu management page
- Added PermissionView.vue permission management page
- Added PermissionController.java permission management API
- Enhanced MenuController.java CRUD endpoints

#### 3. Database Encoding Fix
- Fixed JDBC connection character encoding to UTF-8
- Fixed database Chinese garbled text issue

#### 4. Kafka Integration
- Added Kafka Docker container to docker-compose.yml
- Restored mes-dashboard Kafka configuration
- Implemented device data Kafka consumption

---

## v1.0.25 (2026-05-02)

### New Features

#### 1. WPF Device Simulator
- Created WPF desktop app to replace old Node.js simulator
- Supports device create/update/delete operations
- Supports real-time data simulation push
- Supports light/dark theme switching
- Modern UI design

#### 2. Device Management API
- POST /api/dashboard/device - create device
- PUT /api/dashboard/device - update device
- DELETE /api/dashboard/device/{deviceCode} - delete device
- DELETE /api/dashboard/devices/all - clear all devices

#### 3. Frontend Optimization
- Device list auto-refreshes every 5 seconds
- Search supports device ID and name
- Runtime accurately calculated from last heartbeat
- Fixed device data display

#### 4. Code Cleanup
- Deleted old mes-device-simulator (Node.js version)
- Unified on WPF device simulator

---

## v1.0.24 (2026-04-13)

### New Features

#### 1. Permission Management System
- Created role management module (RoleController.java)
- Created menu management module (MenuController.java)
- Created user management module (UserController.java)
- Created permission management frontend pages (RoleView.vue, UserView.vue)

#### 2. Database Table Structure
- sys_role - role table
- sys_permission - permission table
- sys_menu - menu table
- sys_role_permission - role-permission association table
- Added V4 migration script (V4__permission_enhance.sql)

#### 3. Frontend Permission Control
- Created permission store (permission.ts)
- Created permission directive (v-permission)
- Dynamic menu loading
- Role management CRUD

#### 4. Login Authentication Fixes
- Fixed BCrypt password verification issue
- Supports dual-mode verification for plaintext passwords and BCrypt

### File Updates

1. Backend (mes-auth)
   - AuthApplication.java - added Mapper scanning
   - RoleController.java - role CRUD + permission assignment
   - MenuController.java - menu query
   - UserController.java - user management
   - AuthService.java - password verification fix
   - application.yml - added mapper scanning configuration

2. Common module (mes-common)
   - Role.java - added sort field
   - Menu.java - added children field
   - Permission.java - added children field
   - RolePermission.java - new entity
   - RoleMapper.java - added
   - PermissionMapper.java - added
   - MenuMapper.java - added
   - RolePermissionMapper.java - added

3. Frontend (mes-frontend)
   - router/index.ts - added role route
   - main.ts - added permission directive
   - vite.config.ts - added auth proxy
   - stores/permission.ts - permission store
   - views/role/RoleView.vue - role management page
   - views/user/UserView.vue - user management page
   - views/layout/MainLayout.vue - dynamic menu
   - directives/permission.ts - permission directive

4. SQL scripts
   - sql/init.sql - updated user password
   - sql/V4__permission_enhance.sql - permission enhancement migration
   - sql/fix_password.sql - password fix script

---

## v1.0.23 (2026-04-08)

### New Features

#### 1. Personal Center and System Settings
- Created personal center page (ProfileView.vue)
- Created system settings page (SettingsView.vue)
- Added real database field support

#### 2. Real User Data Integration
- Added backend API: PUT /auth/profile
- Added backend API: PUT /auth/password
- Updated User entity to add new fields

---

## v1.0.22 (2026-04-06)

### New Features

#### 1. UI Polish and Optimization
- Optimized global styles (global.scss)
- Unified design system - buttons, cards, inputs
- Optimized MainLayout layout and styles
- Fixed dropdown style issues
- Added theme switching feature

#### 2. Database Update
- V2 migration: added fields for delete functionality

---

## v1.0.0 (2026-04-04)

### New Features

#### 1. Project Structure Initialization
- Created complete microservices architecture project
- 7 Java microservice modules (mes-common, mes-gateway, mes-auth, mes-workorder, mes-process, mes-quality, mes-dashboard)
- .NET 8 device gateway (mes-device-gateway)
- Python AI service (mes-ai-service)
- Vue 3 frontend (mes-frontend)

#### 2. Database Initialization
- Created sql/init.sql initialization script
- Includes all business tables: users, work_orders, work_reports, process_templates, quality_records, traceability_records, production_stats
- Includes sample test data

#### 3. Containerization Support
- Created Dockerfile for all Java services
