**English** | [简体中文](ROADMAP.zh-CN.md)

# Virtual Path MES Roadmap

> Current stable release: **v1.1.1** (December 2026)
>
> Public roadmap issue: [#78](https://github.com/Virtual-Path/virtual-path-mes/issues/78) · Milestones: [v1.2.0](https://github.com/Virtual-Path/virtual-path-mes/milestone/1) · [v1.3.0](https://github.com/Virtual-Path/virtual-path-mes/milestone/2)

Virtual Path MES is an open-source Manufacturing Execution System for discrete manufacturing. The roadmap focuses on three outcomes:

1. **Shop-floor usability** — fast, reliable operator workflows in real production environments.
2. **Trustworthy operations** — deeper analytics, observability and enterprise integration.
3. **Contributor ecosystem** — clear docs, stable extension points and approachable starter tasks.

Dates are targets, not guarantees. Priorities may shift based on community feedback, security needs and production adoption.

---

## Milestone v1.2.0 — Shop-floor Experience, Analytics & Ecosystem

**Target:** Q1 2027 · [Milestone board](https://github.com/Virtual-Path/virtual-path-mes/milestone/1)

| Initiative | Issue | Focus |
| --- | --- | --- |
| Shop-floor Experience & Analytics | [#74](https://github.com/Virtual-Path/virtual-path-mes/issues/74) | Tablet / PWA operator mode, barcode reporting, OEE drill-down, report exports |
| Developer Platform & Ecosystem | [#77](https://github.com/Virtual-Path/virtual-path-mes/issues/77) | Device adapter interface, unified OpenAPI docs, API tokens, Helm chart, demo reset tooling |

**Planned outcomes**

- Touch-friendly operator flows and barcode / QR actions for reporting and traceability
- OEE analysis by shift, workstation, work order and product model
- Saved filters and CSV / Excel / PDF export in Production Reports
- Unified API documentation through the gateway and scoped tokens for integrations
- Kubernetes / Helm deployment reference and one-command demo data reset

---

## Milestone v1.3.0 — Enterprise Integration, Observability & AI Operations

**Target:** Q2 2027 · [Milestone board](https://github.com/Virtual-Path/virtual-path-mes/milestone/2)

| Initiative | Issue | Focus |
| --- | --- | --- |
| Enterprise Integration & Observability | [#75](https://github.com/Virtual-Path/virtual-path-mes/issues/75) | OPC UA / Modbus adapters, SSO / OIDC, OpenTelemetry, audit logs, webhooks |
| AI Operations & Predictive Maintenance | [#76](https://github.com/Virtual-Path/virtual-path-mes/issues/76) | Pluggable LLM providers, anomaly detection, RUL, proactive maintenance, RAG management, evaluation harness |

**Planned outcomes**

- Additional industrial protocols beside MQTT / Kafka: OPC UA and Modbus TCP
- Enterprise identity with SSO / OIDC and finer-grained permission policies
- OpenTelemetry traces and metrics with Prometheus / Grafana examples
- Structured audit log viewer, webhook subscriptions and scoped API tokens
- Configurable AI providers (OpenAI-compatible, Ollama / vLLM, Zhipu) with evaluation and cost / latency telemetry
- Predictive maintenance proposals converted to work orders through an approval flow with full audit trail

> **Implementation progress (unreleased):** All roadmap deliverables listed above are now implemented on `master` (with bilingual docs and tests): v1.2.0 shop-floor features (operator PWA mode, barcode/QR scanning, OEE drill-down by shift/station/work order/product, saved report filters, CSV/Excel/PDF export, batch work-order actions, BOM version comparison, printable traveler, expanded component tests), developer platform features (unified gateway OpenAPI aggregation, scoped API tokens `V23`, signed webhook/outbox `V25`, audit log `V24`, per-user permission policies `V26`, Helm chart and HA reference, one-command `npm run demo:reset`, sample adapter plugin, release workflow and contributor recognition), and v1.3.0 enterprise/AI features (OIDC SSO, Prometheus/OpenTelemetry observability stack and dashboards, predictive maintenance workflow `V27`, pluggable LLM providers, anomaly/RUL endpoints, knowledge base ingestion UI, AI metrics/guardrails and evaluation harness). Further hardening iterations continue through follow-up issues.

---

## Good First Issues

The initial batch of starter tasks has been completed (#67, #69–#73). New well-scoped tasks are announced under the [`good first issue`](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) label with context, acceptance criteria and file references.

Browse live labels: [`good first issue`](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) · [`help wanted`](https://github.com/Virtual-Path/virtual-path-mes/labels/help%20wanted) · [`roadmap`](https://github.com/Virtual-Path/virtual-path-mes/labels/roadmap)

### How to Claim a Task

1. Comment on the issue to express interest and ask any clarifying questions.
2. Fork the repository and create a branch from `master`.
3. Follow [CONTRIBUTING.md](../CONTRIBUTING.md) and keep the PR focused on one issue.
4. Run the relevant local checks:
   ```bash
   # Frontend
   cd mes-frontend && npm run lint:check && npm run type-check && npm test && npm run build
   # Backend
   mvn compile
   ```
5. Open a Pull Request and reference the issue number. A maintainer will review and guide you.

---

## Suggesting a Roadmap Item

Open a [feature request](https://github.com/Virtual-Path/virtual-path-mes/issues/new/choose) describing the problem, the proposed outcome and which users benefit. High-impact proposals with clear use cases are reviewed before each milestone. For security issues, follow [SECURITY.md](../SECURITY.md) instead of opening a public issue.

---

## Shipped in v1.1.1

- Security hardening: EMQX authentication / ACL, token revocation with `token_version` (`V21`), explicit read permissions, disabled public registration and AI service safeguards
- Core MES operations: shift and work-calendar management, Inventory Center, device master data, work-order BOM linkage with material issue / return / finished-goods posting (`V20`) and live production reports
- Basic-data validation and UI polish, dependency modernization, bilingual documentation and repository / CI hygiene
- Completed Good First Issues #67 and #69–#73, headless device simulator `scripts/device-simulator.py`, Kafka dual-listener local fix and login page redesign
- Community PR contributions: #79 and #94 by NeonKern3l; dependency PRs #80, #82, #83, #85, #87, #89, #90 and #91

---

## Shipped in v1.1.0

- Bilingual English / Simplified Chinese internationalization with instant switching and AI language synchronization
- Per-user System Settings Center (appearance, production, devices, quality, notifications, data, about)
- Neutral design-system refresh, grouped sidebar navigation, notification center and command palette
- Redesigned Production Dashboard with AI insights, 3D factory overview and device strip
- Report approval workflow (`V18`), work-order detail / report records and quality fixes
- Cross-platform zero-dependency dev launcher and CI / security hardening
- New brand identity, bilingual README and refreshed v1.1.0 screenshots

Full history: [CHANGELOG.md](./CHANGELOG.md)
