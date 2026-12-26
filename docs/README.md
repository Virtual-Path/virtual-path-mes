**English** | [简体中文](README.zh-CN.md)

# Virtual Path MES Documentation Hub

> Current version: **v1.1.1** · Last updated: 2026-12-22

## Project Entry Points

| Document | Chinese | Description |
| --- | --- | --- |
| [README.md](../README.md) | [README.zh-CN.md](../README.zh-CN.md) | Project overview, dynamic demo, capabilities, architecture, quick start and screenshots |
| [ROADMAP.md](./ROADMAP.md) | [ROADMAP.zh-CN.md](./ROADMAP.zh-CN.md) | Public roadmap: v1.2.0 / v1.3.0 milestones and good first issues |
| [CHANGELOG.md](./CHANGELOG.md) | [CHANGELOG.zh-CN.md](./CHANGELOG.zh-CN.md) | Version history (includes v1.1.1: security hardening, core MES operations, login refresh) |
| [DEVELOPMENT.md](./DEVELOPMENT.md) | [DEVELOPMENT.zh-CN.md](./DEVELOPMENT.zh-CN.md) | Development guide: environment setup, architecture, API debugging, ports |
| [FRONTEND.md](./FRONTEND.md) | [FRONTEND.zh-CN.md](./FRONTEND.zh-CN.md) | Frontend architecture and i18n contributor guide: routes, permissions, stores, theming and translations |
| [DEVICE_CONNECTIVITY.md](./DEVICE_CONNECTIVITY.md) | [DEVICE_CONNECTIVITY.zh-CN.md](./DEVICE_CONNECTIVITY.zh-CN.md) | Device connectivity guide: MQTT, Modbus TCP / OPC UA / SECS-GEM adapters, configuration reference, templates and troubleshooting |
| [INTEGRATION_ARCHITECTURE.md](./INTEGRATION_ARCHITECTURE.md) | [INTEGRATION_ARCHITECTURE.zh-CN.md](./INTEGRATION_ARCHITECTURE.zh-CN.md) | Integration modularization plan: contracts, event envelope, connector boundaries, security, testing and phases |
| [contracts/README.md](../contracts/README.md) | [README.zh-CN.md](../contracts/README.zh-CN.md) | Cross-language JSON Schema event envelope, device payload contracts, examples and contract tests |
| [API_TOKENS.md](./API_TOKENS.md) | [API_TOKENS.zh-CN.md](./API_TOKENS.zh-CN.md) | Scoped API tokens: format, scopes, admin API, AI/gateway validation and security checklist |
| [AUDIT_LOG.md](./AUDIT_LOG.md) | [AUDIT_LOG.zh-CN.md](./AUDIT_LOG.zh-CN.md) | Structured audit log: schema, actions, query/export API, retention and admin UI |
| [WEBHOOKS.md](./WEBHOOKS.md) | [WEBHOOKS.zh-CN.md](./WEBHOOKS.zh-CN.md) | Transactional outbox, webhook subscriptions, HMAC signature verification and replay |
| [SSO_OIDC.md](./SSO_OIDC.md) | [SSO_OIDC.zh-CN.md](./SSO_OIDC.zh-CN.md) | Generic OIDC single sign-on configuration, identity mapping and security notes |
| [AI_OPERATIONS.md](./AI_OPERATIONS.md) | [AI_OPERATIONS.zh-CN.md](./AI_OPERATIONS.zh-CN.md) | Pluggable LLM providers, anomaly/RUL, predictive maintenance, knowledge base, metrics and evaluation |
| [OBSERVABILITY.md](./OBSERVABILITY.md) | [OBSERVABILITY.zh-CN.md](./OBSERVABILITY.zh-CN.md) | Prometheus metrics, OpenTelemetry tracing, local Prometheus/Grafana stack and dashboards |
| [HA_DEPLOYMENT.md](./HA_DEPLOYMENT.md) | [HA_DEPLOYMENT.zh-CN.md](./HA_DEPLOYMENT.zh-CN.md) | High-availability production topology, Helm chart usage, backups and scaling |
| [DEPLOYMENT.md](./DEPLOYMENT.md) | [DEPLOYMENT.zh-CN.md](./DEPLOYMENT.zh-CN.md) | Deployment guide: Docker Compose, environment variables, production configuration |
| [DATABASE.md](./DATABASE.md) | [DATABASE.zh-CN.md](./DATABASE.zh-CN.md) | Database design: schema, ER relationships, initialization and migrations |
| [brand/README.md](./brand/README.md) | [brand/README.zh-CN.md](./brand/README.zh-CN.md) | Brand identity: logo concept, colors, typography and SVG / PNG assets |

