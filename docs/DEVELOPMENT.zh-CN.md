[English](DEVELOPMENT.md) | **简体中文**

# Virtual Path MES 开发文档

---

## 1. 项目概述

虚拟路径MES系统 (MES)，基于微服务架构，支持2000+设备并发连接。

### 1.1 项目结构

```
virtual-path-mes/
├── docs/                    # 指南、路线图、数据库、品牌资产与界面截图
├── mes-common/              # 公共模块 (Result, BaseEntity, 安全, 异常处理)
├── mes-gateway/             # API 网关 (9090)
├── mes-auth/                # 认证服务 (8081)
├── mes-workorder/           # 工单与排产服务 (8082)
├── mes-process/             # 工艺服务 (8083)
├── mes-quality/             # 质量服务 (8084)
├── mes-dashboard/           # 看板服务 (8085)
├── mes-device-gateway/      # .NET 设备网关 (5000)
├── mes-ai-service/          # Python AI 服务 (8087)
├── mes-device-simulator-wpf/ # WPF 设备模拟器
├── mes-frontend/            # Vue 3 前端 (3000)
├── sql/                     # init.sql + 幂等 V*.sql 迁移脚本（至 V21）
├── scripts/                 # 跨平台开发启动器、无头模拟器、CI 冒烟脚本与文档检查器
├── infra/                   # EMQX 认证/ACL 配置与 Docker 镜像加速示例
├── .github/                 # CI、CodeQL、Dependabot、Issue / PR 模板
├── docker-compose.yml       # 基础设施配置
├── docker-compose.dev.yml   # Java 服务容器化叠加配置
├── docker-compose.prod.yml  # AI 服务 + 前端生产叠加配置
├── package.json             # `npm run dev:*` 入口
├── Makefile                 # 传统 Unix 快捷命令
└── README.md                # 项目简介
```

### 1.2 技术栈

| 层级 | 技术选型 | 版本 |
|------|----------|------|
| 前端 | Vue 3 + TypeScript + Element Plus + ECharts + Three.js | Vue 3.5 / Vite 6 |
| 后端 | Java 17 + Spring Boot + Spring Cloud + MyBatis-Plus | Spring Boot 3.3.13 / Cloud 2023.0.6 |
| 设备接入 | .NET 8 + MQTT + Modbus TCP + OPC UA + SECS/GEM（HSMS-SS）+ Kafka | .NET 8 |
| AI服务 | Python 3.12 + FastAPI + PyMySQL + LightGBM + XGBoost | FastAPI 0.115 |
| 基础设施 | MySQL 8.0.33 + Redis 7 + Kafka 7.5.0 + EMQX 5.8 | - |

### 1.3 环境配置

敏感信息通过环境变量配置（不提交到 git）。**所有 Java 服务与 AI 服务启动强制要求 `JWT_SECRET`**（长度 ≥ 32 字符，且所有服务必须一致），未设置则启动失败。

**本地开发（推荐）**：Java 服务已内置 `spring.config.import` 自动读取**项目根目录 `.env`**，AI 服务启动时同样加载根目录 `.env`（`mes-ai-service/.env.local` 仅用于单独调试 AI 时覆盖智谱 Key）：

```bash
# 推荐：一键生成 .env（自动填充随机本地密钥）并校验
npm run dev:init
# 也可手动复制模板并逐项填写
cp .env.example .env
# 生成随机密钥示例: openssl rand -base64 48 | tr '+/' '-_' | tr -d '='
```

**生产/容器**：Docker Compose 或系统环境变量注入（优先级高于 `.env`）。

