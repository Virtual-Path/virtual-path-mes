[English](DEPLOYMENT.md) | **简体中文**

# Virtual Path MES 服务器部署指南

> 目标：在 Linux 服务器上部署完整 MES 系统（微服务 + 前端 + AI），并启用**动态设备展示**（3D 数字孪生）。
> 本文档基于当前代码实际行为编写，命令可直接照抄。

---

## 1. 架构总览

```
浏览器 ──https──▶ Cloudflare Tunnel ──http──▶ mes-frontend (nginx:3000, 容器)
                                                  ├── 静态资源 (构建产物内置镜像)
                                                  ├── /api/** ──▶ mes-gateway :9090
                                                  │   ├── /api/auth/**      → mes-auth :8081
                                                  │   ├── /api/workorder/** → mes-workorder :8082
                                                  │   ├── /api/process/**   → mes-process :8083
                                                  │   ├── /api/quality/**   → mes-quality :8084
                                                  │   ├── /api/dashboard/** → mes-dashboard :8085
                                                  │   ├── /api/ws/** (WS)   → mes-dashboard :8085
                                                  │   └── /api/ai/**        → mes-ai-service :8087 (StripPrefix=2)
                                                  └── /health (探活)

中间件: MySQL:3306  Redis:6379  Kafka:9092  Zookeeper:2181  EMQX:1883/18083  InfluxDB:8086
```

**编排文件职责（三文件叠加）**：

| 文件 | 内容 | 何时用 |
|------|------|--------|
| `docker-compose.yml` | 基础设施：mysql / redis / influxdb / zookeeper / kafka / emqx + mes-network（本地开发也可单独使用） | 必用 |
| `docker-compose.dev.yml` | 6 个 Java 微服务（build + 环境变量锚点） | 后端容器化部署时必用 |
| `docker-compose.prod.yml` | mes-ai-service + mes-frontend（build args） | 生产部署叠加 |

**动态设备展示数据链路**：

```
设备模拟器 ──HTTP──▶ mes-dashboard(/api/dashboard/device/simulate) ──Redis 实时缓存──▶ WebSocket(/api/ws/dashboard) ──▶ 前端 3D 孪生
```

---

## 2. 服务器要求

| 项目 | 要求 |
|------|------|
| 操作系统 | Linux（Alibaba Cloud Linux / Ubuntu 22.04+ / Debian 12 均可） |
| Docker | 20.10+，含 compose v2 插件 |
| CPU | ≥ 4 核 |
| 内存 | ≥ 8 GB（MySQL 512M + Kafka 512M + 6 个 Java 各 512M + AI 1G + 前端构建峰值） |
| 磁盘 | ≥ 20 GB 可用（构建前端 node_modules 与镜像层需要，建议 30 GB） |
| 出网 | AI 大模型功能需访问智谱 API；npm/pip/apt 已配国内镜像源 |

---

## 3. 快速部署（全新服务器）

### 3.1 获取代码

```bash
git clone https://github.com/Virtual-Path/virtual-path-mes.git
cd virtual-path-mes
```

> 国内服务器拉不动 GitHub 时，可在本机打包上传（排除 node_modules/.venv/.git，但 **jar 必须单独上传**，见 3.3）。

### 3.2 配置环境变量

```bash
cp .env.example .env
vim .env   # 必填 .env.example 中所有「部署必填」项（JWT_SECRET、MYSQL_ROOT_PASSWORD、REDIS_PASSWORD、INFLUXDB_TOKEN、INFLUXDB_ADMIN_PASSWORD、EMQX_DEFAULT_PASSWORD、MQTT_GATEWAY_PASSWORD、MQTT_DEVICE_PASSWORD）；ZHIPU_API_KEY 按需填写
```

