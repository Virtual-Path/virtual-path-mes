**English** | [简体中文](README.zh-CN.md)

# mes-gateway — API Gateway

Unified entry point built on Spring Cloud Gateway, with end-to-end JWT authentication and CORS management.

## Features

- **Unified Routing**: `/api/**` prefix routes to 6 backend services (StripPrefix=1; StripPrefix=2 for the AI service) and to virtual-path-sim under `/api/sim/v1/**` (rewritten to sim's native `/api/v1/**`)
- **Global JWT Authentication** (`JwtAuthGlobalFilter`): except for login/registration/health check, all requests must carry `Authorization: Bearer <JWT>` with a numeric `tokenVersion` claim; missing/invalid tokens return 401; the shared Redis blacklist check fails closed by default when Redis is unavailable
- **User Identity Propagation**: after successful verification, injects `X-User-Id` / `X-User-Name` / `X-User-Role` request headers into the backend
- **CORS Whitelist**: `CORS_ALLOWED_ORIGINS` (default `http://localhost:3000,http://localhost:5173`) + credentials
- **Auth Rate Limiting**: Redis-backed `RequestRateLimiter` on `/api/auth/login` (5 req/min, burst 5) and `/api/auth/register` (3 req/min, burst 3); `X-Forwarded-For` is ignored unless `RATE_LIMIT_TRUST_FORWARDED_FOR=true`
- **WebSocket Routing**: `/api/ws/**` → dashboard service (`ws://` scheme)

## Tech Stack

| Component | Version |
|------|------|
| Spring Cloud Gateway | 4.1.5 |
| jjwt (HS256/384/512) | 0.13.0 |
| Spring Boot | 3.3.13 |

## Port

`9090` (Docker mapping `9090:9090`)

## Route Table

| Route | Backend Service | StripPrefix |
|------|---------|-------------|
| `/api/auth/**` | mes-auth:8081 | 1 |
| `/api/workorder/**` | mes-workorder:8082 | 1 |
| `/api/process/**` | mes-process:8083 | 1 |
| `/api/quality/**` | mes-quality:8084 | 1 |
| `/api/dashboard/**`, `/api/alarm/**` | mes-dashboard:8085 | 1 |
| `/api/ai/**` | mes-ai-service:8087 | 2 |
| `/api/sim/v1/**` | sim (`SIM_SERVICE_URI`, default `http://localhost:8090`; Docker `${SIM_SERVICE_URI:http://mes-sim:8090}`) | none — `RewritePath` maps `/api/sim/v1/**` → `/api/v1/**` |
| `/api/ws/**` | mes-dashboard:8085 (WebSocket) | 1 |

## Quick Start

```bash
# Local (automatically reads JWT_SECRET from the .env in the project root)
mvn spring-boot:run -pl mes-gateway

# Docker
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d mes-gateway
```

## Core Configuration

```yaml
jwt:
  secret: ${JWT_SECRET:}          # Required (>= 32 characters), consistent across all services
mes:
  security:
    whitelist: /api/auth/login,/api/auth/register,/actuator/health,/api/ai/api/v1/health   # Overridable
```

## Directory Structure

```
src/main/java/com/mes/gateway/
├── GatewayApplication.java
└── filter/
    └── JwtAuthGlobalFilter.java   # Global JWT authentication filter
```

## Related Documentation

- [Development Guide](../docs/DEVELOPMENT.md)
- [Security Policy](../SECURITY.md)

*Last updated: 2026-12-22*

---

## Additional Capabilities

- **Scoped API tokens**: `RedisApiTokenAuthenticator` validates `mes_pat_` tokens against `auth:api-token:<sha256>` metadata, forwards token identity headers and rejects `/api/auth/**` with 403; fail-closed when Redis is unavailable.
- **Unified OpenAPI**: `GET /api/openapi` aggregates `/v3/api-docs` from configured services (`mes.openapi.services`) with gateway path prefixes; frontend **API Docs** page renders it. sim is listed optionally (`SIM_OPENAPI_URL`, `pathPrefix: /api/sim`, `stripPathPrefix: /api`); until sim exposes `/v3/api-docs`, aggregation still succeeds and just lists `sim` under `failedServices`.
- **OIDC whitelist**: `/api/auth/oidc/**` is public for login flow; `/actuator/prometheus` is whitelisted for internal scraping.
- **Observability**: Micrometer Prometheus registry and OpenTelemetry tracing bridge included; `/actuator/prometheus` exposed.