| 环境变量 | 说明 | 默认值 |
|----------|------|--------|
| `JWT_SECRET` | JWT 签名密钥（≥32 字符），**必填**，所有服务一致 | 无（缺失则启动失败） |
| `MYSQL_PASSWORD` | 本地直跑时业务连接 MySQL 的密码（与 root 口令一致） | 由 `.env` / 环境变量提供 |
| `MYSQL_ROOT_PASSWORD` | docker-compose 初始化 MySQL root 密码 | 必填于 `.env` |
| `REDIS_PASSWORD` | Redis 访问口令（容器开启 `--requirepass`） | 必填于 `.env` |
| `INFLUXDB_ADMIN_PASSWORD` | InfluxDB 管理员密码 | 必填于 `.env` |
| `INFLUXDB_TOKEN` | InfluxDB 访问 token（看板服务时序存储） | 必填于 `.env` |
| `EMQX_DEFAULT_PASSWORD` | EMQX 控制台密码 | 必填于 `.env` |
| `MQTT_GATEWAY_PASSWORD` | `mes-gateway` 订阅账号的 MQTT 口令（EMQX 内置数据库认证） | 必填于 `.env` |
| `MQTT_DEVICE_PASSWORD` | `mes-device` 发布账号的 MQTT 口令（设备/模拟器） | 必填于 `.env` |
| `ZHIPU_API_KEY` | 智谱 AI API Key（不填则大模型对话/洞察降级） | 空（可选） |
| `CORS_ALLOWED_ORIGINS` | 网关跨域白名单（逗号分隔） | `http://localhost:3000,http://localhost:5173` |
| `AUTH_REGISTRATION_ENABLED` | 是否开放公开自助注册（默认关闭，由管理员创建账号） | `false` |
| `AI_HOST` / `AI_PORT` | AI 服务监听覆盖（容器内显式设置 `AI_HOST=0.0.0.0`） | `127.0.0.1` / `8087` |
| `AI_CONFIRM_TTL_SECONDS` | AI 变更操作确认令牌有效期（秒） | `300` |
| `AI_ALLOW_PICKLE_MODEL` | ONNX 缺失时是否允许回退 Pickle 模型（不推荐） | `false` |
| `MQTT_BIND_ADDRESS` | EMQX MQTT 1883 宿主机绑定地址；仅局域网设备接入且启用 TLS/防火墙时设为 `0.0.0.0` | `127.0.0.1` |

> **安全提醒**：所有密钥均无内置公开默认值；本地开发由 `npm run dev:init` / `npm run dev` 生成随机值并写入被忽略的 `.env`，生产环境必须通过独立的密钥管理或环境变量注入。
> **旧容器升级**：若本地 MySQL 容器仍使用旧密码，执行 `ALTER USER 'root'@'%' IDENTIFIED BY '<.env 中 MYSQL_ROOT_PASSWORD 的值>';` 或重建容器，保持与 `.env` 一致。

---

## 2. 快速开始

### 2.1 前置条件

| 工具 | 版本 | 说明 |
|------|------|------|
| JDK | 17+ | Java运行环境 |
| Maven | 3.9+ | 项目构建 |
| Node.js | 22 LTS（≥18.18 可运行） | 前端开发 |
| Python | 3.12+ | AI服务运行环境 |
| .NET | 8.0+ | 设备网关运行环境 |
| Docker | 24+ | 基础设施容器（MySQL / Redis / Kafka / EMQX） |

### 2.2 依赖安装

```bash
# Java (项目根目录)
mvn clean install -DskipTests

# Python AI 服务
cd mes-ai-service
pip install -r requirements.txt
```

> **注意**: Python 3.12 需要 `numpy>=2.0`，`requirements.txt` 已放宽版本约束。首次安装需确保 `pymysql` 和 `sniffio` 正确安装。
> **AI 服务鉴权**：AI 服务（FastAPI）除 `/api/v1/health` 外全部接口要求有效 JWT（`Authorization: Bearer <token>`），密钥与 Java 后端一致（`JWT_SECRET` 环境变量）；同时实时校验账号状态、`tokenVersion` 与后端 RBAC 权限码，Agent 工具调用后端 API 时会自动透传用户 token。

### 2.3 启动所有服务（一键，跨平台）

仓库根目录提供零依赖开发启动器 `scripts/dev.mjs`，Windows / macOS / Linux 通用（Node.js ≥ 18.18，推荐 22 LTS，无需 `make`）：

```bash
# 环境检查（Docker / JDK17+ / Maven / Node / 可选 Python + .NET，及端口占用）
npm run dev:doctor

# 生成/补齐 .env（自动填充随机本地密钥；已有值不会被覆盖）
npm run dev:init

# 一键启动：Docker 基础设施 + 数据库自动初始化 + Java 后端 + AI + .NET 设备网关 + 前端
npm run dev
```