环境变量清单见 [§4](#4-环境变量清单)。

### 3.3 构建 Java 服务 jar【关键】

6 个 Java 服务的 Dockerfile 是 `COPY target/mes-*.jar`（**镜像内不跑 Maven**，服务器无需装 Maven/下载依赖）：

**方案 A（推荐）：本机构建 + 上传 jar**

```powershell
# 本机（需已装 JDK 17 + Maven）
mvn package -DskipTests

# 上传 6 个 jar 到服务器对应目录
scp mes-*/target/mes-*-1.0.0-SNAPSHOT.jar admin@<服务器IP>:/home/admin/virtual-path-mes/
```

**方案 B：服务器直接构建**（服务器需装 JDK 17 + Maven）

```bash
cd /home/admin/virtual-path-mes
mvn package -DskipTests
```

> **注意** · 常见错误：用 rsync 同步代码时 `--exclude target` 会导致服务器没有 jar、镜像构建失败（`COPY failed: target/... not found`）。

### 3.4 启动全部服务

```bash
cd /home/admin/virtual-path-mes
docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod.yml up -d --build
```

首次会拉取基础镜像并构建（镜像源配置见 [§5](#5-镜像与构建加速国内服务器)）。

### 3.5 初始化数据库

**全新部署**：只需导入 `sql/init.sql`（已含全部 45 张表的最新结构，含 device_type 等所有修复及 M5/M6 新表）：

```bash
docker exec -i mes-mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 mes_db' < sql/init.sql
```

**已有部署升级**：按版本号自然顺序执行 `sql/V*.sql` 迁移（V2~V29，幂等可重复执行；全新安装只导 init.sql）：

```bash
# 示例：仅执行 V14（其余 V*.sql 同理，按版本号升序）
docker exec -i mes-mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 mes_db' < sql/V14__add_device_type.sql
```

### 3.6 验证

```bash
docker compose ps                                # 所有容器应 healthy
curl http://localhost:3000/health                # 前端 nginx → OK
curl http://localhost:9090/actuator/health       # 网关 → {"status":"UP"}
curl http://localhost:8087/api/v1/health         # AI 服务 → {"status":"healthy",...}
```

浏览器访问 `http://<服务器IP>:3000` 或隧道域名，登录后验证：看板 3D 孪生、AI 对话、设备数据。

### 3.7 MQTT 认证与设备接入

EMQX 启用用户名口令认证（内置数据库）与默认拒绝 ACL，匿名 MQTT 客户端会被拒绝。

| 账号 | 口令来源 | 允许操作 |
|------|----------|----------|
| `mes-gateway` | `MQTT_GATEWAY_PASSWORD` | 仅允许订阅 `mes/device/+/data`、`mes/device/+/status` |
| `mes-device` | `MQTT_DEVICE_PASSWORD` | 仅允许发布 `mes/device/+/data`、`mes/device/+/status` |

- 容器入口脚本在启动时根据上述两个环境变量渲染 `/opt/emqx/etc/auth-built-in-db-bootstrap.csv`，仓库与镜像中不包含 MQTT 口令。
- 端口 `1883` 默认绑定 `127.0.0.1`（`MQTT_BIND_ADDRESS=127.0.0.1`）。局域网设备接入需设置 `MQTT_BIND_ADDRESS=0.0.0.0`、启用 TLS（EMQX `8883` 监听与证书），并通过防火墙/安全组限制来源。
- .NET 设备网关读取 `Gateway__MqttUsername=mes-gateway` 与 `Gateway__MqttPassword=<MQTT_GATEWAY_PASSWORD>`（或 `MES_Gateway__*`）；本地 `npm run dev` 会自动映射。
- 内置数据库用户仅在缺失时导入；轮换 `MQTT_GATEWAY_PASSWORD` / `MQTT_DEVICE_PASSWORD` 后需以全新匿名卷重建 EMQX 重新导入启动 CSV：`docker compose up -d --force-recreate --renew-anon-volumes emqx`。

---

## 4. 环境变量清单

`docker compose` 自动读取根目录 `.env`。所有键见 `.env.example`：

| 变量 | 必填 | 默认值 | 用途 |
|------|:---:|--------|------|
| `JWT_SECRET` | 必填 | - | 网关 / Java 服务 / AI 共享的 HS256 密钥，≥32 字符 |
| `MYSQL_ROOT_PASSWORD` | 必填 | - | MySQL root 密码（Java 服务与 AI 连接同一 MySQL） |
| `REDIS_PASSWORD` | 必填 | - | Redis 口令（compose 开启 `--requirepass`，Java 网关/服务与 AI 共用） |
| `INFLUXDB_ADMIN_PASSWORD` | 必填 | - | InfluxDB 管理员密码（容器初始化用） |
| `INFLUXDB_TOKEN` | 必填 | - | InfluxDB API token（看板服务读写时序数据；缺失 compose 拒绝启动） |
| `EMQX_DEFAULT_PASSWORD` | 必填 | - | EMQX 控制台密码 |
| `MQTT_GATEWAY_PASSWORD` | 必填 | - | `mes-gateway` 订阅账号的 MQTT 口令（EMQX 内置数据库认证 + ACL） |
| `MQTT_DEVICE_PASSWORD` | 必填 | - | `mes-device` 发布账号的 MQTT 口令（设备/模拟器） |
| `ZHIPU_API_KEY` | 建议 | - | 智谱 AI Key；不填则大模型对话/洞察降级（预测与分析不受影响） |
| `CORS_ALLOWED_ORIGINS` | - | 见 `mes-gateway` 配置 | 网关跨域白名单（逗号分隔，支持通配符；生产环境请覆盖为自有域名） |
| `AUTH_REGISTRATION_ENABLED` | - | `false` | 是否开放公开自助注册；除非明确需要自助注册，否则保持关闭 |
| `AI_HOST` / `AI_PORT` | - | `127.0.0.1` / `8087` | AI 服务监听覆盖（容器内显式设置 `AI_HOST=0.0.0.0`） |
| `AI_CONFIRM_TTL_SECONDS` | - | `300` | AI 变更操作确认令牌有效期（秒） |
| `AI_ALLOW_PICKLE_MODEL` | - | `false` | ONNX 缺失时是否允许回退 Pickle 模型（不推荐） |
| `MQTT_BIND_ADDRESS` | - | `127.0.0.1` | EMQX MQTT 1883 宿主机绑定地址；仅局域网设备接入且启用 TLS/防火墙控制时设为 `0.0.0.0` |

> 容器内互连变量（`MYSQL_HOST`/`REDIS_HOST`/`KAFKA_BOOTSTRAP_SERVERS`/`MES_*_URI` 等）已由 compose 的 `x-common-env` 锚点统一注入，**无需也不要在 `.env` 中重复设置**。本地开发可使用 `npm run dev` 自动生成 `.env` 随机密钥并编排基础设施（详见 [开发指南](DEVELOPMENT.zh-CN.md)）。

---

## 5. 镜像与构建加速（国内服务器）

| 依赖 | 默认源 | 配置位置 |
|------|--------|----------|
| npm | npmmirror（`registry.npmmirror.com`） | `mes-frontend/Dockerfile` ARG `NPM_REGISTRY` |
| pip | 官方 PyPI（`pypi.org`） | `mes-ai-service/Dockerfile` ARG `PIP_INDEX`（国内可覆盖为清华源） |
| apt | 阿里云 Debian 源 | 6 个 Java Dockerfile 内置 sed 替换 |
| Docker 基础镜像 | Docker Hub | 服务器 `/etc/docker/daemon.json` 配镜像加速器 |

```json
// /etc/docker/daemon.json（改完 systemctl restart docker）
{
  "registry-mirrors": ["https://docker.m.daocloud.io", "https://dockerproxy.net"]
}
```

### 5.1 前端构建参数

构建期变量通过 compose `build.args` 注入（`.env.production` 不进入镜像上下文）：

| 参数 | 值 | 说明 |
|------|-----|------|
| `VITE_API_BASE_URL` | `/api` | axios 全局 baseURL，唯一 `/api` 前缀来源 |
| `VITE_AI_SERVICE_URL` | `/ai` | 相对路径，拼接后 `/api/ai/**` |

> **注意 · 路径规范**：禁止把 `VITE_AI_SERVICE_URL` 写成 `/api/ai`——会与 baseURL 双重拼接成 `/api/api/ai/**`，导致 AI 接口 404/挂起（历史事故）。

### 5.2 AI 服务镜像

- 依赖已按代码真实 import 精简（**无 torch/CUDA**），镜像约几百 MB
- `requirements.txt` 仅运行时依赖；训练导出 ONNX 另需 `pip install onnxmltools onnx`（可选）
- 镜像自带 HEALTHCHECK（`/api/v1/health`）；容器启动自动建表（`CREATE TABLE IF NOT EXISTS`）
- MySQL/Redis 不可用时自动降级（对话历史缓存不可用，LLM/预测/分析不受影响）

---

## 6. Nginx 与 Cloudflare Tunnel

### 6.1 容器 nginx（唯一入口，无需额外装）

`mes-frontend` 内置 `nginx:alpine`（配置 `mes-frontend/nginx.conf`），已含：
- Vue history 路由 fallback、静态资源 30 天缓存 + gzip
- `/api/` 反代网关（WebSocket 标准升级写法，路径 `/api/ws/dashboard`）
- Cloudflare Flexible SSL 的 `X-Forwarded-Proto` 透传（后端正确识别 https）
- `client_max_body_size 20m`、`server_tokens off`、`/health` 探活
- 安全响应头：`Content-Security-Policy`、`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy`、`Permissions-Policy`（静态资源响应同样下发）

### 6.2 宿主机已装的 nginx

**方案 A（推荐）**：停用 —— Tunnel 直连 3000，宿主机 nginx 不需要：

```bash
sudo systemctl stop nginx && sudo systemctl disable nginx
```

**方案 B**：只做 80 → 3000 转发：

```nginx
# /etc/nginx/conf.d/mes.conf
server {
    listen 80 default_server;
    server_name _;
    location / {
        proxy_pass http://127.0.0.1:3000;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
        proxy_read_timeout 3600s;
    }
}
sudo nginx -t && sudo systemctl reload nginx
```

### 6.3 Cloudflare 设置

- `cloudflared` 隧道指向 **`localhost:3000`**（容器 nginx，不是 80）
- **SSL/TLS 模式必须为 Flexible**（CF 代理 HTTPS → 源站 HTTP）
- CORS 默认值由 `CORS_ALLOWED_ORIGINS` 控制（`mes-gateway` 的 docker profile 含仓库维护者默认域名）；生产换域名请显式设置 `CORS_ALLOWED_ORIGINS`

---

## 7. 动态设备展示（数字孪生数据源）

3D 孪生靠 `mes-dashboard` 的 WebSocket 每 5 秒广播设备状态；设备数据可由：
- **WPF 模拟器**（Windows 本地开发用，`mes-device-simulator-wpf`）
- **HTTP 直调**（headless，服务器推荐）：定时 POST `/api/dashboard/device/simulate`
- **MQTT 全链路**（生产级）：设备 → EMQX → Kafka → dashboard（.NET 网关需自行容器化）

> **Headless 模拟器**：`scripts/device-simulator.py` 仅使用 Python 标准库，通过网关登录后定时 POST 模拟遥测到 `/api/dashboard/device/simulate`：
>
> ```bash
> python scripts/device-simulator.py --once
> python scripts/device-simulator.py --devices DEV-001,DEV-002 --interval 2
> MES_PASSWORD='<管理员密码>' python scripts/device-simulator.py --limit 10
> ```

### 7.1 工业协议适配器

.NET 设备网关除 MQTT 外可直接轮询现场设备。所有适配器均为可选功能，模板默认禁用，并复用同一套清洗 / 去重 / Kafka 转发管道。完整配置参考、地址 / SVID 映射、WPF 模拟器本地测试与故障排查见 [设备连接指南](DEVICE_CONNECTIVITY.zh-CN.md)。

| 协议 | 范围 | 配置节点 |
| --- | --- | --- |
| Modbus TCP | 功能码 01/02/03/04，UInt16 / Int16 / UInt32 / Int32 / Float32，缩放 / 偏移 / 字序交换 | `ModbusTcp` |
| OPC UA | 官方 OPC Foundation 客户端 NodeId 读取，可选用户名密码与 Sign / SignAndEncrypt | `OpcUa` |
| SECS/GEM | HSMS-SS Active/Passive、Select/Linktest、S1F3/S1F4 状态轮询 | `SecsGem` |

可复用模板位于 [`mes-device-gateway/templates/`](../mes-device-gateway/templates/README.zh-CN.md)。通过外部模板文件启动网关：

```bash
cd mes-device-gateway/src/MesDeviceGateway
Gateway__AdapterConfigFile="../../templates/local-wpf-simulator.json" dotnet run
```

或将适配器对象复制到 `appsettings.json` 的 `Gateway:Adapters`。修改主机 / 地址后将 `"Enabled"` 设为 `true`。OPC UA 密码等敏感信息请通过环境变量（`Gateway__Adapters__0__OpcUa__Password`）或 .NET user-secrets 注入，切勿写入 JSON 文件。访问 `GET http://localhost:5000/api/adapters` 查看连接与轮询状态。

安全说明：

- MQTT 1883 默认仅绑定 `127.0.0.1`，除非局域网设备接入并启用 TLS / 防火墙控制。
- OPC UA `None` 安全模式仅适用于评估或隔离网络；生产环境请使用 `Sign` / `SignAndEncrypt` 并信任证书。
- SECS/GEM 适配器基线覆盖状态轮询；暂未实现 S6F11 事件报告与完整 GEM Host 功能。

本地端到端测试：WPF 模拟器提供 Modbus TCP 从站（默认 `127.0.0.1:1502`）与 HSMS-SS 被动端（默认 `127.0.0.1:5000`），在其「协议模拟」面板启用后配合 `templates/local-wpf-simulator.json` 使用。

---

## 8. 日常运维

```bash
# 查看状态/日志
docker compose ps
docker compose logs -f mes-dashboard
docker compose logs -f mes-ai-service

# 更新部署（代码变更后）
git pull
# 有 Java 源码变更 → 重新上传 6 个 jar（见 3.3）
docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod.yml up -d --build

# 只重建单个服务（如前端改版）
docker compose -f docker-compose.yml -f docker-compose.dev.yml -f docker-compose.prod.yml up -d --build mes-frontend

# 清理（磁盘紧张时）
docker system prune -a -f     # 清无用镜像/构建缓存
docker compose down           # 停止（保留数据卷）
docker compose down -v        # 停止并清数据卷（注意：会丢失数据）

# 数据备份（在容器内使用其环境变量中的 root 口令）
docker exec mes-mysql sh -c 'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --default-character-set=utf8mb4 mes_db' > backup-$(date +%F).sql
```

---

## 9. 端口一览与安全

| 端口 | 服务 | 建议 |
|------|------|------|
| 3000 | 前端 (nginx) | 对外（经 Tunnel） |
| 9090 | 网关 | 可选直连，建议仅内网 |
| 8081-8085, 8087 | 后端/AI 微服务 | 仅容器内网 |
| 3306/6379/9092/2181/1883/18083/8086 | 中间件 | 仅容器内网/回环，**务必安全组不放行公网** |

> compose 中 MySQL/Redis/Kafka/InfluxDB、EMQX 控制台与 MQTT 1883 默认仅绑定 `127.0.0.1`。如需局域网设备通过 MQTT 接入，务必先启用 TLS（8883 端口与证书）和网络防火墙控制，再显式设置 `MQTT_BIND_ADDRESS=0.0.0.0`；EMQX 已强制用户名口令认证与默认拒绝 ACL，匿名 MQTT 客户端会被拒绝。AI 服务默认仅绑定 `127.0.0.1`，仅容器内显式监听 `0.0.0.0`，宿主机端口仍只映射到回环地址。

---

## 10. 常见问题排查

| 症状 | 原因 | 处理 |
|------|------|------|
| Java 镜像构建报 `COPY failed: target/... not found` | 服务器没上传 jar | 见 [§3.3](#33-构建-java-服务-jar关键) |
| 前端 build 卡死 | npm/pip/Docker 拉官方源 | 见 [§5](#5-镜像与构建加速国内服务器) |
| 设备批量创建报 `Unknown column 'device_type'` | 旧库缺列 | `sql/V14__add_device_type.sql`（幂等） |
| dashboard 日志 `Connection to localhost:9092` | Kafka advertised listener 或环境变量名错误 | 已修复于 compose：`KAFKA_BOOTSTRAP_SERVERS=kafka:9092` + advertised `kafka:9092` |
| AI 接口 404 / 挂起 | 前端双重 `/api/api/ai/` 前缀 | 已修复：`VITE_AI_SERVICE_URL=/ai`；旧镜像需重建 |
| WS 实时数据不刷新 | Upgrade 头未透传 | 已内置标准 map 写法；确认用仓库版 nginx.conf |
| 上传/导入 413 | body 超限 | 已内置 `client_max_body_size 20m` |
| 登录后重定向异常/提示 http | Flexible SSL 下协议被覆盖 | 已内置 `X-Forwarded-Proto` 透传 |
| 全站 521/522 | Tunnel 指错端口 | `cloudflared` 指向 3000；`curl http://localhost:3000/health` |
| AI 服务重启失败 | 数据库不可达阻断启动 | 已修复：init_db 降级告警不阻断 |
| 升级后 MQTT 客户端连接失败 | 匿名访问已禁用 | 使用用户名 `mes-gateway` / `mes-device` 与 `MQTT_GATEWAY_PASSWORD` / `MQTT_DEVICE_PASSWORD` 中的口令；轮换口令或修改 CSV 后需以全新匿名卷重建 EMQX（`docker compose up -d --force-recreate --renew-anon-volumes emqx`）重新导入启动 CSV（已存在的内置数据库用户不会被覆盖） |
| 注册接口返回 403 | 公开注册默认关闭 | 通过管理员用户管理页面/接口创建账号，或显式设置 `AUTH_REGISTRATION_ENABLED=true` |
| 升级后旧会话被登出 | 缺少 `tokenVersion` 的旧 Token 被设计拒绝 | 重新登录即可；改密/角色/状态变更会立即吊销此前所有 Token |

---

## 11. 数据库迁移说明

- `sql/init.sql`：全量最新 schema（45 张表），**全新部署只导这一个**
- `sql/V2__*.sql` ~ `sql/V29__*.sql`：历史增量迁移，已有部署按版本号自然顺序补执行（脚本幂等，可重复执行）
- `V21__security_hardening.sql` 新增 `sys_user.token_version`（缺少 `tokenVersion` 的旧 Token 会被拒绝，升级后所有现有会话需重新登录），并补齐 `basic:view` / `inventory:view` 读权限及内置角色分配
- `V23__api_tokens.sql` 创建 `sys_api_token` 表支持限定范围的集成令牌（哈希存储、scopes、过期与吊销），不预置任何默认令牌
- 全新部署可直接运行 `npm run dev:db -- migrate` 校验迁移幂等性；`npm run dev:db -- init --yes` 会重建业务表（慎用）

---

## 12. 集成、SSO、审计与可观测性

### 可选功能环境变量

| 领域 | 变量 | 说明 |
| --- | --- | --- |
| OIDC / SSO | `MES_OIDC_ENABLED`、`MES_OIDC_ISSUER_URI`、`MES_OIDC_CLIENT_ID`、`MES_OIDC_CLIENT_SECRET`、`MES_OIDC_REDIRECT_URI` | 详见 [SSO_OIDC.zh-CN.md](SSO_OIDC.zh-CN.md)；公开回调地址为 `/api/auth/oidc/callback` |
| 审计保留 | `MES_AUDIT_RETENTION_DAYS`（默认 180）、`MES_AUDIT_RETENTION_CRON` | 存储在 `sys_audit_log`；查看页面：系统管理 → 审计日志 |
| Webhook | `MES_WEBHOOK_DISPATCH_DELAY_MS`、`MES_WEBHOOK_DELIVERY_DELAY_MS` | `mes-auth` 中 Outbox 与投递轮询间隔；管理页面：系统管理 → Webhook 订阅 |
| AI 提供商 | `LLM_PROVIDER`、`OPENAI_BASE_URL`、`OPENAI_API_KEY`、`OPENAI_MODEL`、`OLLAMA_BASE_URL`、`OLLAMA_MODEL` | 详见 [AI_OPERATIONS.zh-CN.md](AI_OPERATIONS.zh-CN.md)；密钥通过 `.env` 或 Docker Secret 注入 |
| 可观测性 | `OTEL_EXPORTER_OTLP_ENDPOINT`、`OTEL_SERVICE_NAME`、`MANAGEMENT_TRACING_SAMPLING_PROBABILITY` | 抓取 Java `/actuator/prometheus` 与 AI `/metrics`；观测栈位于 `infra/observability/`（详见 [OBSERVABILITY.zh-CN.md](OBSERVABILITY.zh-CN.md)） |

### 数据库迁移 V24-V29

- `V24__audit_log.sql`：只追加的 `sys_audit_log` 表。
- `V25__outbox_webhooks.sql`：`sys_outbox_event`、`sys_webhook_subscription`、`sys_webhook_delivery`。
- `V26__user_permissions.sql`：`sys_user_permission` 按用户 ALLOW / DENY 权限覆盖。
- `V27__maintenance_proposals.sql`：`ai_maintenance_proposal`。
- `V28__twin_point_binding.sql`：`twin_point_binding`（M5，PLC / 遥测点位 → 3D 孪生模型属性绑定）。
- `V29__dispatch_exceptions.sql`：`dispatch_batch`、`dispatch_command`、`dispatch_whitelist`、`exception_rule`、`exception_case`，并预置演示白名单（演示设备 + 随仓库提供的参考场景 ID）与 4 条演示异常规则（M6；已合并进 `init.sql`）。

全部迁移幂等，`init.sql` 已同步为相同的 45 张表结构。清洁演示环境可执行 `npm run demo:reset`（优先通过 Docker `mes-mysql`，否则使用本地 `mysql` 客户端重建 `mes_db` 并导入 `sql/init.sql`；默认账号 admin / admin123）。

### 高可用与 Helm

生产参考 Helm Chart 位于 `deploy/helm/virtual-path-mes`，配合外部托管的高可用 MySQL、Redis、Kafka、InfluxDB 与 EMQX 使用。生产拓扑、密钥注入、PDB/HPA、备份与迁移实践见 [HA_DEPLOYMENT.zh-CN.md](HA_DEPLOYMENT.zh-CN.md)。
