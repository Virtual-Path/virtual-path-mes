**English** | [简体中文](INTEGRATION_ARCHITECTURE.zh-CN.md)

# Integration Architecture and Modularization Plan

> Status: **Draft for review** · Last updated: 2026-12-22
>
> Implementation note: Phase 1 contracts extraction and the canonical event envelope schema are complete — `MesDeviceGateway.Contracts`, `MesDeviceGateway.Adapters.ModbusTcp`, `MesDeviceGateway.Adapters.OpcUa` and `MesDeviceGateway.Adapters.SecsGem` are separate projects, and `contracts/` provides JSON Schema event/payload contracts with pytest validation while configuration templates and `/api/adapters` behavior remain unchanged.
>
> Related: [Device Connectivity Guide](DEVICE_CONNECTIVITY.md) · [Integration Contracts](../contracts/README.md) · [Roadmap](ROADMAP.md) · [Development Guide](DEVELOPMENT.md) · [Deployment Guide](DEPLOYMENT.md)

This document defines the preparation work and target architecture for modularizing Virtual Path MES integrations: southbound field-device protocols, northbound business-system connectors and shared integration contracts.

---

## 1. Goals and Non-Goals

### Goals

- Make each integration module independently configurable, testable and deployable.
- Keep protocol/SDK details behind stable contracts so business services do not depend on vendor libraries or connector databases.
- Provide one canonical event envelope and consistent semantics for identity, versioning, idempotency, timestamps, errors and audit.
- Preserve existing device gateway behavior, configuration templates and API compatibility while splitting modules.
- Establish a security, observability and CI baseline before adding ERP / WMS / PLM / SCADA connectors.

### Non-Goals (for the first modularization phase)

- Dynamic runtime loading of untrusted third-party DLLs.
- Rewriting existing Java business services or changing the default stack (Spring Boot 3.3.13 + Spring Cloud 2023.0.6).
- Implementing every northbound connector at once.
- Replacing MQTT, Kafka, Redis or InfluxDB.

---

## 2. Current Integration Inventory

| Area | Current implementation | Location | Notes |
| --- | --- | --- | --- |
| MQTT ingestion | EMQX subscriber forwarding telemetry/status to Kafka | `mes-device-gateway/src/MesDeviceGateway` | Authenticated `mes-gateway` account, ACL-restricted topics |
| Modbus TCP | FC01/02/03/04 master polling, scaling / offset / word swap | `mes-device-gateway` | Built into the gateway host in Phase 0 |
| OPC UA | Official OPC Foundation client, NodeId reads, optional security | `mes-device-gateway` | Built into the gateway host in Phase 0 |
| SECS/GEM | HSMS-SS Active/Passive, Select/Linktest, S1F3/S1F4 polling | `mes-device-gateway` | Built into the gateway host in Phase 0 |
| Shared binary codecs | SECS-II codec, HSMS frame codec | `mes-device-gateway/src/MesDeviceProtocols` | Already a separate project |
| Device gateway contracts | `AdapterConfig`, `IDeviceProtocolAdapter`, telemetry/status DTOs | `mes-device-gateway` | Extracted to `MesDeviceGateway.Contracts` in Phase 1 |
| Device simulator | WPF simulator + extracted `MesDeviceSimulator.Core` | `mes-device-simulator-wpf` | Exposes HTTP/MQTT plus local Modbus TCP and HSMS-SS endpoints |
| Device protocol field | `dash_device_status.protocol` (`V22`) | `mes-dashboard`, `mes-frontend` | Stores `MQTT` / `MODBUS_TCP` / `OPC_UA` / `SECS_GEM` / `HTTP` / custom |
| Telemetry pipeline | `DataCleanseService` -> Kafka `mes-device-data` / `mes-alarm-event` | `mes-device-gateway`, `mes-dashboard` | Shared by MQTT and industrial adapters |
| Business APIs | JWT-authenticated REST APIs + scoped `mes_pat_` API tokens through Spring Cloud Gateway | `mes-gateway`, Java services | API tokens (`V23`), OpenAPI aggregation, unified audit log |
| Event delivery to external systems | Transactional outbox + signed webhook delivery (`V25`) | `mes-auth`, `mes-common` | `workorder.*` events, retries/DEAD, replay UI; see `docs/WEBHOOKS.md` |
| AI providers | Pluggable ZhipuAI / OpenAI-compatible / Ollama / mock providers | `mes-ai-service` | Predictive maintenance, KB UI, metrics and eval harness delivered; see `docs/AI_OPERATIONS.md` |