启动流程：

1. 读取（或首次从 `.env.example` 生成）`.env` 并校验必填密钥；
2. 启动 Docker 基础设施（MySQL、Redis、InfluxDB、Zookeeper、Kafka、EMQX）并等待全部健康；
3. 若 `mes_db` 为空则自动执行 `sql/init.sql` 与 `sql/V*.sql`（按版本号自然排序，幂等）；已有库不会被重置；
4. 按需构建：检测 Java 源码/构建产物变化执行 `mvn -q -DskipTests package`，检测 `.NET` 源码变化执行 `dotnet build`，`mes-frontend/node_modules` 缺失时执行 `npm ci`；AI 依赖缺失时在 `mes-ai-service/.venv` 安装 `requirements.txt`；
5. 后台启动 6 个 Java 服务、AI 服务、.NET 设备网关与 Vite 前端，并轮询各自健康检查直到就绪；
6. 输出访问地址、默认账号与日志位置。

```bash
npm run dev:status                 # 查看应用进程 / 健康检查 / 容器状态
npm run dev:logs -- gateway -f     # 查看日志；-f 实时跟踪；不加服务名显示全部摘要
npm run dev:restart                # 重启应用（保留基础设施）
npm run dev:restart -- --build     # 强制重新编译后端并重启
npm run dev:stop                   # 停止应用进程（保留 Docker 基础设施）
npm run dev:down                   # 停止应用并关闭基础设施容器
npm run dev:down -- --volumes      # 追加清空 Docker 数据卷（慎用）
npm run dev:build                  # 仅编译 Java 后端 + .NET 设备网关
npm run dev:db -- migrate          # 执行 SQL 增量迁移（init 为全新初始化，会清空业务表）
npm run dev:help                   # 查看全部选项（--no-infra/--no-ai/--no-gateway/--no-frontend 等）
```

> **约定**：应用日志位于 `logs/dev/<service>.log`，进程状态位于 `var/dev/state.json`（均被 `.gitignore` 忽略）。前端默认端口 `3000`，被占用时自动顺延到下一个空闲端口并在输出中提示；也可用 `--frontend-port <N>` 或环境变量 `FRONTEND_PORT` 指定。`.env` 中的随机密钥仅供本地开发使用，生产环境必须独立注入。

### 2.4 单独启动与停止（备选：Makefile / IDE）

Unix 环境仍保留 Makefile 目标；推荐优先使用上面的 `npm run dev:*`：

```bash
make dev          # 等价于 npm run dev
make docker       # 仅启动基础设施
make backend      # 仅编译并启动 Java 后端
make ai           # 仅启动 AI 服务
make frontend     # 仅启动前端
make gateway      # 单独启动 Java 网关（需已构建）
make status       # 查看端口占用
make stop         # 停止 java 进程（按 PID 文件）
make clean        # 清理缓存
```

也可以直接构建后用 IDE 启动各 Spring Boot 服务（根目录 `.env` 会被自动读取）。停止服务时使用 `npm run dev:stop`（跨平台按 PID 树终止）即可。

### 2.5 启动前端

```bash
cd mes-frontend
npm install
npm run dev
```

访问 http://localhost:3000（若端口被占用，Vite 会沿用 3000 后的下一个可用端口；一键启动器会自动选择端口并在终端提示）。

**前端 API 路径约定**：开发环境 `VITE_API_BASE_URL` 为空，浏览器请求由 Vite 代理转发（`/api` → 网关 9090、`/auth` → 8081、`/ai` → AI 服务 8087 等）；生产构建 `VITE_API_BASE_URL=/api`，请求统一走网关（Nginx 需将 `/api` 反向代理到 mes-gateway:9090，并代理 WebSocket `/api/ws/**`）。

---

## 3. 服务端口

