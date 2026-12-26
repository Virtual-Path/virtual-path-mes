<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/brand/logo-dark.png" />
  <source media="(prefers-color-scheme: light)" srcset="docs/brand/logo.png" />
  <img src="docs/brand/logo.png" alt="Virtual Path MES" width="260" />
</picture>

**面向离散制造业的开源 MES —— 3D 数字孪生、AI Agent 与中英文双语运营，一个平台全部具备。**

[![Download v1.1.1](https://img.shields.io/badge/Download-v1.1.1-0A84FF?style=for-the-badge&logo=github&logoColor=white)](https://github.com/Virtual-Path/virtual-path-mes/releases/latest)
[![License MIT](https://img.shields.io/badge/License-MIT-3DA639?style=for-the-badge&logo=opensourceinitiative&logoColor=white)](LICENSE)
[![快速开始](https://img.shields.io/badge/%E5%BF%AB%E9%80%9F%E5%BC%80%E5%A7%8B-5_%E5%88%86%E9%92%9F-161B22?style=for-the-badge&logo=readme&logoColor=white)](#快速开始)
[![路线图](https://img.shields.io/badge/%E8%B7%AF%E7%BA%BF%E5%9B%BE-v1.2.0_%7C_v1.3.0-0A84FF?style=for-the-badge&logo=githubprojects&logoColor=white)](docs/ROADMAP.zh-CN.md)
[![Good First Issues](https://img.shields.io/badge/Good_First_Issues-%E5%8F%82%E4%B8%8E%E8%B4%A1%E7%8C%AE-7057FF?style=for-the-badge&logo=github&logoColor=white)](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue)

[English](README.md) · **简体中文**

<img src="docs/screenshots/demo.gif" alt="Virtual Path MES 动态演示：工作台、3D 数字孪生、APS 排产看板、AI 生产助理与 EN / 中文即时切换" width="880" />

<sub>产品动态演示 —— 工作台、3D 数字孪生、APS 排产看板、AI 生产助理与 EN / 中文即时切换</sub>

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

[快速开始](#快速开始) · [核心能力](#核心能力) · [系统架构](#系统架构) · [界面预览](#界面预览) · [路线图](docs/ROADMAP.zh-CN.md) · [文档](#文档)

</div>

---

## 项目简介

**Virtual Path MES** 是一款面向离散制造业的开源云原生制造执行系统。平台通过事件驱动的微服务架构，将车间设备与生产管理打通，并以实时 3D 数字孪生和大模型驱动的 AI Agent 覆盖「查询—诊断—执行」全链路。

系统原生支持 **简体中文 / English** 双语：所有页面、弹窗、图表、Element Plus 组件与 AI 回复都随当前界面语言实时切换，无需刷新页面。

| 2000+ | 10000+/s | 6 | 95% | 2 | AI Agent |
|:---:|:---:|:---:|:---:|:---:|:---:|
| 设备并发连接 | MQTT / Kafka 吞吐 | Java 微服务 | 质量预测准确率 | 内置语言 | 工具调用助理 |

---

## 核心能力

| 能力模块 | 说明 |
| --- | --- |
| **生产管理** | 工单全生命周期 —— 创建、下发、开工、报工、审核/驳回、完成与关闭；支持自动编号、报工审核流、产品/BOM 关联、按 BOM 需求领料与退料并自动记账库存、完工成品自动入库，以及 APS 生产调度看板（拖拽 / 拉伸 / 冻结 / 释放 / 冲突检测 / 变更日志） |
| **库存与基础数据** | 物料 / BOM 主数据、多仓库批次库存与锁定数量、库存中心（库存总览、低库存预警、库存流水）、生产线 / 工位、排产班次与工作日历，以及设备主数据维护 |
| **工艺与路线** | 工艺模板版本管理、工序步骤、参数定义与服务端参数校验；支持发布 / 复制 / 历史维护 |
| **质量与追溯** | 质检记录（IPQC / FQC / OQC 及历史类型）、待检 / 合格 / 不合格 / 返工流转、报工不良自动生成质检记录、SN 正向追溯，以及基于 Western Electric 规则与过程能力指数的 SPC 统计过程控制 |
| **工业物联网与 3D 孪生** | .NET 8 网关支持 MQTT（EMQX）以及内置 Modbus TCP / OPC UA / SECS-GEM（HSMS-SS）协议适配器并统一转发 Kafka，WebSocket 实时推送，InfluxDB 存储历史时序；Three.js 构建 3D 工厂与设备数字孪生，实时展示状态 / 转速 / 温度 / 利用率 |
| **报警中心** | 设备状态变化自动创建与解除报警，分级告警、确认 / 解决 / 删除 / CSV 导出，级别与时段分布图表，支持 AI 根因分析 |
| **AI 生产助理** | FastAPI 推理服务内置 LightGBM / XGBoost 模型（支持 ONNX 部署），GLM-4 Function Calling Agent、RAG 设备手册检索、会话历史、写操作确认令牌，并为各业务页面提供场景化助理 |
| **智能工作台** | 系统健康条、实时 KPI 卡片、AI 生产智能洞察、可交互 3D 工厂总览、设备转速对比、状态分布与设备横向状态条一屏呈现 |
| **企业级安全** | JWT 鉴权 + 共享 Redis Token 黑名单、RBAC 菜单与按钮级权限、网关限流与 CORS 白名单、密码策略与 BCrypt 加密、AI 写操作二次确认令牌 |
| **系统设置** | 账号级个人偏好同步至 `/auth/settings`：语言、暗/亮主题、紧凑模式、动效、工单与报工规则、设备阈值、质检默认值、通知开关、自动刷新、数据保留与日志级别 |
| **国际化** | 基于 `vue-i18n` 的完整中英文界面，1700+ 翻译词条；登录页与系统设置均可即时切换语言；Element Plus 语言包、页面标题与 AI 提示词同步适配 |
| **开发者体验** | 零依赖跨平台启动器（`npm run dev`）、自动生成 `.env` 密钥、Docker 基础设施编排、一键初始化数据库与幂等 `V*.sql` 迁移、CI 构建 + 冒烟测试 |

---

## 界面预览

> 以下截图截取自 **Virtual Path MES v1.1.0** —— 英文界面、暗色主题与真实演示数据。

<table>
<tr>
<td width="50%" valign="top">
<img src="docs/screenshots/dashboard.jpg" alt="生产工作台 — 3D 工厂总览与 AI 生产洞察" width="100%" />
<br /><b>生产工作台</b><br />
<sub>系统健康监控、KPI 卡片、AI 生产智能洞察、3D 工厂总览与实时设备状态条。</sub>
</td>
<td width="50%" valign="top">
<img src="docs/screenshots/device-monitor.jpg" alt="设备监控 — 3D 数字孪生" width="100%" />
<br /><b>3D 设备数字孪生</b><br />
<sub>Three.js 车间场景实时映射设备状态，内置性能趋势、状态分布与告警浮层。</sub>
</td>
</tr>
<tr>
<td width="50%" valign="top">
<img src="docs/screenshots/ai-assistant.jpg" alt="AI 生产助理" width="100%" />
<br /><b>AI 生产助理</b><br />
<sub>自然语言对话 + 工具调用能力，内置智能场景与中英文回复。</sub>
</td>
<td width="50%" valign="top">
<img src="docs/screenshots/planning-board.jpg" alt="APS 生产调度看板" width="100%" />
<br /><b>APS 生产调度看板</b><br />
<sub>按设备与工单分泳道展示甘特排程，支持拖拽排产、自动排程、冻结 / 释放与冲突检测。</sub>
</td>
</tr>
<tr>
<td width="50%" valign="top">
<img src="docs/screenshots/work-orders.jpg" alt="工单管理" width="100%" />
<br /><b>工单管理</b><br />
<sub>卡片式工单列表，展示优先级、进度、计划时间窗，支持报工审核与 AI 指令。</sub>
</td>
<td width="50%" valign="top">
<img src="docs/screenshots/quality.jpg" alt="质量管理" width="100%" />
<br /><b>质量管理</b><br />
<sub>质检记录卡片、缺陷标记、SN 追溯、SPC 分析与质量异常通知。</sub>
</td>
</tr>
<tr>
<td width="50%" valign="top">
<img src="docs/screenshots/alarm-center.jpg" alt="报警管理中心" width="100%" />
<br /><b>报警管理中心</b><br />
<sub>活跃报警清单、级别与时段统计、确认 / 解决、CSV 导出与 AI 报警分析。</sub>
</td>
<td width="50%" valign="top">
<img src="docs/screenshots/settings.jpg" alt="系统设置 — 语言与外观" width="100%" />
<br /><b>系统设置与国际化</b><br />
<sub>English / 中文即时切换、主题模式预览、界面密度、动效及生产 / 设备 / 质量 / 通知 / 数据偏好。</sub>
</td>
</tr>
</table>

---

## 系统架构

```mermaid
flowchart TB
    subgraph UI["展示层"]
        direction LR
        FE1["Vue 3 + TypeScript<br/>Vite + Pinia"]
        FE2["Element Plus<br/>vue-i18n EN / 中文"]
        FE3["ECharts<br/>可视化图表"]
        FE4["Three.js<br/>3D 数字孪生"]
    end

    G["API 网关 :9090<br/>Spring Cloud Gateway<br/>JWT · 路由 · 限流 · CORS"]

    subgraph MS["微服务层"]
        A["认证服务 :8081<br/>JWT · RBAC · 个人设置"]
        W["工单服务 :8082<br/>工单 · APS · 报工"]
        P["工艺服务 :8083<br/>模板 · 工序 · 参数"]
        Q["质量服务 :8084<br/>质检 · 追溯 · SPC"]
        D["看板服务 :8085<br/>设备 · OEE · WebSocket · 报警"]
        AI["AI 服务 :8087<br/>FastAPI · 预测 · Agent · RAG"]
    end

    subgraph DATA["数据与消息层"]
        DB[("MySQL 8.0")]
        RD[("Redis 7")]
        IDB[("InfluxDB 2.7")]
        KF["Kafka + Zookeeper"]
        MQ["EMQX MQTT Broker"]
    end

    subgraph EDGE["设备接入层"]
        GW[".NET 8 设备网关 :5000<br/>MQTT · Modbus TCP · OPC UA · SECS/GEM → Kafka"]
        DEV["CNC · PLC · 机器人 · 传感器"]
        SIM["WPF 设备模拟器"]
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

    A -.->|"Token 黑名单"| RD
    W -.->|"工单序号锁"| RD
    D -.->|"设备状态缓存"| RD
    AI -.->|"会话缓存"| RD

    D -->|"时序遥测"| IDB
    D <==>|"设备事件"| KF

    DEV -->|"MQTT"| MQ
    SIM -->|"HTTP / MQTT"| MQ
    MQ -->|"订阅推送"| GW
    GW -->|"消息转发"| KF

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

### 技术栈

| 层级 | 技术选型 |
| --- | --- |
| **前端** | Vue 3.5 · TypeScript 5.9 · Vite 6 · Pinia · Vue Router · Element Plus 2.14 · ECharts 6 · Three.js 0.187 · vue-i18n 11 |
| **后端** | Java 17 · Spring Boot 3.3.13 · Spring Cloud 2023.0.6 · Spring Cloud Gateway · MyBatis-Plus 3.5.19 · Knife4j |
| **数据与消息** | MySQL 8.0 · Redis 7 · InfluxDB 2.7 · Kafka 7.5 · Zookeeper · EMQX 5.8 |
| **AI 服务** | Python 3.12 · FastAPI 0.115 · LightGBM 4.5 · XGBoost 2.1 · ONNX Runtime · GLM-4 Function Calling · RAG（TF-IDF） |
| **设备接入** | .NET 8 · MQTT · Modbus TCP · OPC UA · SECS/GEM（HSMS-SS）· Kafka · WPF 设备模拟器 |
| **DevOps** | Docker Compose · GitHub Actions CI · 跨平台 Node.js 开发启动器 |

---

## 核心模块

| 模块 | 端口 | 职责 |
| --- | :---: | --- |
| `mes-gateway` | `9090` | 统一 API 网关 —— 路由、JWT 校验、CORS 白名单、限流 |
| `mes-auth` | `8081` | 登录、JWT 签发、Redis Token 黑名单、RBAC 用户 / 角色 / 菜单 / 权限、个人资料与设置 |
| `mes-workorder` | `8082` | 工单、报工审核与结单、APS 排产看板、调度日志与冲突检测 |
| `mes-process` | `8083` | 工艺模板、工序步骤、参数定义、参数校验与发布 |
| `mes-quality` | `8084` | 质检记录、合格 / 不合格 / 返工、质量追溯与 SPC 分析 |
| `mes-dashboard` | `8085` | 设备状态、WebSocket 推送、时序历史、报警中心、BOM / 物料 / 生产线 / 工位、OEE 报表 |
| `mes-ai-service` | `8087` | 故障 / 质量 / 产能 / 能耗预测、SPC、LLM 对话、AI Agent 工具调用与知识库 |
| `mes-device-gateway` | `5000` | .NET 8 设备网关：MQTT 订阅 + Modbus TCP / OPC UA / SECS-GEM 适配器 → Kafka 转发，内置可复用边缘配置模板 |
| `mes-frontend` | `3000` | Vue 3 单页应用，内置 3D 数字孪生与中英文双语界面 |
| `mes-device-simulator-wpf` | — | Windows WPF 设备模拟器：批量设备、场景预设、实时曲线、HTTP / MQTT 上报与本地 Modbus TCP / HSMS-SS 协议端点 |

<details>
<summary><b>项目结构</b></summary>

```text
virtual-path-mes/
├── docs/                           # 开发 / 部署 / 数据库文档、路线图、更新日志、品牌资产与截图
├── mes-common/                     # 公共实体、安全、JWT、异常处理、MyBatis 配置
├── mes-gateway/                    # API 网关 (9090)
├── mes-auth/                       # 认证与权限服务 (8081)
├── mes-workorder/                  # 工单、报工与 APS 排产 (8082)
├── mes-process/                    # 工艺模板、工序与参数 (8083)
├── mes-quality/                    # 质检、追溯与 SPC (8084)
├── mes-dashboard/                  # 设备、报警、BOM、物料、OEE 与 WebSocket (8085)
├── mes-ai-service/                 # FastAPI 预测、LLM 与 AI Agent 服务 (8087)
├── mes-device-gateway/             # .NET 8 设备网关：MQTT + Modbus TCP / OPC UA / SECS-GEM → Kafka (5000)
├── mes-device-simulator-wpf/       # WPF 设备模拟器 + 抽取的模拟核心（含 Modbus / HSMS 端点）
├── mes-frontend/                   # Vue 3 + TypeScript 前端 (3000)
│   └── src/i18n/                   # vue-i18n 初始化与英文词典
├── sql/                            # init.sql + 幂等 V*.sql 迁移脚本（至 V21）
├── scripts/                        # 跨平台开发启动器、无头模拟器、文档检查器与 CI 冒烟脚本
├── infra/                          # EMQX 认证/ACL 配置与 Docker 镜像加速示例
├── .github/                        # CI、CodeQL、Issue / PR 模板
├── docker-compose.yml              # 基础设施：MySQL、Redis、InfluxDB、Kafka、EMQX
├── docker-compose.dev.yml          # Java 微服务容器化叠加编排
├── docker-compose.prod.yml         # AI 服务与前端生产叠加编排
├── package.json                    # `npm run dev:*` 脚本入口
└── Makefile                        # 传统 Unix 快捷命令
```

</details>

---

## 快速开始

### 环境要求

| 工具 | 版本 | 用途 |
| --- | --- | --- |
| Docker | 24+（含 Compose v2） | MySQL / Redis / InfluxDB / Kafka / EMQX |
| JDK | 17+ | Java 微服务 |
| Maven | 3.9+ | 后端构建 |
| Node.js | 22 LTS（兼容 20+） | 前端与开发启动器 |
| Python | 3.12+ | AI 服务（可选） |
| .NET SDK | 8.0+ | 设备网关与模拟器（可选） |

> **安全优先**：项目不内置任何默认密钥。请将 `.env.example` 复制为 `.env`，并提供
> `JWT_SECRET`（至少 32 位）、`MYSQL_ROOT_PASSWORD`、`REDIS_PASSWORD`、`INFLUXDB_ADMIN_PASSWORD`、
> `INFLUXDB_TOKEN`、`EMQX_DEFAULT_PASSWORD`、`MQTT_GATEWAY_PASSWORD` 与 `MQTT_DEVICE_PASSWORD`。`npm run dev:init` 会自动生成强随机本地密钥。
> 生产环境请通过环境变量或密钥管理服务注入。公开自助注册默认关闭（`AUTH_REGISTRATION_ENABLED=false`）。

### 一键启动（推荐）

需要 **Node.js 20+、Docker、JDK 17+、Maven 3.9+**；Python 与 .NET 为可选项，可用 `--no-ai` / `--no-gateway` 跳过。

```bash
# ①（可选）检查环境并生成带随机本地密钥的 .env
npm run dev:doctor
npm run dev:init

# ② 一键启动：Docker 基础设施 → 数据库初始化 → Java 服务 → AI → 设备网关 → 前端
npm run dev

# ③ 日常开发命令
npm run dev:status              # 查看进程、健康检查与容器状态
npm run dev:logs -- gateway -f  # 跟踪单个服务日志
npm run dev:restart             # 重启应用进程（保留基础设施）
npm run dev:restart -- --build  # 重新编译后端后重启
npm run dev:stop                # 停止应用进程
npm run dev:down                # 停止应用进程并关闭基础设施
```

`npm run dev` 会自动完成：

- 若缺少 `.env`，从 `.env.example` 生成并填充随机密钥
- 启动基础设施容器并等待健康检查通过
- 全新数据库自动执行 `sql/init.sql`，并按版本顺序应用 `sql/V*.sql` 迁移
- 按需构建后端 / 网关 / 前端，并在后台启动全部服务
- 日志统一写入 `logs/dev/<service>.log`，PID 与状态写入 `var/dev/`

前端默认地址为 `http://localhost:3000`；若端口被占用会自动顺延（可通过 `FRONTEND_PORT=3001` 或 `npm run dev -- --frontend-port 3001` 指定）。

### 手动启动（备选）

```bash
# ① 编译后端
mvn clean package -DskipTests

# ② 启动基础设施
docker compose up -d

# ③ 启动 Java 服务（JWT_SECRET 需保持一致；本地服务会自动读取根目录 .env）
export JWT_SECRET=your-jwt-secret-at-least-32-chars-long
java -jar mes-auth/target/mes-auth-1.0.0-SNAPSHOT.jar
java -jar mes-workorder/target/mes-workorder-1.0.0-SNAPSHOT.jar
java -jar mes-process/target/mes-process-1.0.0-SNAPSHOT.jar
java -jar mes-quality/target/mes-quality-1.0.0-SNAPSHOT.jar
java -jar mes-dashboard/target/mes-dashboard-1.0.0-SNAPSHOT.jar
java -jar mes-gateway/target/mes-gateway-1.0.0-SNAPSHOT.jar

# ④ 启动 .NET 设备网关
cd mes-device-gateway/src/MesDeviceGateway && dotnet run

# ⑤ 启动前端
cd mes-frontend && npm install && npm run dev
```

### API 快速体验

```bash
# 通过网关登录（端口 9090）
curl -X POST http://localhost:9090/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username": "admin", "password": "admin123"}'

# 携带 JWT 查询工单分页
curl "http://localhost:9090/api/workorder/page?current=1&size=10" \
  -H "Authorization: Bearer <token>"
```

---

## 访问地址与演示账号

| 服务 | 地址 | 说明 |
| --- | --- | --- |
| **Web 前端** | http://localhost:3000 | Vue 3 应用（中文 / English） |
| API 网关 | http://localhost:9090 | Spring Cloud Gateway |
| 认证服务 | http://localhost:8081/doc.html | Knife4j 接口文档 |
| 工单服务 | http://localhost:8082/doc.html | Knife4j 接口文档 |
| 工艺服务 | http://localhost:8083/doc.html | Knife4j 接口文档 |
| 质量服务 | http://localhost:8084/doc.html | Knife4j 接口文档 |
| 看板服务 | http://localhost:8085/doc.html | Knife4j 接口文档 |
| AI 服务 | http://localhost:8087/docs | FastAPI Swagger UI（默认关闭，需设置 `AI_ENABLE_DOCS=true` 并携带 JWT 访问） |
| 设备网关 | http://localhost:5000 | ASP.NET Core |
| MySQL | `127.0.0.1:3306` | root / `.env` 中 `MYSQL_ROOT_PASSWORD` |
| Redis | `127.0.0.1:6379` | `.env` 中 `REDIS_PASSWORD` |
| EMQX 控制台 | http://localhost:18083 | admin / `.env` 中 `EMQX_DEFAULT_PASSWORD` |
| MQTT (EMQX) | `127.0.0.1:1883` | 已启用认证的 MQTT Broker（默认仅回环监听，局域网/TLS 接入见部署文档） |

| 系统 | 账号 | 密码 | 说明 |
| --- | --- | --- | --- |
| Web 前端 | `admin` | `admin123` | 演示账号，首次部署请立即修改 |
| EMQX | `admin` | `.env` 中 `EMQX_DEFAULT_PASSWORD` | MQTT Broker 控制台 |
| MQTT 设备网关 | `mes-gateway` | `.env` 中 `MQTT_GATEWAY_PASSWORD` | 仅订阅账号（`mes/device/+/data`、`mes/device/+/status`） |
| MQTT 设备/模拟器 | `mes-device` | `.env` 中 `MQTT_DEVICE_PASSWORD` | 仅发布账号（`mes/device/+/data`、`mes/device/+/status`） |

**内置角色**（菜单与按钮权限由角色 / 权限码控制）：

| 角色 | `role_code` | 权限范围 |
| --- | --- | --- |
| 超级管理员 | `ADMIN` | 全部菜单与操作权限 |
| 生产主管 | `MANAGER` | 生产管理、排产、报表、基础数据、库存与告警 |
| 生产员工 | `USER` | 基础车间操作与基础数据查看 |
| 质检员 | `QC` | 质量检验、追溯与基础数据查看 |
| 设备工程师 | `ENGINEER` | 设备监控、维护、基础数据与库存查看 |

<details>
<summary><b>安全说明</b></summary>

- 所有业务接口统一由网关进行 JWT 鉴权（CORS 白名单可通过 `CORS_ALLOWED_ORIGINS` 配置）；JWT 携带 `tokenVersion`，网关、Java 服务与 AI 服务实时校验账号状态、删除标记与 Token 版本，改密、重置密码、角色变更与禁用会立即吊销此前全部 Token
- 公开自助注册默认关闭（`AUTH_REGISTRATION_ENABLED=false`），由管理员通过受校验的用户管理接口创建账号
- WebSocket 经网关 `/api/ws/**` 接入，支持 `Sec-WebSocket-Protocol` 传递 Token（兼容 `?token=`）
- 登出 Token 写入共享 Redis 黑名单，AI 服务同样校验；Redis 不可用时黑名单校验默认 fail-closed
- 看板、设备/告警、报表、基础数据与库存读接口要求显式权限（`dashboard`、`device:view`、`report:view`、`basic:view`、`inventory:view`）；写操作受 `@RequirePermission` / `@RequireRole` 保护；用户密码使用 BCrypt 加密，管理员建号/重置密码同样执行服务端密码强度策略
- MQTT 强制认证并采用默认拒绝 ACL（禁止匿名访问）；1883 端口默认仅绑定 `127.0.0.1`，局域网接入需显式设置 `MQTT_BIND_ADDRESS=0.0.0.0` 并启用 TLS/防火墙控制
- AI 服务默认仅绑定 `127.0.0.1`，全部接口实时校验账号状态与后端 RBAC 权限码，并通过用户 JWT 调用后端 API 读取业务数据
- AI Agent 变更类工具要求一次性确认令牌，绑定用户、工具、参数与有效期；模型使用 ONNX 格式，Pickle 回退默认禁用
- 登录接口限流、nginx 安全响应头（CSP、X-Frame-Options、nosniff、Referrer-Policy、Permissions-Policy），数据库与中间件口令、JWT 密钥均通过 `.env` / 环境变量注入

</details>

---

## 原生双语国际化

Virtual Path MES 从架构层面支持 **简体中文** 与 **English** 双语。

- **即时切换** —— 登录页或「系统设置 → 外观 → 语言」均可切换，整个界面实时更新，无需刷新
- **完整覆盖** —— 导航、工作台、3D 孪生标签、图表、表格、弹窗、校验、通知、导出内容与接口错误提示
- **Element Plus 同步** —— 分页、日期选择器等内置组件随应用语言一起切换
- **AI 回复跟随语言** —— 每次请求携带 `Accept-Language`，AI 洞察、设备建议、报警分析与 AI Agent 均自动选择对应语言提示词并注入语言指令
- **账号级持久化** —— 语言偏好写入本地缓存、保存到 `/auth/settings`，下次访问自动恢复
- **词典易于维护** —— 以中文原文为 key，英文词典按业务模块存放于 `mes-frontend/src/i18n/locales/en-US/`，缺失自动回退中文

<table>
<tr>
<td width="55%" valign="middle">

### 品牌视觉

Virtual Path 品牌徽记是一个 45° 切角铭牌，内置三层嵌套箭头 —— 象征 *计划、执行、追溯*；配合由几何线条构建的 `MES` 字标，其中蓝色 **V** 核心与徽记相互呼应。

| 色彩 | 色值 | 用途 |
| --- | :---: | --- |
| **Ink** | `#0A0B0D` | 暗色背景、亮色主题铭牌与文字 |
| **Paper** | `#F2F0E9` | 亮色背景、暗色主题铭牌与文字 |
| **Path Blue** | `#0A84FF` | 路径高亮、强调与链接 |

</td>
<td width="45%" valign="middle">
<img src="docs/screenshots/login.jpg" alt="登录界面" width="100%" />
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
  <sub>完整品牌资产、SVG 源文件、社交预览图与 Sigilgen 场景文件见 <a href="docs/brand/README.zh-CN.md"><code>docs/brand/</code></a></sub>
</p>

---

## 路线图与新手任务

| 资源 | 说明 |
| --- | --- |
| [路线图](docs/ROADMAP.zh-CN.md) | v1.2.0 与 v1.3.0 里程碑、主题与进展 |
| [公开路线图 Issue](https://github.com/Virtual-Path/virtual-path-mes/issues/78) | 置顶的总览索引，关联全部路线图议题 |
| [v1.2.0 里程碑](https://github.com/Virtual-Path/virtual-path-mes/milestone/1) | 车间体验、分析能力与开发者生态 |
| [v1.3.0 里程碑](https://github.com/Virtual-Path/virtual-path-mes/milestone/2) | 企业集成、可观测性与 AI 运维 |
| [Good First Issues](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) | 适合新贡献者的小型任务，含清晰验收标准 |
| [Help Wanted](https://github.com/Virtual-Path/virtual-path-mes/labels/help%20wanted) | 维护者欢迎社区参与的任务 |

新手可以从 [`good first issue`](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) 标签开始；每个 Issue 均包含背景、验收标准与参考文件。

---

## 文档

| 文档 | 说明 |
| --- | --- |
| [文档中心](docs/README.zh-CN.md) | 全部项目文档与模块 README 入口 |
| [路线图](docs/ROADMAP.zh-CN.md) | 公开路线图、里程碑与新手任务 |
| [开发指南](docs/DEVELOPMENT.zh-CN.md) | 本地环境、架构约定、接口调试与端口说明 |
| [前端指南](docs/FRONTEND.zh-CN.md) | 前端架构、路由、权限、状态管理、主题与 i18n 流程 |
| [设备连接指南](docs/DEVICE_CONNECTIVITY.zh-CN.md) | 工业协议适配器（Modbus TCP / OPC UA / SECS-GEM）、配置参考、边缘模板与 WPF 模拟器测试 |
| [集成架构方案](docs/INTEGRATION_ARCHITECTURE.zh-CN.md) | 集成模块化方案：契约、事件信封、连接器边界、安全与分阶段路线 |
| [集成契约](contracts/README.zh-CN.md) | JSON Schema 事件信封、设备遥测/状态负载契约、示例与契约测试 |
| [限定范围的 API 令牌](docs/API_TOKENS.zh-CN.md) | API 令牌格式、scopes、管理员接口 / 界面、网关 / 服务 / AI 校验与安全检查清单 |
| [审计日志](docs/AUDIT_LOG.zh-CN.md) | 结构化审计日志、管理员查询/导出接口与界面、保留策略 |
| [Webhook 与 Outbox](docs/WEBHOOKS.zh-CN.md) | Outbox、Webhook 订阅、HMAC 签名、重试/死信与重放 |
| [SSO / OIDC](docs/SSO_OIDC.zh-CN.md) | 通用 OIDC 单点登录配置与身份映射 |
| [AI 运营](docs/AI_OPERATIONS.zh-CN.md) | 可插拔 LLM 提供商、异常/RUL、预测性维护、知识库、指标与评估 |
| [可观测性](docs/OBSERVABILITY.zh-CN.md) | Prometheus 指标、OpenTelemetry 链路、Prometheus/Grafana 仪表盘 |
| [高可用部署](docs/HA_DEPLOYMENT.zh-CN.md) | Kubernetes 高可用参考拓扑与 Helm Chart（`deploy/helm/virtual-path-mes`） |
| [部署文档](docs/DEPLOYMENT.zh-CN.md) | Docker Compose 部署、环境变量与生产检查清单 |
| [数据库设计](docs/DATABASE.zh-CN.md) | 表结构、ER 关系、初始化与迁移脚本 |
| [更新日志](docs/CHANGELOG.zh-CN.md) | 完整版本历史（当前版本 **v1.1.1**） |
| [品牌规范](docs/brand/README.zh-CN.md) | Logo 设计理念、色彩、字体、社交预览图与资产生成方式 |
| [贡献指南](CONTRIBUTING.zh-CN.md) | 贡献流程、代码规范、本地检查与 PR 清单 |
| [支持指南](SUPPORT.zh-CN.md) | 获取帮助、诊断命令、Bug 反馈内容与支持版本 |
| [安全策略](SECURITY.zh-CN.md) | 支持版本、私密漏洞报告与协同披露 |
| [行为准则](CODE_OF_CONDUCT.zh-CN.md) | 社区协作规范 |

各模块 README：[`mes-common`](mes-common/README.zh-CN.md)、[`mes-gateway`](mes-gateway/README.zh-CN.md)、[`mes-auth`](mes-auth/README.zh-CN.md)、[`mes-workorder`](mes-workorder/README.zh-CN.md)、[`mes-process`](mes-process/README.zh-CN.md)、[`mes-quality`](mes-quality/README.zh-CN.md)、[`mes-dashboard`](mes-dashboard/README.zh-CN.md)、[`mes-ai-service`](mes-ai-service/README.zh-CN.md)、[`mes-frontend`](mes-frontend/README.zh-CN.md)、[`mes-device-gateway`](mes-device-gateway/README.zh-CN.md)、[`mes-device-simulator-wpf`](mes-device-simulator-wpf/README.zh-CN.md)、[`sql`](sql/README.zh-CN.md)、[`scripts`](scripts/README.zh-CN.md)。

---

## 贡献者

感谢以下为项目贡献代码、测试、文档与问题反馈的开发者：

- **xianshi3** —— 项目创建者与维护者
- **NeonKern3l** —— 前端单元测试：看板数据规范化（[#79](https://github.com/Virtual-Path/virtual-path-mes/pull/79)）与 i18n 辅助函数（[#94](https://github.com/Virtual-Path/virtual-path-mes/pull/94)）

依赖更新由 Dependabot Pull Request #80、#82、#83、#85、#87、#89、#90、#91 合并。

---

## 参与贡献

欢迎任何形式的贡献 —— 缺陷修复、功能开发、文档完善、翻译改进与设备适配器。

1. **Fork** 仓库并从 `master` 拉取分支
2. **选择任务** —— 从 [Good First Issues](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) 或 [路线图](docs/ROADMAP.zh-CN.md) 开始
3. **编码**，遵循 [贡献指南](CONTRIBUTING.zh-CN.md) 与现有项目规范
4. **本地验证**：
   ```bash
   # 文档
   npm run docs:check
   # 前端
   cd mes-frontend && npm run lint:check && npm run type-check && npm test && npm run build
   # 后端
   mvn test
   ```
5. **提交** Pull Request，并按模板说明变更内容

[提交缺陷](https://github.com/Virtual-Path/virtual-path-mes/issues/new/choose) · [功能建议](https://github.com/Virtual-Path/virtual-path-mes/issues/new/choose) · [获取支持](SUPPORT.zh-CN.md) · [报告安全问题](SECURITY.zh-CN.md)

---

## 开源协议

本项目基于 [MIT License](LICENSE) 开源，允许学习、商用与二次开发，请保留版权与许可声明。

---

<div align="center">

**如果 Virtual Path MES 对你有帮助，欢迎给项目点一个 Star，这对团队意义重大。**

<sub>Powered by Spring Cloud · Vue 3 · Three.js · FastAPI · .NET 8 · Event-driven Industrial IoT</sub>

</div>