---

## 3. Target Architecture

```mermaid
flowchart LR
    subgraph South["Southbound / OT"]
        DEV["PLC · CNC · Sensors · SECS/GEM tools"]
        SIM["WPF / headless simulator"]
    end

    subgraph Connectors["Connector Modules"]
        MQTT["MQTT connector"]
        MB["Adapters.ModbusTcp"]
        UA["Adapters.OpcUa"]
        SECS["Adapters.SecsGem"]
        NORTH["Northbound connectors<br/>ERP · WMS · PLM · SCADA (later)"]
    end

    subgraph Runtime["Integration Runtime"]
        GW["Device Gateway Host :5000"]
        INT["Integration Worker / Service (optional)"]
        CLEAN["DataCleanseService<br/>validation · dedup · heartbeat"]
        CONTRACT["Contracts<br/>envelope · schemas · idempotency"]
    end

    subgraph Platform["MES Platform"]
        K["Kafka"]
        API["Spring Cloud Gateway :9090"]
        SVC["Java business services"]
        OBS["Logs · /api/adapters · metrics · audit"]
    end

    DEV --> MQTT & MB & UA & SECS
    SIM --> MQTT & MB & SECS
    MQTT & MB & UA & SECS --> GW
    GW --> CLEAN --> K --> SVC
    NORTH <--> INT
    INT <--> K
    INT <--> API
    CONTRACT -.-> GW
    CONTRACT -.-> INT
    GW & INT --> OBS
```

### Layered model

1. **Contract layer** — shared adapter interfaces, configuration models, canonical event envelope, schemas, validation helpers and versioning rules.
2. **Connector layer** — one project (and later optional container/worker) per protocol or external system. Connectors own protocol SDKs, mapping and connection lifecycle; they never write business-service databases directly.
3. **Runtime layer** — gateway/integration host owns configuration loading, DI/composition, lifecycle supervision, retries, backpressure, health and status endpoints.
4. **Governance layer** — templates, configuration validation, secrets injection, permissions, audit, contract tests, documentation and compatibility policy.

### Modularization approach

Start with **in-repo modular projects + configuration-driven registration** (Phase 1). Move to **independent connector processes/containers** when a connector has heavy or conflicting SDK dependencies, independent release cadence or stricter isolation requirements. Dynamic DLL plugin loading is deferred until there is a concrete requirement and a signed package/versioning model.

---

## 4. Canonical Integration Contracts

### 4.1 Event envelope (draft)

External connectors and future event consumers should use a versioned envelope. The existing device gateway message shape remains accepted for backward compatibility and can be mapped into this envelope internally.

```json
{
  "eventId": "uuid",
  "eventType": "device.telemetry",
  "schemaVersion": 1,
  "occurredAt": "2026-12-22T08:00:00Z",
  "source": {
    "system": "mes-device-gateway",
    "protocol": "MODBUS_TCP",
    "siteId": "plant-1",
    "deviceId": "DEV-PLC-001"
  },
  "correlationId": "uuid",
  "idempotencyKey": "DEV-PLC-001|1766390400000|sha256",
  "payload": {
    "temperature": 45.6,
    "speed": 1200
  }
}
```

Rules:

- `eventType` uses dot-separated nouns and verbs (`device.telemetry`, `device.status`, `alarm.created`, `workorder.updated`, `quality.inspected`, `inventory.changed`).
- `schemaVersion` is additive within a major version; breaking changes require a new version and dual-publish transition.
- `occurredAt` is UTC ISO-8601. Device payload timestamps without a timezone are interpreted consistently by the gateway and stored in UTC.
- `idempotencyKey` is deterministic for the same source event; consumers must treat duplicate keys as no-ops.
- `correlationId` propagates through HTTP calls, Kafka headers/values and logs.
- Units are explicit in the contract (`temperature` °C, `speed` rpm, `pressure` MPa, `power` kW) or carried in metric metadata.

