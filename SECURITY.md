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

- All passwords are stored with BCrypt hashing (`$2a$10$`); plaintext storage is prohibited; login / password change / admin account creation all verify with BCrypt
- Login failure logs record only the username and never record any password information
- `JWT_SECRET` must be injected via environment variable (length ≥ 32; startup fails if missing); hardcoding it in configuration files or using public default values is prohibited
- API gateway global JWT authentication (whitelist only covers login/registration/health check) + CORS whitelist (`CORS_ALLOWED_ORIGINS` configurable)
- Business endpoints use fine-grained authorization via `@RequirePermission` / `@RequireRole`; the ADMIN role is allowed everything
- WebSocket handshake validates JWT (recommended `Sec-WebSocket-Protocol: mes-token, <jwt>`, compatible with `/api/ws/**?token=`); unauthorized connections are rejected
- The gateway and services share the Redis DB 0 logout blacklist; the AI service also checks the blacklist and no longer exposes a public network port directly (binds to 127.0.0.1 by default)
- Personal settings are stored separately in `sys_user.settings` instead of reusing `avatar`; user password hashes are no longer returned by `/auth/info`
- AI mutating operations require a human confirmation token (HMAC-bound to the tool name and parameters), and the server verifies the user's JWT permissions
- Default infrastructure credentials have been removed: MySQL/Redis/InfluxDB/EMQX passwords must be explicitly configured in `.env` (missing values cause compose startup to fail)

## Remediation Process

1. Maintainers respond within 48 hours after confirming the vulnerability
2. The fix is prepared on a private branch or fork, merged into `master` after verification, and a patch version is released
3. After the fix release, update the CHANGELOG and record it in the Release notes
