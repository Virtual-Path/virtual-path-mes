[English](README.md) | **简体中文**

# mes-gateway — API 网关

Spring Cloud Gateway 统一入口，全链路 JWT 鉴权与跨域管理。

## 功能

- **统一路由**：`/api/**` 前缀路由到 6 个后端服务（StripPrefix=1，AI 服务 StripPrefix=2），并把 `/api/sim/v1/**` 重写为 virtual-path-sim 原生的 `/api/v1/**`
- **全局 JWT 鉴权**（`JwtAuthGlobalFilter`）：除登录/注册/健康检查外，所有请求必须携带包含数值型 `tokenVersion` 声明的 `Authorization: Bearer <JWT>`，未携带/失效返回 401；共享 Redis 黑名单校验在 Redis 不可用时默认 fail-closed
- **用户身份透传**：校验通过后向后端注入 `X-User-Id` / `X-User-Name` / `X-User-Role` 请求头
- **CORS 白名单**：`CORS_ALLOWED_ORIGINS`（默认 `http://localhost:3000,http://localhost:5173`）+ credentials
- **登录/注册限流**：基于 Redis 的 `RequestRateLimiter`，`/api/auth/login` 默认 5 次/分钟（突发 5）、`/api/auth/register` 默认 3 次/分钟（突发 3）；`X-Forwarded-For` 默认忽略，仅当 `RATE_LIMIT_TRUST_FORWARDED_FOR=true` 时采信
- **WebSocket 路由**：`/api/ws/**` → 看板服务（`ws://` scheme）

## 技术栈

| 组件 | 版本 |
|------|------|
| Spring Cloud Gateway | 4.1.5 |
| jjwt (HS256/384/512) | 0.13.0 |
| Spring Boot | 3.3.13 |

## 端口

`9090`（Docker 映射 `9090:9090`）

## 路由表

| 路由 | 后端服务 | StripPrefix |
|------|---------|-------------|
| `/api/auth/**` | mes-auth:8081 | 1 |
| `/api/workorder/**` | mes-workorder:8082 | 1 |
| `/api/process/**` | mes-process:8083 | 1 |
| `/api/quality/**` | mes-quality:8084 | 1 |
| `/api/dashboard/**`、`/api/alarm/**` | mes-dashboard:8085 | 1 |
| `/api/ai/**` | mes-ai-service:8087 | 2 |
| `/api/sim/v1/**` | sim（`SIM_SERVICE_URI`，默认 `http://localhost:8090`；Docker 为 `${SIM_SERVICE_URI:http://mes-sim:8090}`） | 无 — `RewritePath` 把 `/api/sim/v1/**` 映射到 `/api/v1/**` |
| `/api/ws/**` | mes-dashboard:8085 (WebSocket) | 1 |

## 快速启动

```bash
# 本地（自动读取项目根目录 .env 的 JWT_SECRET）
mvn spring-boot:run -pl mes-gateway

# Docker
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d mes-gateway
```

## 核心配置

```yaml
jwt:
  secret: ${JWT_SECRET:}          # 必填（>= 32 字符），与所有服务一致
mes:
  security:
    whitelist: /api/auth/login,/api/auth/register,/actuator/health,/api/ai/api/v1/health   # 可覆盖
```

## 目录结构

```
src/main/java/com/mes/gateway/
├── GatewayApplication.java
└── filter/
    └── JwtAuthGlobalFilter.java   # 全局 JWT 鉴权过滤器
```

## 相关文档

- [开发指南](../docs/DEVELOPMENT.zh-CN.md)
- [安全说明](../SECURITY.zh-CN.md)

*最后更新: 2026-12-22*

---

## 新增能力

- **限定范围 API 令牌**：`RedisApiTokenAuthenticator` 通过 `auth:api-token:<sha256>` 元数据校验 `mes_pat_` 令牌，转发令牌身份请求头并对 `/api/auth/**` 返回 403；Redis 不可用时 fail-closed。
- **统一 OpenAPI**：`GET /api/openapi` 聚合配置服务（`mes.openapi.services`）的 `/v3/api-docs` 并加上网关路径前缀；前端 **API 文档** 页面展示。sim 为可选项（`SIM_OPENAPI_URL`、`pathPrefix: /api/sim`、`stripPathPrefix: /api`）；在 sim 尚未暴露 `/v3/api-docs` 前，聚合仍正常返回，仅把 `sim` 记入 `failedServices`。
- **OIDC 白名单**：`/api/auth/oidc/**` 公开用于登录流程；`/actuator/prometheus` 加入内网抓取白名单。
- **可观测性**：包含 Micrometer Prometheus Registry 与 OpenTelemetry 链路桥接，暴露 `/actuator/prometheus`。
