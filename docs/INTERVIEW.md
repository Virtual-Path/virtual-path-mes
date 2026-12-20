**English** | [简体中文](INTERVIEW.zh-CN.md)

# Virtual Path MES — Interview Q&A

---

## 1. Project Overview

**Q: Briefly introduce this project**

> This is a Virtual Path MES (Manufacturing Execution System) for discrete manufacturing, designed on a microservices architecture and supporting 2,000+ concurrent device connections. It covers core business modules such as production work order management, process parameter configuration, quality inspection and traceability, real-time device monitoring, AI intelligent prediction, the AI Agent production assistant, and production report statistics.

---

## 2. Technology Selection and Architecture

**Q: What is the technology stack? Why were these technologies chosen?**

| Layer | Selection | Rationale |
|------|------|------|
| Frontend | Vue 3 + TypeScript + Element Plus | Reactivity, TypeScript type safety, mature ecosystem |
| 3D visualization | Three.js | Digital twin scene rendering, real-time mapping of device status |
| Backend | Spring Boot 3.2 + Spring Cloud 2023 | Microservice governance, service registration and discovery, load balancing |
| ORM | MyBatis-Plus | Code generation, Lambda queries, pagination plugin |
| AI Agent | GLM-4 + Function Calling + RAG | Natural-language-driven industrial task orchestration |
| Database | MySQL + Redis + InfluxDB | Relational data / cache / time-series data, each with a dedicated role |
| Message queue | Kafka | High-throughput device data ingestion (10,000+ records/second) |
| Device access | .NET 8 + MQTT | Industrial protocol adaptation; MQTT is a lightweight IoT protocol |
| AI inference | Python FastAPI + LightGBM | Quality prediction, device failure early warning |

**Q: How are the microservices divided?**

> 6 core services:
> - **mes-gateway** (9090) — API gateway, unified routing, authentication and rate limiting
> - **mes-auth** (8081) — authentication service, JWT + RBAC access control
> - **mes-workorder** (8082) — work order service, full work order lifecycle management
> - **mes-process** (8083) — process service, process templates and parameter configuration
> - **mes-quality** (8084) — quality service, quality inspection records and traceability
> - **mes-dashboard** (8085) — dashboard service, real-time data aggregation and WebSocket push
>
> Plus a separately deployed .NET device gateway (5000), Python AI service (8087), and Vue frontend (3000).

---

## 3. Core Features and Challenges

**Q: Which competition did this project enter?**

> It entered the **GOAI World AI Open Source Competition — Boundless Agents track**, with the topic "AI + Industrial Manufacturing".
>
> The entry adds an **AI Agent production assistant** to the existing MES system, achieving a complete closed loop from natural language to task execution to result feedback. For a detailed description of the entry, see [`docs/COMPETITION.md`](./COMPETITION.md).
>
> Core highlights:
> - **Not a generic chatbot**, but a runnable, demonstrable and reusable industrial Agent
> - Supports multi-step reasoning orchestration (e.g. "check device → judge temperature → create maintenance work order")
> - RAG knowledge base augmentation (retrieval over device manuals + quality inspection standard documents)
> - Tool-call steps are traceable and expandable in the frontend
> - Built on a real MES system with a complete business data loop

**Q: What are the core sections of the competition document?**

> We prepared a dedicated [`COMPETITION.md`](./COMPETITION.md) that covers all dimensions required by the competition:
>
> | Requirement | Corresponding content |
> |------|----------|
> | Target users and scenario pain points | Production team leaders, maintenance engineers, material administrators, workshop directors |
> | Interaction flow | 3 complete demo walkthroughs (device query, knowledge retrieval, multi-step composite task) |
> | Technical approach | Architecture diagram + Agent orchestration flow diagram + tool interface table |
> | Data sources and compliance | All simulated data, local deployment, JWT authentication |
> | Runnable demo | Complete frontend and backend, deployable and runnable locally |
> | Iteration plan | Short-term / mid-term / long-term technology evolution roadmap |
> | Mapping to scoring criteria | Scenario realism / closed-loop completeness / technical complexity / demonstrability / reusability |

**Q: Describe the core features you were responsible for**

> I was mainly responsible for the **mes-dashboard service**, the **mes-ai-service Agent service**, and the **mes-common shared module**, covering:
>
> 1. **Production line / workstation management** — CRUD + Service layer standardization
> 2. **BOM (bill of materials)** — nested detail management, material validation, inventory linkage
> 3. **Real-time device monitoring** — Kafka consumption, WebSocket push, 3D digital twin
> 4. **AI Agent production assistant** — tool definitions, Agent orchestration, RAG knowledge base
> 5. **Shared infrastructure** — unified exception handling, unified response format, base entity

**Q: What technical challenges did you encounter, and how did you solve them?**

---

### Challenge 1: Logical delete + unique constraint conflict

**Symptom:** Create → delete → create again with the same code raises a unique constraint conflict.

**Investigation:**

1. Checked the database first and found that the delete operation was actually `UPDATE SET deleted=1` (logical delete), so the data was still there
2. Inspection showed that `@TableLogic` on `BaseEntity` had been commented out, but the global `logic-delete-field: deleted` setting in `application.yml` was still in effect — the two were fighting each other
3. Some tables (`mes_workstation`, `mes_production_line`) had a unique index only on `(code)` without `deleted`, so records with `deleted=1` conflicted with newly inserted records with `deleted=0`

