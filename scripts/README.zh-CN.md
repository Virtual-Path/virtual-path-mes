[English](README.md) | **简体中文**

# scripts — 工具脚本

## dev.mjs

跨平台（Windows / macOS / Linux）本地开发一键启动器，零第三方依赖（仅使用 Node.js 内置模块，Node ≥ 18.18，推荐 22 LTS）。在仓库根目录通过 `npm run dev:*` 或 `node scripts/dev.mjs <命令>` 调用，无需安装 `make`。

```bash
npm run dev              # 启动基础设施 + 6 个 Java 服务 + AI + .NET 设备网关 + 前端
npm run dev:init         # 生成/补齐 .env（自动生成本地随机密钥，不覆盖已有值）
npm run dev:doctor       # 检查工具链、.env 与端口占用
npm run dev:status       # 查看应用进程、健康检查与 Docker 容器状态
npm run dev:logs -- gateway -f   # 查看/跟踪日志（服务别名见下）
npm run dev:stop         # 停止应用进程（保留 Docker 基础设施）
npm run dev:down         # 停止应用并关闭基础设施（追加 -- --volumes 清空数据卷）
npm run dev:restart -- --build   # 强制重编译后重启应用
npm run dev:build        # 单独编译 Java 后端 + .NET 设备网关
npm run dev:db -- init|migrate   # 全新初始化数据库 / 按版本执行 SQL 迁移
```

### 常用服务名

`auth` / `workorder` / `process` / `quality` / `dashboard` / `gateway` / `ai` / `device-gateway` / `frontend`，也接受 `mes-auth` 等模块名。

### 约定与边界

- **密钥安全**：`.env` 永远被 `.gitignore` 忽略。首次 `npm run dev` 或 `npm run dev:init` 会从 `.env.example` 生成 `.env` 并填充随机本地密钥（`JWT_SECRET` ≥ 32 字符、`MQTT_GATEWAY_PASSWORD`、`MQTT_DEVICE_PASSWORD` 等）；仅用于本地开发，生产环境请通过环境变量/密钥管理服务注入。本地直跑会自动把 `MQTT_GATEWAY_PASSWORD` 映射为 .NET 设备网关的 `Gateway__MqttPassword`。
- **运行产物**：日志写入 `logs/dev/<service>.log`，进程状态写入 `var/dev/state.json`，目录均被忽略。
- **后台进程**：`up` 将服务以独立进程启动并重定向日志，打印访问地址后立即返回；停止请用 `npm run dev:stop`（Windows 使用 `taskkill /T` 终止进程树，类 Unix 使用进程组信号）。
- **端口选择**：后端/基础设施使用固定端口（见 `docs/DEVELOPMENT.md`）；前端默认 `3000`，若被占用会自动顺延到下一个空闲端口并提示，也可用 `--frontend-port <N>` 或环境变量 `FRONTEND_PORT` 指定。
- **数据库**：检测到 MySQL 容器健康但 `mes_db` 尚无 `sys_user` 表时，自动执行 `sql/init.sql` 与 `sql/V*.sql`（按版本号自然排序）；已有数据库不会重复初始化，升级请执行 `npm run dev:db -- migrate`。
- **依赖准备**：首次运行会自动 `mvn package -DskipTests`、`dotnet build`、`npm ci`；AI 依赖缺失时自动在 `mes-ai-service/.venv` 创建虚拟环境并安装 `requirements.txt`（可用 `--no-build` 跳过自动构建/安装）。
- **up 选项**：`--no-infra`、`--no-ai`、`--no-gateway`、`--no-frontend`、`--build`、`--no-build`、`--frontend-port N`、`--timeout N`；完整说明见 `npm run dev:help`。

## check-docs.mjs

零依赖文档检查器（`npm run docs:check`），校验：

- 每篇英文 Markdown 文档都有一篇简体中文 `.zh-CN.md` 镜像（反之亦然）
- 每对文档顶部包含语言切换链接
- Markdown 相对链接与本地图片均指向存在的文件

```bash
npm run docs:check
```

该检查同样在 GitHub Actions CI 中运行。

## device-simulator.py

无头设备模拟器，仅依赖 Python 标准库。通过网关登录后加载已有设备（或使用 `--devices` 指定设备编码），定时 POST 遥测到 `POST /api/dashboard/device/simulate`。

```bash
python scripts/device-simulator.py --once
python scripts/device-simulator.py --devices DEV-001,DEV-002 --interval 2
MES_PASSWORD='<管理员密码>' python scripts/device-simulator.py --limit 10
```

## ci-smoke.sh

CI 冒烟测试：真实启动 auth/workorder/process/quality/gateway 五个服务，逐个等待健康检查就绪，再经网关验证「登录 → 带 token 访问 → 无 token 被 401 拦截」完整链路（依赖 MySQL/Redis services）。

```bash
# GitHub Actions 中由 .github/workflows/ci.yml 调用；本地需先导出 JWT_SECRET
export JWT_SECRET=your-secret-at-least-32-chars
bash scripts/ci-smoke.sh
```

## e2e_sim_orchestrator.py