| 服务 | 端口 | 说明 |
|------|------|------|
| 前端 | 3000 | Vue 3应用 |
| API网关 | 9090 | Spring Cloud Gateway（JWT 全局鉴权 + CORS 白名单） |
| Auth Service | 8081 | 用户登录与账号管理（公开自助注册默认关闭） |
| 工单服务 | 8082 | 工单管理 |
| 工艺服务 | 8083 | 工艺模板 |
| 质量服务 | 8084 | 质检追溯 |
| 看板服务 | 8085 | OEE/WebSocket |
| AI服务 | 8087 | 质量/产量预测、Agent 助理（默认仅回环监听；容器内设置 `AI_HOST=0.0.0.0`） |
| .NET设备网关 | 5000 | MQTT/Kafka数据接入 |
| 设备模拟器 | - | WPF 桌面客户端（HTTP 客户端 + MQTT 客户端，无监听端口） |
| MySQL | 3306 | 数据库（root / .env 中 MYSQL_ROOT_PASSWORD） |
| Redis | 6379 | 缓存/黑名单/限流/在线心跳/分布式序号 |
| InfluxDB | 8086 | 时序数据库（docker-compose.yml 基础设施，仅绑定 127.0.0.1） |
| MQTT | 1883 | 设备通信（已启用认证 + ACL；默认仅绑定 `127.0.0.1`） |
| Kafka | 9092 | 消息队列 |

> **认证链路**：网关 `JwtAuthGlobalFilter` 对所有请求校验 `Authorization: Bearer <JWT>`（白名单：`/api/auth/login`、默认关闭的 `/api/auth/register`、`/actuator/health`）。Token 必须包含数值型 `tokenVersion` 声明；校验通过后透传 `X-User-Id` / `X-User-Name` / `X-User-Role` 头。各微服务再经 `TokenAuthFilter` 二次校验，实时核对 `sys_user` 中的账号状态、删除标记与 `token_version`，并写入 `UserContext`。业务接口按 `@RequireRole` / `@RequirePermission` 做细粒度鉴权，包含显式读权限（`dashboard`、`device:view`、`report:view`、`basic:view`、`inventory:view`），ADMIN 全量放行。共享 Redis Token 黑名单校验在 Redis 不可用时默认 fail-closed（`mes.security.blacklist.fail-closed=true`）。
>
> **WebSocket**：前端通过网关连接 `ws://localhost:9090/api/ws/dashboard`（开发环境同源），推荐通过 `Sec-WebSocket-Protocol: bearer, <JWT>` 子协议传递令牌（兼容 `?token=<JWT>`），仅 WS 路径生效；网关 `/api/ws/**` 路由转发到看板服务，握手时校验 token/黑名单，未授权连接直接拒绝。生产环境如用 Nginx，需为 `/api/ws/**` 配置 `proxy_set_header Upgrade/Connection`。
>
> **开发直连**：前端可通过 Vite 代理直连各服务（8081-8085），或通过网关（9090）统一路由。网关 `/api/**` 路由使用 StripPrefix=1（去掉 `/api` 前缀后转发），`/api/ai/**` 使用 StripPrefix=2（去掉 `/api/ai` 前缀后转发）。

---

## 4. 默认账号

| 服务 | 用户名 | 密码 |
|------|--------|------|
| 前端登录 | admin | admin123（初始演示口令，首次部署请修改） |
| MySQL (root) | root | .env 中 MYSQL_ROOT_PASSWORD |
| EMQX Dashboard | admin | `.env` 中 `EMQX_DEFAULT_PASSWORD` |
| MQTT 设备网关 | mes-gateway | `.env` 中 `MQTT_GATEWAY_PASSWORD`（仅订阅） |
| MQTT 设备/模拟器 | mes-device | `.env` 中 `MQTT_DEVICE_PASSWORD`（仅发布） |

---

## 5. 模块说明

### 5.1 Java后端模块

| 模块 | 端口 | 职责 |
|------|------|------|
| mes-auth | 8081 | 用户认证、JWT令牌 |
| mes-workorder | 8082 | 工单生命周期、报工 |
| mes-process | 8083 | 工艺模板、参数校验 |
| mes-quality | 8084 | 质检记录、追溯 |
| mes-dashboard | 8085 | 实时看板、OEE |
| mes-gateway | 9090 | API路由、统一认证 |

### 5.2 .NET 设备网关 (mes-device-gateway)

