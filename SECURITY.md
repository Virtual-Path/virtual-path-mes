**English** | [简体中文](SECURITY.zh-CN.md)

# Security Policy

## Supported Versions

| Version | Support Status |
|---------|----------------|
| v1.1.x | Actively maintained |
| Older versions | No security patches provided |

## Reporting Vulnerabilities

**Do not submit security vulnerability details in public Issues or Discussions.**

Report vulnerabilities privately through [GitHub Private Vulnerability Reporting](https://github.com/Virtual-Path/virtual-path-mes/security/advisories/new). If private reporting is temporarily unavailable, open a minimal public Issue asking a maintainer for a private channel — without vulnerability details.

### Suggested Report Contents

- Affected versions and modules
- Vulnerability type and severity assessment
- Reproduction steps (minimal)
- Proof-of-concept or logs (redact real secrets and personal data)
- Suggested fix (optional)

## Coordinated Disclosure

- We aim to acknowledge reports within 48 hours and share an initial assessment.
- Please allow maintainers reasonable time to investigate and ship a fix before public disclosure; we will coordinate disclosure timing with you.
- With your permission, we credit reporters in the release notes.

## Safe Harbor

We consider good-faith security research that follows this policy authorized. We will not pursue legal action for accidental, non-malicious impact caused by research that avoids privacy violations, data destruction, service disruption and unauthorized access beyond what is needed to demonstrate a vulnerability.

## Known Security Design

- All passwords are stored with BCrypt hashing (`$2a$10$`); plaintext storage is prohibited; the server-side password policy is enforced on self-registration, self-service password change and admin user creation/reset; login failure logs record only the username and never any password information
- Public self-registration is disabled by default (`AUTH_REGISTRATION_ENABLED=false`); accounts are created by administrators through the validated admin user API (DTO field whitelist, role existence check, password policy, no mass assignment)
- `JWT_SECRET` must be injected via environment variable (length ≥ 32; startup fails if missing); hardcoding it in configuration files or using public default values is prohibited
- JWT tokens carry a `tokenVersion` claim; the gateway, Java services and AI service validate the live account status, deletion flag and `token_version` against the database, so password changes, admin password resets, role changes and account disabling immediately revoke all existing tokens (legacy tokens without `tokenVersion` are rejected)
- API gateway global JWT authentication (whitelist only covers login/registration/health check) + CORS whitelist (`CORS_ALLOWED_ORIGINS` configurable); the gateway strips client-forged identity headers
- Scoped API tokens (`mes_pat_`) are stored only as SHA-256 hashes with prefix, validated permission-code scopes, expiry and revocation; they are constrained to selected scopes regardless of the owner's role, cannot call `@RequireRole`-only endpoints, and validate live owner status/revocation/expiry at the gateway (Redis cache), Java services and AI service (fail closed); see [docs/API_TOKENS.md](docs/API_TOKENS.md)
- Business endpoints use fine-grained authorization via `@RequirePermission` / `@RequireRole`; explicit read permissions protect dashboard, device/alarm, report, base data and inventory endpoints (`dashboard`, `device:view`, `report:view`, `basic:view`, `inventory:view`); the ADMIN role is allowed everything
- WebSocket handshake validates JWT (recommended `Sec-WebSocket-Protocol: mes-token, <jwt>`, compatible with `/api/ws/**?token=`); unauthorized connections are rejected
- The gateway and services share the Redis DB 0 logout blacklist; blacklist checks are fail-closed by default when Redis is unavailable (`mes.security.blacklist.fail-closed=true`, can be explicitly relaxed for availability), and the AI service also checks the blacklist
- The AI service binds to 127.0.0.1 by default (containers explicitly set `AI_HOST=0.0.0.0`), requires a valid JWT plus live account/RBAC permission checks on every endpoint, and reads device/process data through backend APIs with the user's token instead of querying business tables directly
- AI mutating operations require a human confirmation token (HMAC-bound to the caller user, tool name, parameters and expiry, single-use nonce to prevent replay), and the server verifies the user's JWT permissions; AI model inference uses ONNX and the Pickle fallback is disabled unless explicitly enabled with `AI_ALLOW_PICKLE_MODEL=true`
- Personal settings are stored separately in `sys_user.settings` instead of reusing `avatar`; user password hashes are no longer returned by `/auth/info`
- MQTT access is authenticated and authorized: EMQX built-in database authentication (`mes-gateway` subscriber, `mes-device` publisher) with default-deny ACL, no anonymous access; port 1883 binds to 127.0.0.1 by default (`MQTT_BIND_ADDRESS` can be set to `0.0.0.0` for LAN devices after enabling TLS/firewall controls)
- Default infrastructure credentials have been removed: MySQL/Redis/InfluxDB/EMQX/MQTT passwords must be explicitly configured in `.env` (missing values cause compose startup to fail); frontend nginx sends security headers (CSP, X-Frame-Options, nosniff, Referrer-Policy, Permissions-Policy) and AI error responses do not expose raw exceptions or internal details

- Structured audit logging (`sys_audit_log`) records authentication, token lifecycle, admin changes, webhook operations and AI write confirmations without secrets; rows are append-only through the API and retained for 180 days by default (`mes.audit.retention-days`)
- OIDC login uses single-use Redis-backed `state` validation, server-side code exchange and userinfo lookup; auto-provisioned accounts receive the `USER` role only and disabled accounts are rejected
- Per-user permission overrides (`sys_user_permission`) layer ALLOW/DENY on top of role permissions with DENY precedence and are restricted to administrators
- Webhook secrets are never returned by list APIs; outbound deliveries use HMAC-SHA256 signatures (`X-MES-Timestamp` + body), bounded retries, no redirect following and timeouts; receivers should validate timestamps and deduplicate on `X-MES-Event-Id`
- Prometheus metrics are exposed at `/actuator/prometheus` (Java) and `/metrics` (AI) for private-network scraping only; never expose actuator endpoints through public ingress
## Remediation Process

1. Maintainers respond within 48 hours after confirming the vulnerability
2. The fix is prepared on a private branch or fork, merged into `master` after verification, and a patch version is released
3. After the fix release, update the CHANGELOG and record it in the Release notes