**Solution:**

- Removed `logic-delete-field` from `application.yml` in all modules and standardized on physical delete
- Added `setDeleted(0)` to all create methods and `.eq(Deleted, 0)` filtering to all list queries
- Filled in the Service layer to eliminate the non-standard practice of Controllers calling Mappers directly
- Unified the CRUD pattern to prevent later AI-generated code from hitting the same pitfall

---

### Challenge 2: version field conflict with the entity class in BOM management

**Symptom:** The BOM list query returned empty results even though the data actually existed.

**Investigation:**

- The `Bom` entity class extends `BaseEntity`, and `BaseEntity` has a `getVersion()` method
- MyBatis-Plus confused `Bom.version` (the BOM version number) with `BaseEntity`'s `version` field during mapping
- The Lambda query condition `Bom::getVersion` pointed to the BOM version number, but MyBatis-Plus preferred the base class when resolving it

**Solution:**

- Explicitly renamed the getter in the `Bom` entity to `getBomVersion()`, using `@JsonProperty` to keep frontend compatibility

---

### Challenge 3: 3D digital twin performance optimization

**Symptom:** The page stuttered when 50+ devices were rendered at the same time, and the Three.js scene loaded slowly.

**Solution:**

- Vite code splitting: separated vendor-vue / vendor-ui / vendor-chart / vendor-three, reducing the index chunk from 1810kB to 52kB
- Raycaster optimization: only device nodes are checked for collisions, excluding factory building elements
- Locked the frame rate and paused rendering in inactive tabs
- Rendered HUD panels separately from the 3D scene so neither blocks the other

---

### Challenge 4: AI Agent tool-call orchestration

**Symptom:** A single sentence from the user needed to be split into multiple steps, with each later step depending on the result of the previous one.

**Approach:** Multi-step reasoning based on GLM-4 function calling:

```
User: "Check DEV-001 status; create a repair work order if the temperature is high"
Step 1: get_device_detail("DEV-001") → temperature 68°C
Step 2: Check 68 > 55 → work order required
Step 3: create_work_order("DEV-001 high-temperature repair", 1, "HIGH")
Step 4: Summarize the results and reply to the user
```

- Use GLM-4's `tools` parameter to define tool schemas
- Whenever `tool_calls` is returned, automatically call the corresponding function and inject the result into the next conversation turn
- Set `max_iterations=8` to prevent infinite loops

---

## 4. Architecture Decisions

**Q: Why switch from logical delete to physical delete?**

> Because the project has no "recycle bin" business requirement — deleting data means actually deleting it, with no need for recovery. Logical delete instead introduced:
> 1. Unique constraint conflicts (create → delete → recreate)
> 2. Every query had to manually add `deleted=0`
> 3. Tables grew larger and larger

**Q: Why did the Agent choose GLM-4 instead of LangChain?**

> 1. The team already had a ZhipuAI API key and integration experience
> 2. GLM-4 natively supports function calling, so no extra framework is needed
> 3. LangChain brings in a large number of dependencies, which is too heavy for a competition entry
> 4. Custom orchestration logic is more controllable, making it easier to debug and demonstrate each execution step

**Q: Docker runs only the infrastructure while Java services run on the host — why this design?**

> For ease of debugging. Java services started directly in the IDE support hot deployment and breakpoint debugging. Docker is used only for infrastructure such as MySQL, Redis, Kafka and EMQX, providing consistent versions and one-command startup.

---

## 5. Team Collaboration and Code Quality

**Q: How do you ensure a consistent code style across the team?**

> Through **enterprise standardization**:
> 1. A unified base entity `BaseEntity` (ID, timestamps, delete flag)
> 2. A unified response format `Result<T>` + global exception handler `GlobalExceptionHandler`
> 3. Unified layering: Controller → Service (interface) → ServiceImpl → Mapper
> 4. Unified CRUD templates: initialization in create, filtering in list, physical delete
> 5. Constraint documents maintained in the project root, which AI tools automatically follow every time they generate code

---

## 6. Common Follow-up Questions

**Q: How is the Agent's RAG knowledge base implemented?**

> A lightweight approach — keyword retrieval (Jaccard similarity) to match documents, because:
> - The knowledge base is small (6 documents), so no vector database is needed
> - Zero external dependencies; works right after pip install
> - Extensible: a `knowledge/` directory is reserved for future integration with ChromaDB
> Built-in documents include the CNC operation manual, temperature anomaly handling, quality inspection standards, SPC, work order specifications and maintenance plans

**Q: What tools does the Agent have?**

> 10 tools: device list, device detail, work order list, create work order, production line list, workstation list, BOM list, material list, inventory query and knowledge base search. Each tool corresponds to one MES backend REST API and is called asynchronously via httpx.

**Q: How much code is in the project?**

> About 30,000 lines of Java backend, about 20,000 lines of Vue/TS frontend, about 4,000 lines of Python AI service (including the Agent layer), and about 2,000 lines of .NET device gateway.

---

## 7. One-Sentence Summary

> This is an industrial internet platform built on a Spring Cloud microservices architecture that covers the entire manufacturing execution process and integrates a 3D digital twin, AI prediction and an Agent intelligent assistant. It entered the GOAI World AI Open Source Competition and validated the feasibility of deploying AI Agents in industrial scenarios.