M4 AI 编排闭环的真实链路端到端联调，**无需 Docker**：启动相邻仓库的 `virtual-path-sim` jar（临时场景/运行/快照目录）与 `mes-ai-service`（`LLM_PROVIDER=mock`、脚本生成的 `JWT_SECRET`、临时 `ORCHESTRATOR_DATA_DIR`），创建 `scn_inspection_line` 基础方案，以 2 个变体 + 快照调用 `POST /orchestrator/scenarios:generate`，断言候选有效、sim runId、真实 sim 聚合 KPI、排序与推荐、快照落库、轨迹可查以及审批接口（`POST /orchestrator/runs/{runId}/approve`）。仅 AI 服务 JWT 鉴权中的 MySQL/Redis 查询由脚本内部的 `--serve-ai` 启动模式在内存中替换；JWT 签名/声明/RBAC 校验均为真实执行。需要 Python 3.12（含 `mes-ai-service` 依赖）与 Java 17+；sim jar 缺失时会先在 `../virtual-path-sim` 执行一次 `mvn -B -q -DskipTests package`。

```bash
py -3 scripts/e2e_sim_orchestrator.py
py -3 scripts/e2e_sim_orchestrator.py --sim-port 18095 --ai-port 18096 --keep-temp
py -3 scripts/e2e_sim_orchestrator.py --dump-fixtures mes-frontend/src/api/__fixtures__
```

每项检查打印 `[PASS]` / `[FAIL]`，失败时退出码非 0，并始终终止两个子进程。`--dump-fixtures` 可重新采集供 `mes-frontend/src/api/scenario.fixtures.test.ts` 使用的真实响应夹具。完整流程与审批/审计说明见 `mes-ai-service/README.zh-CN.md`。

*最后更新: 2026-12-25*

## verify-live-mes.py

「网关 → 微服务 → 基础设施」全链路实跑验证。与无需 Docker 的 `e2e_sim_orchestrator.py` 不同，本脚本假定**基础设施容器已运行**（`mes-mysql`、`mes-redis`、`mes-influxdb`、`mes-kafka`；不需要 EMQX），且应用服务已就绪：`virtual-path-sim`（:8090）、`mes-auth`（:8081）、`mes-dashboard`（:8085）、`mes-gateway`（:9090）与 `mes-ai-service`（:8087，`LLM_PROVIDER=mock`、`SIM_SERVICE_URL=http://localhost:8090`）。脚本经网关登录（默认 `admin / admin123`，或使用 `MES_USERNAME` / `MES_PASSWORD`），持真实 JWT 验证：

- **Sim API**：场景列表/创建/校验、仿真运行与 KPI、NDJSON 事件（`?from=0&to=600&stationId=st_10`）、方案对比与快照
- **M4 编排器**：`scenarios:generate`（2 个变体 + 快照）、运行轨迹查询与审批
- **M5 点位绑定与实时同步**：绑定 CRUD + 映射试算；向 Kafka `mes-device-data` 写入遥测并断言经网关的 `/api/ws/dashboard` 收到 `twin.point.update`
- **M5 InfluxDB 节拍校准**：为 `st_20` 写入 40 条 `station_cycle_time` 样本，调用 `fit`，审批并 `apply` 建议的 `normal` 分布，再确认仿真方案中 `st_20.process.cycleTime` 已改变
- **M6 方案下发**：创建 → 干跑 → 审批 → 下发 → 回滚（未运行 .NET 设备网关时每条命令记录为 `FAILED`、批次最终 `FAILED`，不会 500）以及白名单 CRUD
- **M6 异常分级**：内置规则列表、规则 CRUD、按 `AUTO_RESOLVE` / `DEGRADE` / `MANUAL` 评估、升级/解决、降级设备列表与持久化检查

```bash
py -3 scripts/verify-live-mes.py
py -3 scripts/verify-live-mes.py --base-url http://localhost:9090 --skip-ws
MES_PASSWORD='<管理员密码>' py -3 scripts/verify-live-mes.py
```

需要 Python 3.10+ 及 `httpx`；WebSocket 检查另需 `websocket-client`，Kafka 生产端需要 `PATH` 中存在 `docker`（`--skip-ws` 可跳过实时检查）。InfluxDB 配置从环境变量或仓库根目录 `.env` 读取 `INFLUXDB_URL` / `INFLUXDB_TOKEN` / `INFLUXDB_ORG` / `INFLUXDB_BUCKET`。每项检查打印 `[PASS]` / `[FAIL]` / `[SKIP]`，失败时退出码非 0。注意：脚本会向 `mes_db` 追加下发批次、异常工单与审计日志，并更新运行中 sim 数据目录里 `scn_inspection_line` 的 `st_20` 节拍分布；脚本自己创建的绑定、白名单条目与测试规则会在结束时删除。

---

## demo-reset.mjs

一键重置演示数据（`npm run demo:reset`）：依据 `sql/init.sql`（最新 schema + 种子数据）重建 `mes_db`。优先使用运行中的 Docker 容器 `mes-mysql`，否则回退到本地 `mysql` 客户端，读取 `MYSQL_HOST`、`MYSQL_PORT`、`MYSQL_ROOT_PASSWORD`（可用 `MYSQL_BIN` 指定客户端路径）。

```bash
npm run demo:reset
```

重置后默认登录账号：`admin / admin123`。脚本仅会重建 `mes_db` 数据库（具有破坏性），要求 `.env` 或环境变量中提供 `MYSQL_ROOT_PASSWORD`。
