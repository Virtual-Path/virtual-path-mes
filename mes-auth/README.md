**English** | [简体中文](README.zh-CN.md)

# mes-auth — Authentication & Authorization Service

Unified service for user authentication, role permissions, and menu management (RBAC model).

## Features

- **Login/Registration**: BCrypt password verification, issues JWT with `tokenVersion` claim (HS256/384/512 determined by key length); public self-registration is disabled by default (`AUTH_REGISTRATION_ENABLED=false`)
- **Login Protection**: Redis failure counter + token blacklist (5 failures within a 15-minute window locks the account for 15 minutes; local in-memory fallback when Redis is unavailable); logout blacklists the current token, while password change/reset, role change and disabling increment `token_version` and immediately revoke all existing tokens
- **User Management**: Create/update/reset/list/role assignment with validated DTOs, server-side `PasswordPolicy`, role existence checks and BCrypt hashing
- **Role Permissions**: Role CRUD, permission assignment (permission cache is cleared immediately after assignment)
- **Menu Management**: Menus filtered by the current user's permission codes (ADMIN sees all), admin CRUD
- **Permission Code Query**: `/auth/user/permissions` (data source for the frontend `v-permission` directive)
- **Scoped API Tokens**: admin management of `mes_pat_` tokens with hashed storage, required permission-code scopes, expiry and immediate revocation; active metadata is cached in Redis for the gateway and re-warmed on startup

## Tech Stack

Spring Boot 3.3.13 · MyBatis-Plus · Druid · Redis · jjwt · Knife4j

## Port

`8081`

## Core Endpoints

| Method | Path | Description | Authorization |
|------|------|------|------|
| POST | `/auth/login` | Login (returns token + user info) | Whitelist |
| POST | `/auth/register` | Register (disabled by default; requires `AUTH_REGISTRATION_ENABLED=true`) | Whitelist |
| POST | `/auth/logout` | Logout (blacklists the current token) | Bearer |
| GET | `/auth/info` | Current user info | Bearer |
| PUT | `/auth/profile` | Update profile | Bearer |
| PUT | `/auth/password` | Change password | Bearer |
| GET/PUT | `/auth/settings` | Get/save personal settings | Bearer |
| GET | `/auth/user/list` | User list | ADMIN |
| GET | `/auth/user/{id}` | User detail | ADMIN |
| POST | `/auth/user` | Create user | ADMIN |
| PUT/DELETE | `/auth/user/{id}` | Update/delete user | ADMIN |
| PUT | `/auth/user/{id}/role` | Assign role | ADMIN |
| GET | `/auth/menu/user` | Current user menus | Bearer |
| GET/POST/PUT/DELETE | `/auth/menu*` | Menu management | ADMIN |
| GET | `/auth/role/list` | Role list | ADMIN |
| PUT | `/auth/role/{id}/permissions` | Assign permissions | ADMIN |
| GET | `/auth/permission/list` | Permission code list | ADMIN |
| GET | `/auth/user/permissions` | Current user permission codes | Bearer |
| GET | `/auth/api-token/list` | List API tokens (metadata only) | ADMIN + `user:manage` |
| POST | `/auth/api-token` | Create API token (plaintext returned once) | ADMIN + `user:manage` |
| DELETE | `/auth/api-token/{id}` | Revoke API token | ADMIN + `user:manage` |

## Configuration

```yaml
jwt:
  secret: ${JWT_SECRET:}     # Required; automatically read from the root .env
```

## Directory Structure

```
src/main/java/com/mes/auth/
├── AuthApplication.java
├── controller/   # Auth/User/Role/Menu/Permission/ApiToken controllers
├── service/      # AuthService (login/registration/blacklist), ApiTokenService
└── mapper/       # UserMapper etc.
```

## Related Documentation

- [Database Design (sys_user/sys_role/sys_permission/sys_menu/sys_api_token)](../docs/DATABASE.md)
- [Scoped API Tokens](../docs/API_TOKENS.md)
- [Security Design](../SECURITY.md)

*Last updated: 2026-12-23*

---

## Additional Capabilities (Integration Baseline)

- **OIDC SSO**: `/auth/oidc/config`, `/auth/oidc/authorize`, `/auth/oidc/callback` (public whitelist); Redis-backed single-use state, discovery from issuer, server-side code exchange, userinfo mapping, optional USER auto-provisioning; see `docs/SSO_OIDC.md`.
- **Audit Log**: `/auth/audit-log/page` and `/auth/audit-log/export` (ADMIN + `user:manage`); append-only `sys_audit_log` with 180-day retention job; see `docs/AUDIT_LOG.md`.
- **Webhooks**: `/auth/webhook/subscriptions` CRUD, secret rotation, test event, `/auth/webhook/deliveries` history and replay; scheduled outbox fan-out and HMAC-SHA256 delivery worker; see `docs/WEBHOOKS.md`.
- **Per-user permission overrides**: `GET/PUT /auth/user/{id}/permissions` (ALLOW/DENY layered on role permissions, DENY wins).
- **Scheduling**: `@EnableScheduling` on `AuthApplication` drives audit retention and webhook workers.
- **Observability**: `/actuator/prometheus` exposed for internal Prometheus scraping; Micrometer OpenTelemetry tracing bridge included.