## Community & Governance

| Document | Chinese | Description |
| --- | --- | --- |
| [CONTRIBUTING.md](../CONTRIBUTING.md) | [CONTRIBUTING.zh-CN.md](../CONTRIBUTING.zh-CN.md) | Contribution workflow, repository map, coding standards and PR checklist |
| [SUPPORT.md](../SUPPORT.md) | [SUPPORT.zh-CN.md](../SUPPORT.zh-CN.md) | Getting help, diagnostics, bug report contents and supported versions |
| [SECURITY.md](../SECURITY.md) | [SECURITY.zh-CN.md](../SECURITY.zh-CN.md) | Security policy and private vulnerability reporting |
| [CODE_OF_CONDUCT.md](../CODE_OF_CONDUCT.md) | [CODE_OF_CONDUCT.zh-CN.md](../CODE_OF_CONDUCT.zh-CN.md) | Community code of conduct |

## Module Documentation

| Module | Chinese | Description |
| --- | --- | --- |
| [mes-gateway/README.md](../mes-gateway/README.md) | [README.zh-CN.md](../mes-gateway/README.zh-CN.md) | API gateway (JWT auth / routing / rate limiting / CORS) |
| [mes-auth/README.md](../mes-auth/README.md) | [README.zh-CN.md](../mes-auth/README.zh-CN.md) | Authentication and permissions (RBAC / personal settings) |
| [mes-workorder/README.md](../mes-workorder/README.md) | [README.zh-CN.md](../mes-workorder/README.zh-CN.md) | Work orders, report approval and APS planning board |
| [mes-process/README.md](../mes-process/README.md) | [README.zh-CN.md](../mes-process/README.zh-CN.md) | Process templates, operations and parameters |
| [mes-quality/README.md](../mes-quality/README.md) | [README.zh-CN.md](../mes-quality/README.zh-CN.md) | Quality inspection, traceability and SPC |
| [mes-dashboard/README.md](../mes-dashboard/README.md) | [README.zh-CN.md](../mes-dashboard/README.zh-CN.md) | Devices, alarms, BOM, inventory and WebSocket |
| [mes-common/README.md](../mes-common/README.md) | [README.zh-CN.md](../mes-common/README.zh-CN.md) | Shared entities, security, result wrappers and utilities |
| [mes-frontend/README.md](../mes-frontend/README.md) | [README.zh-CN.md](../mes-frontend/README.zh-CN.md) | Vue 3 + TypeScript + i18n frontend application |
| [mes-ai-service/README.md](../mes-ai-service/README.md) | [README.zh-CN.md](../mes-ai-service/README.zh-CN.md) | AI service: prediction, LLM, AI Agent and RAG |
| [mes-device-gateway/README.md](../mes-device-gateway/README.md) | [README.zh-CN.md](../mes-device-gateway/README.zh-CN.md) | .NET 8 device gateway with MQTT + Modbus TCP / OPC UA / SECS-GEM adapters |
| [mes-device-gateway/templates/README.md](../mes-device-gateway/templates/README.md) | [README.zh-CN.md](../mes-device-gateway/templates/README.zh-CN.md) | Reusable edge gateway templates (Modbus TCP / OPC UA / SECS-GEM / WPF local test) |
| [mes-device-simulator-wpf/README.md](../mes-device-simulator-wpf/README.md) | [README.zh-CN.md](../mes-device-simulator-wpf/README.zh-CN.md) | WPF device simulator and extracted core with Modbus TCP / HSMS endpoints |
| [sql/README.md](../sql/README.md) | [README.zh-CN.md](../sql/README.zh-CN.md) | Database scripts (`init.sql` + migrations) |
| [scripts/README.md](../scripts/README.md) | [README.zh-CN.md](../scripts/README.zh-CN.md) | One-command dev launcher and CI smoke scripts |

## Documentation Languages

- English is the default in every `*.md` file at the repository and documentation root.
- Simplified Chinese mirrors use the `.zh-CN.md` suffix (for example `DEVELOPMENT.md` and `DEVELOPMENT.zh-CN.md`).
- Each pair starts with a language switcher at the top. When adding or changing documentation, update both language versions and keep links in sync.