### 4.2 Device adapter contract

`MesDeviceGateway.Contracts` owns:

- `IDeviceProtocolAdapter` (`ConnectAsync`, `PollAsync`, `DisposeAsync`, `IsConnected`)
- `AdapterConfig` and protocol-specific options
- `DeviceDataMessage` / `DeviceStatusMessage` DTOs

Adapter modules own:

- protocol client / codec implementation
- protocol-specific validation rules
- metric decoding and scaling
- optional capability metadata (protocol key, supported metric types, configuration schema)

The gateway host owns:

- configuration loading (`Gateway:Adapters`, `Gateway:AdapterConfigFile`)
- validation orchestration and status registry
- reconnect/backoff supervision
- `DataCleanseService` / Redis heartbeat / Kafka producer
- `/health`, `/api/adapters`

### 4.3 Error, retry and idempotency conventions

- Connector failures are isolated: one failing adapter never blocks other adapters or MQTT ingestion.
- Retries use bounded exponential backoff; requests have explicit timeouts.
- Kafka consumers use consumer groups, at-least-once delivery and deduplication via idempotency keys; failed records go to a dead-letter topic after bounded retries.
- HTTP connectors use timeout + retry with idempotency keys; mutating operations require explicit confirmation and audit.
- Errors returned to users follow the existing `Result` envelope (`code`, `message`, `data`) and must not leak stack traces, secrets or SQL.

---

## 5. Module Boundaries and Repository Layout

Phase 1 target layout for the device gateway:

```text
mes-device-gateway/
├── src/MesDeviceGateway/                    # Host: config, supervision, health, status
├── src/MesDeviceGateway.Contracts/          # Adapter contracts, config models, DTOs
├── src/MesDeviceGateway.Adapters.ModbusTcp/
├── src/MesDeviceGateway.Adapters.OpcUa/
├── src/MesDeviceGateway.Adapters.SecsGem/
├── src/MesDeviceProtocols/                  # Shared binary codecs
├── templates/                               # Reusable configuration templates
└── tests/MesDeviceGateway.Tests/            # Adapter, config, contract tests
```

Future northbound integrations (after Phase 1) can be added as a separate Maven module or standalone worker, for example `mes-integration`:

```text
mes-integration/
├── contracts/                               # Event envelope schemas, mapping models
├── connectors/
│   ├── erp/                                 # ERP connector module
│   ├── wms/                                 # WMS connector module
│   └── webhook/                             # Outbound webhook delivery
└── runtime/                                 # Scheduling, retries, DLQ, audit
```

Boundary rules:

- Connectors may depend on `Contracts` and shared codec libraries, never on another connector.
- Business services expose stable APIs or consume Kafka events; connectors do not read/write business tables directly.
- Configuration is per connector, validated at startup, and uses secret references instead of inline credentials.
- Every connector ships with a template, tests and bilingual documentation.

---

## 6. Configuration and Secrets

- Keep `Gateway:Adapters` / `Gateway:AdapterConfigFile` compatible with existing templates.
- Each adapter entry has a unique `Id`, `Protocol`, `DeviceId`, polling/timeout settings and protocol options.
- Use `Gateway__Adapters__<index>__<path>` (or `MES_Gateway__*`) for environment overrides; future connectors should follow the same hierarchical pattern under their own configuration root.
- Secrets (OPC UA password, ERP credentials, API tokens) are injected via environment variables, Docker secrets or `dotnet user-secrets` / secret manager; never commit them to JSON files.
- Startup validation must fail fast with a clear field path for invalid configuration and skip only the invalid optional adapter while logging actionable errors.

---

## 7. Security and Compliance Baseline

- OT/IT network segmentation: expose only required gateway/connector ports; keep MQTT 1883 loopback-bound unless LAN devices require it with TLS/firewall controls.
- Prefer OPC UA `Sign` / `SignAndEncrypt` with trusted certificates in production; `None` only on isolated evaluation networks.
- Default connectors to read-only polling. Writes/commands require explicit permissions, confirmation and audit.
- Introduce scoped API tokens / service accounts before external systems call MES APIs; support expiry, revocation and least privilege.
- Record audit events for connector configuration changes, manual commands and external write operations.
- Review third-party SDK licenses and vulnerabilities (OPC UA .NET Standard, MQTTnet, Confluent.Kafka, future ERP/WMS SDKs); keep dependency scanning and SBOM in CI.
- Sanitize errors and logs; never expose credentials or raw stack traces.