| 组件 | 说明 |
|------|------|
| MqttConsumerService | MQTT 消费服务，支持自动重连 |
| KafkaProducerService | Kafka 生产者，使用 Channel 异步处理 |
| DataCleanseService | MQTT 与工业协议适配器共用的数据清洗、去重与 Kafka 转发 |
| IndustrialAdapterHostedService | 运行配置的 Modbus TCP / OPC UA / SECS-GEM 适配器，支持每适配器独立重连退避 |
| Protocol adapters | Modbus TCP（功能码 01–04）、OPC UA NodeId 读取与 SECS/GEM HSMS-SS S1F3/S1F4 轮询 |
| GatewayConfig | 网关配置类（MQTT / Kafka / Redis / 适配器） |

**技术特点：**
- Channel<T> 高吞吐量消息队列
- MQTT 自动重连机制
- Kafka 幂等生产者
- 可选工业协议适配器由 `Gateway:Adapters` 或 `Gateway:AdapterConfigFile` 驱动；可复用模板位于 `mes-device-gateway/templates/`（详见 [设备连接指南](../docs/DEVICE_CONNECTIVITY.zh-CN.md) 与 [mes-device-gateway README](../mes-device-gateway/README.zh-CN.md)）
- 适配器运行状态接口 `GET http://localhost:5000/api/adapters`
- 健康检查支持
- .NET 测试套件：`dotnet test mes-device-gateway/MesDeviceGateway.sln`

### 5.3 公共模块 (mes-common)

| 类 | 说明 |
|-----|------|
| Result<T> | 统一返回 (code, message, data) |
| PageResult<T> | 分页结果 |
| BaseEntity | 基类实体 (id, createTime, updateTime, deleted) |
| BizException | 业务异常 |
| ErrorCode | 错误码枚举 |
| JwtUtils | JWT 工具类（按密钥长度选择 HS256/384/512；启动校验 `JWT_SECRET` ≥ 32 字符，缺失拒绝启动） |
| TokenAuthFilter | 全局 Token 认证过滤器（白名单 `/auth/login,/auth/register`；校验 `tokenVersion` 与账号实时状态） |
| SecurityInterceptor | 权限校验拦截器（读取 `@RequireRole` / `@RequirePermission`，ADMIN 全量放行） |
| PermissionService | 权限码解析（role_id → sys_role_permission → sys_permission，5 分钟本地缓存） |
| TokenBlacklistChecker / RedisTokenBlacklistChecker | Token 黑名单接口与 Redis 实现（`auth:blacklist:<sha256>`，Redis 不可用时默认 fail-closed，可通过 `mes.security.blacklist.fail-closed` 配置） |
| WebSocketTokenSupport | WebSocket 握手 Token 提取（`Sec-WebSocket-Protocol` / `?token=`，仅 WS 路径生效） |
| UserContext | 请求线程用户上下文（userId / username / role） |
| GlobalExceptionHandler | 全局异常处理（业务异常 400、未认证 401、系统错误 500） |

### 5.4 Redis 使用规范

**通用原则：Redis 不可用时必须优雅降级，禁止阻断主流程。**

| 场景 | Key 设计 | TTL | 实现位置 | 降级策略 |
|------|----------|-----|----------|----------|
| Token 黑名单 | `auth:blacklist:{sha256(token)}` | 剩余有效期 | mes-auth AuthService/JwtAuthFilter | 默认 fail-closed（`mes.security.blacklist.fail-closed=true`） |
| 登录失败锁定 | `auth:fail:{username}` | 900s（5次锁定） | mes-auth AuthService | 跳过计数，不锁定 |
| 工单号序号 | `wo:seq`（INCR） | 永久 | mes-workorder | 降级为毫秒时间戳 |
| 设备在线心跳 | `device:online:{deviceId}` | 90s | .NET 网关 DeviceHeartbeatService | 跳过写入 |
| 分析历史缓存 | `analysis:recent:{user}:{device}`（zset） | 300s | mes-ai-service redis_store | 回查 MySQL |
| LLM 结果缓存 | `llm:cache:{hash}` | 3600s | mes-ai-service redis_store | 直连大模型 |
| LLM 限流 | `ratelimit:llm` | 60s 窗口 | mes-ai-service redis_store | 不限流 |
| 看板数据缓存 | `dashboard:*` | 30s | mes-dashboard | 直查数据库 |
| 工艺模板状态 | `template:status:{id}` | 24h | mes-process | 直查数据库 |
| 设备控制指令 | `device:control:{deviceId}` | 5min | mes-dashboard | 指令直发设备 |

