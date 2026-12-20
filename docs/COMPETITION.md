**English** | [简体中文](COMPETITION.zh-CN.md)

# GOAI Boundless Agents Track — AI + Industrial Manufacturing · Competition Entry

> Project name: Smart Factory MES System (Smart Factory Manufacturing Execution System)
> Selected topic: AI + Industrial Manufacturing | Industrial Agent for equipment operations and maintenance (O&M) and supply chain collaboration (primary focus: equipment fault diagnosis Agent)

---

## 1. Project Overview (within 500 characters)

Project name: Smart Factory MES System (Smart Factory Manufacturing Execution System)
Track: AI + Industrial Manufacturing — Equipment Fault Diagnosis Agent
Target users: production team leaders, equipment maintenance engineers, workshop directors

Core problem: Discrete manufacturing workshops have many devices and scattered data. Sensors, alarms, work orders and maintenance manuals each operate in silos, so frontline staff must manually cross-check multiple systems and rely on personal experience to troubleshoot, resulting in slow anomaly response and large downtime losses.

Solution: Build an "AI Production Assistant" equipment fault diagnosis Agent on top of the open-source MES. Based on multi-step reasoning with Zhipu GLM-4-Flash Function Calling, it orchestrates natural-language instructions into a complete closed loop of "check device → view alarms → analyze trends → consult manuals → create maintenance work order". Through 19 MES tools, the Agent calls backend APIs in real time for the digital twin, alarms, trends, work orders, quality inspection, inventory, etc.; it includes a built-in knowledge base of 6 equipment / quality inspection documents (TF-IDF retrieval) for knowledge augmentation, and outputs a structured diagnosis report containing data tables and recommended actions.

Innovations: (1) a four-stage industrial Agent combining rule-based intent recognition + LLM orchestration + tool calling + knowledge augmentation — not a generic chatbot; (2) digital twin health scoring drives a proactive "anomaly → root cause → work order" closed loop; (3) conversation focus memory supports multi-turn references such as "that device".

Open-source / reuse value: full-stack open source (MIT), microservices architecture, zero-cost reproduction with simulated data + device simulator, and pluggable extension of the tool layer and knowledge base.

Current progress: a complete runnable frontend and backend demo (3D digital twin dashboard + AI assistant interface); the diagnosis closed loop and demo materials are being refined.

---

## 2. Detailed Solution Description

### 2.1 Scenario Source and User Pain Points

| Target user | Key tasks | Current pain points |
|---|---|---|
| Production team leader | Monitor lines and respond quickly to equipment anomalies | Anomalies are discovered through on-site patrols, so responses lag |
| Equipment maintenance engineer | Troubleshooting, repair and maintenance | Sensors / alarms / manuals / work orders are scattered across multiple systems; manual cross-checking is time-consuming |
| Workshop director | Understand overall health status and arrange emergency repairs | Lack of a global health view and a closed handling loop |

**Scenario source**: Discrete manufacturing workshops (CNC / PLC / robots) collect equipment status in real time, yet "data silos" are severe — determining fault causes requires combining historical alarms, operating trends, maintenance manuals and work order records. This relies on senior engineers' experience; newcomers ramp up slowly, and downtime losses are large.

### 2.2 Core Flow (Task Closed Loop)

```
Task input (natural language)
   ↓
Intent understanding: rules + entity extraction (device monitoring / health overview / alarm diagnosis / work orders / knowledge / inventory), automatically extracting device codes
   ↓
Task planning: intent → tool chain, injecting execution-plan hints (flexibly adjustable)
   ↓
Capability invocation: ReAct loop calling 19 MES tools + TF-IDF knowledge base (timeout protection / deduplication / knowledge-base fallback on failure)
   ↓
Result delivery: structured report (key conclusions / data tables / recommended actions / follow-up questions), with automatic rule-based fallback if the LLM fails
```

**Demo closed-loop example**: "Check whether DEV-003 temperature is high"
`get_device_digital_twin` → health score critical (78°C) → `get_device_alarms` queries history → `get_device_trend` checks the trend → `query_device_docs("spindle overheating handling")` retrieves the manual → recommend creating a repair work order.

### 2.3 Product Form

