**English** | [简体中文](README.zh-CN.md)

# mes-common — Shared Module

A shared component library depended on by all Java microservices.

## Component Inventory

### Security (`security`)

| Class | Description |
|-----|------|
| `JwtUtils` | JWT issuing/parsing (HS256/384/512 based on key length); validates `JWT_SECRET` ≥ 32 characters at startup and refuses to start if missing |
| `TokenAuthFilter` | Global authentication filter: whitelist configured via `mes.security.whitelist` (default `/auth/login,/auth/register,/actuator/health`), parses Bearer → `UserContext`; requires a `tokenVersion` claim and validates live account status / token version against `sys_user`; only `mes.security.websocket-path` (default `/ws/**`) additionally accepts `Sec-WebSocket-Protocol` / `?token=` |
| `WebSocketTokenSupport` | WebSocket handshake token extraction utility: subprotocol header `bearer, <token>` / `bearer.<token>` and `?token=`, effective **only** on WS paths |
| `TokenBlacklistChecker` | Token blacklist check interface (invalidates tokens after logout/password change) |
| `RedisTokenBlacklistChecker` | Redis blacklist implementation (`auth:blacklist:<sha256>`, TTL = token's remaining validity); fails closed by default when Redis is unavailable (`mes.security.blacklist.fail-closed`, can be set to `false` to degrade with warnings) |
| `SecurityInterceptor` | Authorization interceptor: reads `@RequireRole` / `@RequirePermission` (method-level takes precedence over class-level); ADMIN is allowed everything |
| `PermissionService` | Permission code lookup (sys_role_permission → sys_permission), bounded local cache (default 5-minute TTL + 1000-entry cap) validated against the live `role_id` so role changes take effect immediately across services |
| `UserContext` | ThreadLocal user context (userId/username/role) |
| `@RequireRole` / `@RequirePermission` | Authorization annotations |

### Results & Exceptions

| Class | Description |
|-----|------|
| `Result<T>` | Unified response `{code, message, data}` (200 = success) |
| `PageResult<T>` | Paginated result |
| `BizException` | Business exception (HTTP 400) |
| `ErrorCode` | Error code enum |
| `GlobalExceptionHandler` | Global exception handling: business 400 / unauthenticated 401 / other 500 (without leaking internal details) |

### Entities & Mappers

- `BaseEntity`: id / createTime / updateTime / deleted (hard delete)
- `User` / `Role` / `Permission` / `Menu` / `RolePermission` / `Bom` / `BomItem` / `Material` / `Inventory` (`availableQuantity` is a DB generated column, `@TableField(exist=false)`) / `InventoryTransaction` / `Workstation` / `ProductionLine`
- Corresponding `com.mes.common.mapper.*` Mapper interfaces

### Utilities

- Snowflake ID configuration (`MybatisPlusConfig`, `id-type: assign_id`)

## Security Configuration

| Configuration Item | Default | Description |
|-------|-------|------|
| `mes.security.whitelist` | Gateway `/api/auth/login,/api/auth/register,/api/auth/health`; business services `/auth/login,/auth/register,/actuator/health` | Paths exempt from authentication; each service declares them explicitly in `application.yml` |
| `mes.security.websocket-path` | Gateway `/api/ws/**`; business services `/ws/**` | Paths allowed to read the token from the subprotocol header / `?token=` |
| `mes.security.permission-cache.ttl-ms` | `300000` | Permission cache TTL |
| `mes.security.permission-cache.max-size` | `1000` | Maximum number of permission cache entries |
| `mes.security.blacklist.fail-closed` | `true` | Reject requests when Redis blacklist lookup fails; set to `false` to degrade to allow-through with warnings |

## Unit Tests

```bash
mvn test -pl mes-common
```

52 unit tests across `JwtUtilsTest`, `JwtUtilsExpiryTest`, `ResultTest`, `TokenAuthFilterTest`, `WebSocketTokenSupportTest`, `RedisTokenBlacklistCheckerTest` and `PermissionServiceCacheTest` (token issue/parse/expiry/tamper resistance/cross-key rejection, tokenVersion/account status validation, auth filter, WebSocket token extraction, fail-closed blacklist and role-aware permission cache behavior).

## Usage

```xml
<dependency>
    <groupId>com.mes</groupId>
    <artifactId>mes-common</artifactId>
</dependency>
```

Automatically scanned when any microservice starts (`@MapperScan("com.mes.common.mapper")` + Filter/Interceptor auto-registration).

## Related Documentation

- [Security Design](../SECURITY.md)
- [Development Guide](../docs/DEVELOPMENT.md)

*Last updated: 2026-12-22*

---

## Additional Capabilities

- `AuditService` / `AuditLog`: append-only `sys_audit_log` writer + structured `AUDIT` logger (never records secrets); `SysAuditLogMapper`.
- `OutboxService`: transactional outbox writer producing canonical event envelopes (`sys_outbox_event`).
- `SysApiToken`, `SysUserPermission`, `SysOutboxEvent`, `SysWebhookSubscription`, `SysWebhookDelivery` entities and mappers.
- `PermissionService`: API token scope enforcement, role-only endpoint blocking for API tokens, and per-user ALLOW/DENY overrides (DENY precedence).
- `TokenAuthFilter`: API token DB validation, `/auth/**` self-service denial, last-used tracking, audit logging; `/actuator/prometheus` whitelisted for internal metrics scraping.
