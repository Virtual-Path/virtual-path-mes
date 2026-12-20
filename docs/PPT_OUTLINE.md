**English** | [简体中文](PPT_OUTLINE.zh-CN.md)

# Presentation PPT Outline — GOAI Boundless Agents · AI + Industrial Manufacturing

> Recommended length: about 15 slides, so judges can grasp the project quickly in 5-8 minutes. Each slide provides "title / key points / suggested visuals". Review criteria weights: Industry Scenario Value 25% · Agent Capabilities & Task Closed Loop 25% · Product Experience & Demo Completeness 20% · Technical Implementation Depth 15% · Security & Compliance 10% · Open Source & Reuse 5%.

---

## P1 Cover
- Project name: Smart Factory MES System — AI Production Assistant (Equipment Fault Diagnosis Agent)
- Topic: GOAI World AI Open Source Competition · Boundless Agents · AI + Industrial Manufacturing
- Team name / members / date
- Visual: `docs/screenshots/ai-assistant.jpg`

## P2 Pain Point in One Sentence (Industry Scenario Value)
- Discrete workshops have many devices and scattered data: sensors / alarms / work orders / maintenance manuals each operate in silos
- Troubleshooting relies on senior engineers' experience; newcomers ramp up slowly, and anomaly response lags → downtime losses
- One-sentence conclusion: let frontline staff use natural language to complete the "diagnosis + recommended action + work order creation" loop in a single sentence
- Visual: alarm center screenshot or pain-point diagram

## P3 Target Users and Scenarios
- Production team leader (line monitoring and response) / maintenance engineer (troubleshooting and repair) / workshop director (global health)
- Scenario source: CNC / PLC / robot discrete manufacturing workshop (simulated data + WPF device simulator)
- Visual: three-column user cards

## P4 Core Flow (Task Closed Loop, key slide)
- Draw the five-step closed loop "input → intent understanding → task planning → tool calling + knowledge augmentation → result delivery"
- Include a real demo dialogue: "Check whether DEV-003 temperature is high" → health score critical → check alarms → analyze trends → consult manual → recommend creating a work order
- Visual: AI assistant conversation screenshot (including expandable tool-call steps)

## P5 Agent Architecture (Agent Capabilities, key slide)
- Four-stage pipeline: task understanding (rule-based intent + entity) → process orchestration (ReAct loop) → knowledge augmentation (TF-IDF RAG) → result delivery (structured report)
- 19 MES tools + 6 knowledge base documents + Redis conversation focus memory + MySQL conversation history
- Emphasize "not a chatbot": tool-call steps are traceable and results are verifiable
- Visual: architecture flow diagram (a simplified version of the mermaid diagram in the README)

## P6 Tools and Knowledge Augmentation
- Tool taxonomy table: digital twin (health scoring) / alarms / trends / work orders / quality inspection / production scheduling / materials and inventory
- RAG: TF-IDF Chinese retrieval (bigram weighting + title reranking), 6 built-in equipment / quality inspection / work order documents
- Visual: screenshot of tool-call logs or a table

## P7 Multi-turn Interaction and Failure Handling
- Conversation focus memory: inheritance of references such as "that device" (Redis 30min)
- Failure handling: tool timeout 8s / deduplication to prevent repeated calls / automatic knowledge base fallback on failure / rule-based fallback on LLM failure / 100s overall timeout
- Visual: multi-turn conversation screenshot

## P8 Product Form and Demo (Demo Completeness, key slide)
- Entry point: Web "AI Production Assistant" chat interface + 3D digital twin dashboard + alarm center
- Demo video (or live screen recording): walk through the complete "anomaly → diagnosis → work order creation" flow
- Visuals / video: `dashboard.jpg` / `device-monitor.jpg` / recording link

## P9 Technical Approach and Architecture
- Spring Cloud 2023 six microservices + .NET 8 device gateway (MQTT → Kafka, 10,000+ records/s) + Python FastAPI AI
- Three.js digital twin, InfluxDB time series, LightGBM/XGBoost quality prediction
- Visual: overall architecture diagram (README mermaid diagram)

## P10 Model and Data Usage (compliance disclosure, required)
- Models: Zhipu GLM-4-Flash (commercial API, Function Calling) + self-trained LightGBM/XGBoost (open source)
- Data: all simulated data (WPF simulator 5 scenarios + SQL scripts), no real enterprise data
- Replaceability: the Agent layer is decoupled from the model and can switch to open-source models (Qwen, etc.)
- Visual: table

## P11 Security and Compliance Boundaries (required)
- Industrial boundary: does not directly control real devices and does not replace on-site safety decisions; outputs are marked "for auxiliary reference only"
- Data compliance: simulated data, local deployment, JWT + RBAC
- Risk notice: fallback on failure, human confirmation prompted for uncertain results

## P12 Open Source and Reuse Contributions
- MIT full-stack open source; tool layer / RAG / Agent orchestration can be extracted and reused independently
- Simulated data + device simulator + `check_agent.py` pre-check for zero-cost reproduction
- Visual: GitHub repository screenshot / License badge

## P13 Demo Verification Checklist (against Appendix C)
- Can run from scratch (README one-click start + `.env` configuration)
- Complete task chain (input → tool calling → result delivery → verification)
- Sample data and permission description
- Failure / exception branches are explainable
- Outputs are traceable (tool steps + structured report)

## P14 Current Progress and Iteration Plan
- Current: complete runnable frontend and backend demo, 19 tools, 6 knowledge base documents
- Short term (semi-finals): Agent automated tests, work-order assignment suggestions (personnel / spare parts / urgency)
- Medium to long term: supply chain risk early warning, production scheduling suggestions, OPC-UA integration, vector knowledge base, multimodality

## P15 Closing Slide
- One-sentence summary + QR code (repository / demo link) + contact information + "Thank you, judges"

---

## Appendix: Demo Script (for video recording)

| Step | Action | Expected result |
|---|---|---|
| 1 | Log in (admin/admin123) | Enter the production dashboard |
| 2 | Open 3D device monitoring | Device status / health score displayed |
| 3 | Open the AI assistant and enter "Check factory equipment status" | Plant-wide health overview + abnormal devices highlighted in red |
| 4 | Enter "Is DEV-003 temperature high?" | Digital twin data + health score critical |
| 5 | Enter "Why is this happening and how should it be handled?" | Calls alarms + trends + manuals and provides recommended actions |
| 6 | Enter "Then create a repair work order for me" | Multi-turn inheritance of the device code + work order created successfully |

> Recording tips: within 5 minutes, 1024p or higher, add subtitles for key steps, and highlight the differentiator of "visually expandable tool-call steps".