**约定：**
- 所有 key 使用 `模块:业务:标识` 三段式命名，`:` 分隔
- 客户端连接统一设置超时（Java/Python 1s，.NET 1s），禁止无限等待
- 缓存数据写入与删除双写同步（如分析历史保存/删除需同步更新缓存）
- Python 侧统一走 `redis_store.py` 封装，禁止散落裸 Redis 调用

### 5.5 前端页面 (mes-frontend)

| 页面 | 路由 | 功能 |
|------|------|------|
| 登录 | /login | 用户登录 |
| 工作台 | /dashboard | 生产总览、3D 工厂孪生与 AI 洞察 |
| 工单 | /workorder | 工单 CRUD、报工与报工审核 |
| 排产看板 | /planning-board | APS 自动排程、拖拽调度与冲突检测 |
| 工艺 | /process | 工艺模板、工序与参数校验 |
| 质量 | /quality | 质检记录与正向/反向追溯 |
| 设备 | /device | 设备状态监控与 3D 数字孪生 |
| AI 生产助理 | /ai-assistant | AI Agent 对话与可展开的工具调用步骤 |
| 报警中心 | /alarm | 报警查询、确认与解决 |
| 生产报表 | /report | 生产报表与趋势分析 |
| BOM / 物料 | /bom, /material | BOM 与物料主数据 |
| 系统设置 | /settings | 系统设置（外观、生产、通知、数据、关于） |

---

## 6. 数据库表

### 6.1 核心表

| 表名 | 说明 |
|------|------|
| sys_user | 用户表 |
| wo_work_order | 工单表 |
| wo_work_report | 报工记录 |
| proc_template | 工艺模板 |
| proc_parameter | 工艺参数 |
| qms_quality_record | 质检记录 |
| qms_traceability | 追溯数据 |
| dash_device_status | 设备状态 |
| dash_production_stats | 生产统计 |
| dash_oee_data | OEE数据 |

> 全部 45 张表的完整结构、索引与迁移历史见 [DATABASE.zh-CN.md](DATABASE.zh-CN.md)。

---

## 7. API接口

> 除登录/注册外，所有接口需携带 `Authorization: Bearer <token>`（网关统一校验，未带/失效返回 401）。
> 写操作按权限码/角色控制（如 `process:create`、`device:control`、`quality:delete`、ADMIN/MANAGER 角色等），权限码以 `sys_permission` 表为准。
> 文档页面：各服务 `http://localhost:{port}/doc.html`（Knife4j，仅开发/测试环境启用）。

### 7.1 认证服务

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | /auth/login | 用户登录（15 分钟窗口内连续失败 5 次锁定账户 15 分钟） |
| POST | /auth/logout | 用户登出（Token加入黑名单立即失效） |
| POST | /auth/register | 用户注册（默认关闭，仅当 `AUTH_REGISTRATION_ENABLED=true` 时可用） |
| GET | /auth/info | 获取用户信息 |

### 7.2 工单服务

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | /workorder | 创建工单 |
| GET | /workorder/{id} | 工单详情 |
| PUT | /workorder/{id} | 更新工单 |
| POST | /workorder/{id}/issue | 下发工单 |
| POST | /workorder/{id}/start | 开始生产 |
| POST | /workorder/report | 提交报工 |
| GET | /workorder/page | 分页查询 |

### 7.3 看板服务

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | /overview | 生产总览 |
| GET | /devices | 设备状态 |
| GET | /production/today | 今日统计 |
| GET | /oee/calculate | OEE计算 |
| GET | /device/{code}/history | 设备历史时序数据（InfluxDB） |
| POST | /device/batch | 批量创建设备 |
| POST | /device/simulate | 模拟数据上报（模拟器单台） |
| DELETE | /devices/all | 清空全部设备 |