---

## 8. Observability and Operations

- Structured logs include `connectorId`, `protocol`, `deviceId` and `correlationId`.
- Existing `GET /api/adapters` remains the baseline status endpoint; extend with per-connector health, last success/failure time, error counters and lag where applicable.
- Health endpoints distinguish liveness from readiness; optional connectors must not make the whole gateway unhealthy when disabled.
- Track throughput, drop/failure counts, reconnect counts and queue depth; add OpenTelemetry traces/metrics and Prometheus/Grafana examples in a later phase.
- Provide graceful shutdown: stop polling, drain bounded queues, flush Kafka, close protocol sessions.

---

## 9. Testing and CI Strategy

| Layer | Required checks |
| --- | --- |
| Contracts / schemas | JSON Schema validation, serialization compatibility, envelope versioning tests |
| Adapter modules | Unit tests for codecs/decoders, fake server/client tests, validation tests |
| Gateway host | Config loading, template validation, status registry, reconnect/backoff behavior |
| Simulator | Core engine tests + end-to-end adapter tests against Modbus TCP / HSMS endpoints |
| Integration | Compose-based smoke profile with Kafka/EMQX/MySQL when connector behavior spans services |
| Frontend | Lint, type-check, unit tests and production build |
| Documentation | Bilingual pair check, language switchers, local links (`npm run docs:check`) |

CI must run .NET gateway and simulator core tests on every change (`Device gateway & simulator core tests` job), plus existing backend/frontend/AI/docs checks.

---

## 10. Phased Plan

| Phase | Deliverables | Exit criteria |
| --- | --- | --- |
| **Phase 0: Preparation** | This architecture document; integration inventory; contract draft; open-decision review | Scope and module boundaries agreed; backlog issues created |
| **Phase 1: Contracts extraction** | `MesDeviceGateway.Contracts` project; adapter projects split; host references modules; tests and templates stay green | Gateway builds/tests pass; config templates unchanged; `/api/adapters` behavior preserved |
| **Phase 2: Integration baseline (delivered)** | Scoped API tokens, audit log foundation, outbox/webhook delivery, canonical event schema tests | External systems can authenticate, be audited and receive signed events safely |
| **Phase 3: First northbound connector** | One ERP/WMS/SCADA connector with mapping template, retry/idempotency, audit and tests (remaining) | End-to-end sync verified in a compose/simulator environment |
| **Phase 4: Runtime isolation and observability** | Optional connector containers/workers, metrics/traces, DLQ monitoring, deployment examples | Connector can be deployed/upgraded independently with runbooks |

---

## 11. Open Decisions

Before Phase 2/3, confirm:

1. **Priority integrations** — device protocols first (already underway) or specific northbound systems (ERP / WMS / PLM / SCADA / QMS / webhooks)?
2. **Connector stack and ownership** — Java Spring Boot vs .NET worker vs Python for external connectors; who maintains each connector?
3. **Read-only vs write operations** — which integrations may create/update business data or send commands to equipment?
4. **Deployment target** — single-plant Docker Compose, edge nodes, multi-plant, or Kubernetes/Helm?
5. **Plugin model** — accept in-repo modular projects + config-driven registration first, with out-of-process connectors only where needed?
6. **Identity and compliance** — OIDC/SSO provider, API token requirements, audit retention, data residency and third-party SDK constraints.

---

## 12. Immediate Next Steps

1. Review and approve this document and the open decisions in section 11.
2. ~~Complete Phase 1: extract `MesDeviceGateway.Contracts` and split Modbus TCP / OPC UA / SECS-GEM adapters into projects.~~ Completed 2026-12-22; configuration templates and tests remain green.
3. ~~Draft the canonical event envelope JSON Schema and add contract tests.~~ Completed 2026-12-23 in `contracts/` (event envelope, device telemetry/status payload schemas, examples, 18 pytest contract tests wired into CI).
4. Break Phase 2/3 deliverables into GitHub issues linked to roadmap issues #75 and #77.
