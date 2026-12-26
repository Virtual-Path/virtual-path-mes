**English** | [简体中文](README.zh-CN.md)

# mes-frontend — Frontend Application

MES management console built with Vue 3 + TypeScript + Vite.

## Tech Stack

| Component | Version |
|------|------|
| Vue | 3.5 |
| TypeScript | 5.9 |
| Vite | 6.4 |
| Element Plus | 2.14 |
| Pinia | 2.3 |
| Vue Router | 4.6 |
| ECharts + vue-echarts | 6.1 / 8.4 |
| Three.js (3D digital twin) | 0.187 |
| vue-i18n | 11.5 |
| Vitest (unit tests) | 5.1 |

## Pages

| Route | Page | AI Assistant Scenario |
|------|------|------------|
| `/login` | Login page (graphical captcha / enterprise announcement carousel / system status check / demo accounts) | — |
| `/dashboard` | Dashboard (real-time 3D factory overview twin + AI insights + system health monitoring) | — |
| `/device` | Device monitoring (list + 3D digital twin) | Device health / alarm handling / trend prediction / auto work-order creation |
| `/alarm` | Alarm center (level distribution / time-slot charts / batch operations / export / AI analysis in details) | Alarm distribution / root cause localization / handling priority |
| `/ai-assistant` | AI Production Assistant (Agent chat) | Built-in capability cards |
| `/workorder` | Work order management | Delivery risk / progress bottleneck / anomaly troubleshooting / capacity load |
| `/planning-board` | Production planning board (Gantt chart + drag-and-drop scheduling; "Save Scenario Snapshot" toolbar dialog picks a sim scenario, prefills the note from board context and creates a snapshot via `/sim/v1/scenarios/{id}/snapshots`) | Capacity load / conflict check / delivery optimization |
| `/scenario-workbench` | Scenario Workbench (scenario validation, snapshots, simulation runs & comparison, AI scenario generation with orchestration-run approval badge / approver / time and confirm-then-approve via `POST /ai/orchestrator/runs/{runId}/approve`) | — |
| `/dispatch` | Dispatch Center (batch list, create from Scenario JSON / file / simulation scenario, detail drawer with dry-run / approve / dispatch / rollback, commands & event log, writable-point whitelist management) | — |
| `/exceptions` | Exception Grading (grading rules CRUD with condition/action JSON editor, cases with level/action/status tags, evaluate dialog with presets, detail drawer with AI suggestion, facts, escalate / resolve, degraded device strip) | — |
| `/plant-twin` | Plant Twin (plant-level 3D twin from sim scenarios / built-in demo fixture, live `twin.point.update` state + demo mode, station detail, point-binding config dialog, cycle-time calibration fit/apply) | — |
| `/process` | Process management | Parameter reasonableness / configuration suggestions / operation optimization |
| `/quality` | Quality management | Defect trends / defect localization / improvement suggestions |
| `/report` | Production reports | Report interpretation / anomaly alerts / trend analysis |
| `/bom` `/material` | BOM / material management (material inventory lookup, initialization and adjustment) | — |
| `/production-line` `/workstation` | Basic data | — |
| `/settings` etc. | System management / personal center | — |

## Architecture Highlights

- **Unified API interceptor** (`src/api/index.ts`): Bearer token, 401 redirects to login (no duplicate redirect on the login page), friendly message when the backend is not running, HTML error pages are not shown raw
- **Development proxy**: `/api`→gateway 9090, `/auth`→8081, `/ai`→8087 (rewrite), `/dashboard`→8085, etc.; in production `VITE_API_BASE_URL=/api` routes everything through the gateway
- **Permissions**: route guards + `v-permission` directive + menu filtering by permission code; routes/menus are aligned with backend read permissions (`dashboard`, `device:view`, `report:view`, `basic:view`, `inventory:view`)
- **Production security headers**: container nginx sends `Content-Security-Policy`, `X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy` and `Permissions-Policy` on HTML, API and static responses
- **AI input check**: basic-data edit dialogs call the AI service form-check endpoint for field / range / cross-field validation with optional LLM review, falling back to local rules if the service is unavailable
- **WebSocket**: singleton + reference counting + automatic reconnection, same-origin gateway `/api/ws/dashboard?token=` (token via `Sec-WebSocket-Protocol`); the plant twin consumes `twin.point.update` messages (batched `updates[]`) from the same channel
- **Themes**: light/dark switching (Pinia + CSS variables)

## Reusable Components

Shared building blocks live in `src/components/common/`:

| Component | Purpose |
| --- | --- |
| `PageHeader.vue` | List page header with icon, description and action slot |
| `StatCard.vue` | Clickable KPI / status filter card |
| `DataTableCard.vue` | Table card with skeleton loading and footer slot |
| `ResultCount.vue` | Localized result-count chip for filter bars |
| `AiFormCheck.vue` | AI input check panel (API rules + optional LLM review, local fallback) |
| `EntitySummaryBar.vue` | Edit dialog summary header with icon, description and badge slot |
| `EntityFormSection.vue` | Grouped form section card |
| `EntityDialogFooter.vue` | Edit dialog footer with AI hint and cancel / confirm actions |
| `MaterialSummaryCard.vue` | Selected material summary card used by BOM dialogs |