### 7.4 AI 生产助理（mes-ai-service /agent）

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | /api/v1/agent/run | Agent 执行（四阶段编排：任务理解→计划执行→知识增强→结果交付；变更类工具需通过 `confirmed_actions` 携带 HMAC 确认令牌） |
| GET | /api/v1/agent/tools | 可用工具列表（19 个 MES 工具；变更类工具返回 `requires_confirmation`） |
| POST | /api/v1/agent/kb/search | 知识库检索（TF-IDF） |
| POST | /api/v1/agent/conversations | 新建对话 / 列表 / 详情 / 消息 / 删除 |
| POST | /api/v1/agent/analysis | 分析历史 CRUD |

> **Agent 响应结构**: `{success, content, steps(执行步骤), plan(执行计划), report(结构化交付: summary/key_points/tables/recommendations/follow_ups), intent, intent_label}`。
> **多轮交互**: 传入 `session_id` 后，Agent 通过 Redis 记忆上轮设备焦点，指代（如"那台设备"）自动继承。

---

## 8. 消息队列

### 8.1 Kafka主题

| 主题 | 说明 |
|------|------|
| mes-device-data | 设备数据 |
| mes-workorder-event | 工单事件 |
| mes-quality-event | 质量事件 |
| mes-alarm-event | 告警事件 |

### 8.2 MQTT主题

| 主题 | 说明 |
|------|------|
| mes/device/+/data | 设备数据（遥测） |
| mes/device/+/status | 设备状态变更（网关转发至 Kafka `mes-alarm-event`） |
| mes/device/+/control | 控制指令 |

> **模拟器双通道**: WPF 模拟器同时走 HTTP（`POST /api/dashboard/device/simulate`，批量走 `/api/dashboard/device/batch`）与 MQTT（`mes/device/{deviceCode}/data`）。MQTT payload 采用网关协议结构 `{timestamp, dataType, status, data:{temperature, speed, ...}}`。
> **MQTT 认证/ACL**：EMQX 强制用户名口令认证；`mes-gateway` 仅允许订阅 `mes/device/+/data`、`mes/device/+/status`，`mes-device` 仅允许向这两个主题发布，其余操作默认拒绝。1883 端口默认绑定 `127.0.0.1`，局域网设备接入需设置 `MQTT_BIND_ADDRESS=0.0.0.0` 并启用 TLS/防火墙控制。内置数据库用户仅在缺失时从启动 CSV 导入；轮换 MQTT 口令后需以全新匿名卷重建 EMQX（`docker compose up -d --force-recreate --renew-anon-volumes emqx`）。

---

## 9. 注意事项

1. **首次启动**：`npm run dev` 会在全新的 `mes_db` 上自动执行 `sql/init.sql` 与全部 `sql/V*.sql`；手动方式则先执行 `sql/init.sql`，旧库升级按版本号自然顺序执行 `sql/V*.sql`（脚本已幂等，可重复执行）
2. **Docker命令**：Windows使用 `docker compose`（空格）
3. **前端账号**：admin / admin123
4. **AI模型**：示例模型，需真实数据训练后替换
5. **Docker仅运行基础设施**：MySQL、Redis、InfluxDB、Kafka、Zookeeper、EMQX 由 `docker-compose.yml` 统一编排，Java 服务等应用在宿主机直跑（`-f docker-compose.yml -f docker-compose.dev.yml` 提供后端容器化方案）
6. **AI服务端口**：AI 服务使用 8087 端口，已解决与 InfluxDB 的 8086 端口冲突
7. **Docker镜像拉取**：`infra/docker/daemon.json` 已配置可用镜像加速源（daocloud/1panel/rat）；若直连 Docker Hub 超时可自建代理，注意 USTC/163/百度/docker-cn 等源均已停服
8. **设备模拟器**：启动时自动探测 API 网关与 EMQX 地址（失败回退 localhost）；连接 API 后自动加载已有设备，勾选"参与模拟"的复选框可批量选控；数据推送频率、场景、参数自动持久化到 `%APPDATA%/MESDeviceSimulator/config.json`
9. **JWT 密钥**：所有 Java 服务与 AI 服务必须配置一致的 `JWT_SECRET`（≥ 32 字符），缺失则启动失败；严禁使用默认/公开密钥部署生产
10. **密码修改**：管理员在「用户管理」创建/更新/重置用户密码时同样执行服务端密码强度策略并 BCrypt 加密落库；改密、角色或状态变更会递增 `token_version` 并吊销旧 Token；登录不再支持明文兜底
11. **停服命令**：`npm run dev:stop` 依据 `var/dev/state.json` 中的 PID 终止应用进程树（Windows 使用 `taskkill /T /F`，类 Unix 使用进程组信号），保留基础设施；`npm run dev:down` 同时关闭 Docker 容器。仅当安装 `make` 时才可使用 `make stop`（仅处理 Java PID 文件）