- **Entry point**: Web frontend (Vue 3) "AI Production Assistant" chat interface; tool-call steps are visualized and can be expanded in the frontend, and are traceable
- **Auxiliary entry points**: production dashboard, 3D digital twin device monitoring, alarm center
- **Deliverables**: structured report + data tables + recommended actions, with multi-turn follow-up support

### 2.4 Agent Capability List (against Appendix B)

| Capability | Implementation |
|---|---|
| Task understanding | `task_planner.py` rule-based intent recognition + entity extraction (`DEVICE_CODE_RE`) |
| Plan generation | Intent → tool chain mapping; execution plan injected into LLM context |
| Tool calling | `tools.py` unified executor for 19 tools (timeouts / error normalization / JWT passthrough) |
| Knowledge augmentation | `knowledge_base.py` TF-IDF Chinese retrieval (bigram weighting + title reranking), 6 built-in manuals |
| Multi-turn interaction | Redis conversation focus memory (30min); inheritance of references such as "that device" |
| Context management | MySQL conversation history persistence + page context injection |
| Result delivery | `report_builder.py` structured report (LLM + rule-based fallback) |

### 2.5 Technical Approach

- **Architecture**: Spring Cloud 2023 six microservices (gateway / auth / work order / process / quality / dashboard) + .NET 8 device gateway + Python FastAPI AI service
- **Device connectivity**: MQTT ingestion → Kafka forwarding (10,000+ records/second), InfluxDB time-series storage
- **Digital twin**: Three.js 3D workshop + health scoring algorithm (`_compute_health_score`)
- **Models**: Zhipu GLM-4-Flash (Function Calling), LightGBM/XGBoost (quality / output prediction)
- **Agent orchestration**: in-house four-stage pipeline (not LangChain, lightweight and controllable), `max_iterations=8` + 100s timeout protection

### 2.6 Data, Models and Tool Usage

| Item | Description |
|---|---|
| Model source | Zhipu AI GLM-4-Flash (commercial API, `ZHIPU_API_KEY`); LightGBM/XGBoost self-trained (open source) |
| Calling method | Zhipu SDK `chat.completions.create`, rate limit 60 calls/min + result cache 1h |
| Data source | All simulated data: WPF device simulator (5 scenario presets) + SQL initialization scripts; no real enterprise data |
| Knowledge base | 6 built-in equipment / quality inspection / work order documents (`knowledge_base.py`) + extensible `knowledge/` directory |
| Replaceability | The LLM can be replaced with open-source models (GLM-4 can be swapped for Qwen, etc.); the Agent layer is decoupled from the model |

### 2.7 Security and Compliance Boundaries

- **Industrial boundary**: The Agent only calls read-only query APIs and the "create work order" suggestion API; it **does not directly control real devices and does not replace on-site safety-production decisions**; outputs are explicitly marked "for auxiliary reference only"
- **Data compliance**: All simulated data, deployed locally, no personal information / trade secrets; JWT authentication + RBAC access control
- **Risk notice**: automatic fallback on tool failure, rule-based fallback on LLM failure, timeout protection, and prompts for human confirmation on uncertain results

### 2.8 Follow-up Implementation Plan

| Stage | Plan |
|---|---|
| Short term (semi-finals) | Add Agent automated tests; improve work-order assignment suggestions (personnel skills / spare parts inventory / urgency level) |
| Medium term | Supply chain risk early warning (supplier delivery cycles / logistics status), production scheduling suggestions (capacity / delivery dates) |
| Long term | Integrate real industrial protocols (OPC-UA / Modbus), vector knowledge base (ChromaDB), multimodality (on-site photos / voice) |

---

## 3. Open-source / Reuse Contributions

- Full-stack open source (MIT License), with complete code / documentation / migration scripts
- Reusable components: the tool layer (`tools.py`), RAG knowledge base (`knowledge_base.py`) and Agent orchestration (`agent_service.py`) can each be extracted and reused independently
- Simulated data + WPF device simulator + `check_agent.py` pre-check script let judges reproduce at zero cost
- CI smoke test script (`scripts/ci-smoke.sh`)

---

*This solution is submission material for the "Boundless Agents" track of the GOAI World AI Open Source Competition; the organizing committee's requirements shall prevail.*