Shared utilities include `src/utils/formCheck.ts` (client-side fallback rules) and `src/utils/id.ts` (backend ID normalization).

## Quick Start

```bash
npm ci
npm run dev         # http://localhost:3000
npm run lint:check  # ESLint (no auto-fix)
npm run type-check  # vue-tsc
npm test            # Vitest unit tests
npm run build       # Production build
```

## Directory Structure

```
src/
├── api/          # axios instance + API modules (services/dashboard/agent/auth/system)
├── stores/       # Pinia (user/permission/theme/aiChat)
├── router/       # Routes + guards
├── i18n/         # vue-i18n setup and EN dictionaries
├── components/   # AiAssistant, Factory3D/FactoryTwin, DigitalTwinScene
├── utils/        # auth/websocket/markdown (with unit tests)
└── views/        # Pages
```

## Related Documentation

- [Development Guide](../docs/DEVELOPMENT.md)
- [Frontend Architecture and i18n Guide](../docs/FRONTEND.md)
- [AI Service](../mes-ai-service/README.md)

*Last updated: 2026-12-25*

---

## Additional Pages and Testing

New routes: `/operator` (PWA tablet operator mode with barcode scanner, offline report queue and SN traceability), `/workorder/:id/traveler` (printable traveler), `/maintenance` (predictive maintenance proposals + anomaly/RUL + AI metrics), `/knowledge-base` (KB management/ingestion), `/audit-log`, `/webhook`, `/api-docs`, `/oidc/callback` (SSO callback). PWA manifest/service worker live in `public/`. Component tests use the lightweight `mountComponent` helper in `src/test/mount.ts` (Vitest + happy-dom; examples in `src/components/BarcodeScanner.test.ts` and `src/views/operator/OperatorView.test.ts`).

### M6 pages: Dispatch Center & Exception Grading

- `src/api/dispatch.ts` + `src/views/dispatch/` — `/dispatch` (menu permission `planning:view`, writes require `planning:edit` on the backend). Batch table with status tags; create dialog accepts pasted Scenario v1 JSON, a `.json` file, or a scenario loaded from `/sim/v1/scenarios`; detail drawer exposes dry-run / approve (`X-Approved-By`) / dispatch / rollback with confirmations, command table (address, device, type, target value, status, read-back, error) and the batch event log; the whitelist tab lists, adds, edits, toggles and deletes writable-point patterns.
- `src/api/exceptions.ts` + `src/views/exceptions/` — `/exceptions` (menu permission `device:view`, writes require `device:control`). Cases tab with status/level filters, degraded-device strip, detail drawer with AI suggestion + facts + escalate/resolve; rules tab with validated condition/action JSON editors; "Run Evaluation" dialog with demo presets covering the seeded rules (`CRITICAL` device alarm → auto-resolve, `deviceStatus=FAULT` / `qualityDefectRate>0.05` → degrade, `delayMinutes>30` → manual).
- Both pages are fully bilingual (zh-CN source keys + en-US dictionaries `dispatch.ts` / `exceptions.ts`), tolerant of camelCase/snake_case payloads via normalisers, and covered by API, helper, i18n and page tests (207 Vitest tests in total).

## Plant Twin (M5)

- `src/views/plant-twin/index.vue` — plant-level 3D twin page (`/plant-twin`, `planning:view`, under the Production menu group, title "Plant Twin"). Loads sim scenarios through the gateway (`/sim/v1/scenarios`, `listScenarios` + `getScenario`) or falls back to the bundled fixture `demoPlant.json` (adapted from `contracts/sim/examples/scenario-inspection-line.json` with a second assembly zone). Shows the 3D layout, status legend, station detail panel (name, modelId, footprint, position, cycle time, live properties) and a live station table.
- `PlantTwinScene.vue` — Three.js scene: zone outlines + labels, conveyor links, station placeholder boxes from footprint/transform (mm → metres, rotY), hover highlight and click selection; colours follow station status.
- Live state — the existing singleton WebSocket (`src/utils/websocket.ts`) delivers `twin.point.update` messages (batched `updates[]` or single-update shape) that update station properties and derive status from `state` / `runState` / `status`; legacy dashboard broadcasts are ignored. Demo Mode simulates states locally every 2 s when the WebSocket is unavailable.
- `BindingsDialog.vue` + `bindingForm.ts` — binding table (filter by device / model instance) and editor with mapping fields (`scale`, `offset`, `min`, `max`, `bitIndex`, `enumMap`, `enumDefault`, `trueValue`, `falseValue`) and dry-run test; calls `/dashboard/twin/bindings` through `src/api/twin.ts`.
- Calibration card — pick sim scenario, station, time range and optional aggregation window → `POST /dashboard/sim-calibration/fit` shows count / mean / stdDev / min / max / p50 / p95, suggested vs current distribution and deviation → "Apply Calibration" asks for confirmation, then calls `POST /dashboard/sim-calibration/apply` with `approved: true` and shows the write-back result.
- Pure helpers `plantTwinModel.ts` (layout spec, update-message parsing, status derivation, demo tick, summaries) and `bindingForm.ts` are unit-tested together with `src/api/twin.test.ts`, `BindingsDialog.test.ts`, `index.test.ts` and `i18n.test.ts` (translation coverage guard).