---

## 10. 常见问题

### Q1: docker 命令找不到
**A**: 安装 Docker Desktop 并重启电脑

### Q2: 前端无法登录
**A**: 检查数据库是否初始化，确认账号 admin/admin123 存在；再确认各服务 `JWT_SECRET` 环境变量一致（不一致会导致 token 解析失败）

### Q3: 微服务无法启动
**A**: 检查端口占用，确保基础设施服务正常运行；确认已设置 `JWT_SECRET`（缺失或长度 < 32 时服务启动即失败，日志会提示）

### Q4: 生产环境接口 404
**A**: 前端生产构建 `VITE_API_BASE_URL=/api`，请求必须经网关转发（Nginx 将 `/api/**` 代理到 mes-gateway:9090）；若直接部署到子路径，需同步调整 Nginx 与 `CORS_ALLOWED_ORIGINS`

### Q5: WebSocket 连不上
**A**: 前端 WebSocket 走网关 `/api/ws/dashboard?token=<JWT>`；检查网关是否已启动、token 是否有效（过期会 401 拒绝握手）；Nginx 场景需配置 WebSocket Upgrade 头

---

*最后更新：2026-12-22*

---

## 13. 新功能开发说明

### 集成与平台能力

- `mes-auth` 负责审计日志接口/界面（`/auth/audit-log`）、Webhook 订阅与投递 Worker（`/auth/webhook`）、OIDC 登录（`/auth/oidc`）、API 令牌（`/auth/api-token`）与按用户权限覆盖（`/auth/user/{id}/permissions`）；`AuthApplication` 已启用调度以运行审计清理与 Webhook Worker。
- `mes-common` 提供 `AuditService`、`AuditLog`、`OutboxService`、Webhook 实体 / Mapper 与权限覆盖评估。
- `mes-gateway` 在 `GET /api/openapi` 提供统一 OpenAPI 聚合（配置 `mes.openapi.services`）；前端 **API 文档** 页面展示聚合后的接口。
- `mes-workorder` 支持批量操作（`POST /workorder/batch`）与预测性维护建议（`/workorder/maintenance-proposal`）；工单生命周期操作会写入 Outbox 事件。
- `mes-dashboard` 生产报表支持 `day`、`shift`、`workstation`、`workOrder`、`product` 维度；BOM 对比接口为 `GET /dashboard/bom/compare`。
- `mes-ai-service` 支持可插拔 LLM 提供商（`LLM_PROVIDER`）、预测接口 `/api/v1/predictive/anomaly` 与 `/api/v1/predictive/rul`、知识库摄入接口 `/api/v1/agent/kb/documents`、`/metrics`、`/api/v1/metrics` 以及评估工具 `py mes-ai-service/evals/run_eval.py`。
- 设备网关新增示例适配器项目 `MesDeviceGateway.Adapters.Sample` 与 `templates/sample-adapter.json`。

### 前端新增

新增路由：`/operator`（PWA 平板操作员模式 + 扫码 + 离线报工队列）、`/workorder/:id/traveler`（可打印流转单）、`/maintenance`、`/knowledge-base`、`/audit-log`、`/webhook`、`/api-docs`、`/oidc/callback`。组件测试使用轻量 `mountComponent` 辅助函数（`src/test/mount.ts`，Vitest + happy-dom）——示例见 `BarcodeScanner.test.ts` 与 `OperatorView.test.ts`（`npm test`）。执行 `npm run demo:reset` 可重置演示数据。
