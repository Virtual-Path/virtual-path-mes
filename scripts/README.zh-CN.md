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

*最后更新: 2026-12-22*

---

## demo-reset.mjs

一键重置演示数据（`npm run demo:reset`）：依据 `sql/init.sql`（最新 schema + 种子数据）重建 `mes_db`。优先使用运行中的 Docker 容器 `mes-mysql`，否则回退到本地 `mysql` 客户端，读取 `MYSQL_HOST`、`MYSQL_PORT`、`MYSQL_ROOT_PASSWORD`（可用 `MYSQL_BIN` 指定客户端路径）。

```bash
npm run demo:reset
```

重置后默认登录账号：`admin / admin123`。脚本仅会重建 `mes_db` 数据库（具有破坏性），要求 `.env` 或环境变量中提供 `MYSQL_ROOT_PASSWORD`。
