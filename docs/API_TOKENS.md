**English** | [简体中文](API_TOKENS.zh-CN.md)

# Scoped API Tokens

Scoped API tokens let external systems, scripts and service accounts call Virtual Path MES APIs without sharing a user's interactive login session.

Related: [Integration Architecture](INTEGRATION_ARCHITECTURE.md) · [Security Policy](../SECURITY.md) · [mes-auth README](../mes-auth/README.md)

## Format and Storage

- Raw token format: `mes_pat_<base64url(32 random bytes)>` (prefix `mes_pat_`).
- The plaintext token is returned **only once** in the create response.
- `sys_api_token` stores only `token_hash` (SHA-256 hex), `token_prefix` (first 16 characters for identification), scopes, owner, expiry, revocation and last-used timestamps.
- Active token metadata is cached in Redis at `auth:api-token:<token_hash>` for the Spring Cloud Gateway; the cache is warmed on `mes-auth` startup and deleted on revocation.
- Java services verify the database row on every request (final authority, including revocation, expiry and owner account status); the AI service validates `sys_api_token` directly and fails closed.

## Scopes

- Scopes are existing permission codes from `sys_permission` (`dashboard`, `device:view`, `report:view`, `workorder:view`, `quality:view`, `planning:view`, `basic:view`, `inventory:view`, etc.) and must exist and be enabled when the token is created.
- An API token is **not** an interactive user session: its access is limited to the selected scopes even if the creator is an `ADMIN`.
- Role-only endpoints (`@RequireRole`, for example user/role/token management) reject API tokens.
- Some self-service endpoints under `/auth/*` (profile, password, settings, info, logout) require a normal JWT login; `/api/auth/**` requests with an API token are rejected (gateway returns 403 and each service rejects `/auth/**` before account logic runs); token management itself is admin-only.

## Admin API

All endpoints require an administrator JWT (`ADMIN` role and `user:manage` permission).

| Method | Path | Description |
| --- | --- | --- |
| GET | `/api/auth/api-token/list` | List tokens (metadata only, never the plaintext or hash) |
| POST | `/api/auth/api-token` | Create a token; response includes plaintext `token` once |
| DELETE | `/api/auth/api-token/{id}` | Revoke a token immediately |

Create request:

```json
{
  "name": "ERP work-order sync",
  "scopes": ["dashboard", "workorder:view", "quality:view"],
  "expiresInDays": 90
}
```

Create response (excerpt):

```json
{
  "code": 200,
  "data": {
    "id": "1850...",
    "name": "ERP work-order sync",
    "tokenPrefix": "mes_pat_AbCdEf12",
    "scopes": ["dashboard", "workorder:view", "quality:view"],
    "expiresAt": "2027-03-20T12:00:00",
    "active": true,
    "token": "mes_pat_..."
  }
}
```

## Calling APIs

Use the raw token as a Bearer token:

```bash
curl -H "Authorization: Bearer mes_pat_<token>" \
  http://localhost:9090/api/dashboard/devices
```

The same token can call AI service endpoints covered by its scopes, because AI tools forward the token to backend APIs.

## Admin UI

Sign in as an administrator and open **System → API Tokens** (`/api-token`). The page lists tokens with prefix, scopes, status, expiry, last-used time and creator; it allows creating tokens (with scope and expiry selection) and revoking active tokens. Copy the plaintext token from the creation dialog immediately; it cannot be recovered later.

## Security Checklist

- Grant only the minimum required scopes; prefer separate tokens per integration.
- Set a short expiry for temporary integrations and rotate tokens regularly.
- Revoke tokens immediately when an integration is retired or a secret may be exposed.
- Store tokens in a secret manager or environment variable; never commit them to git or embed them in browser code.
- Disabling/deleting the owning user invalidates tokens (Java services and AI service validate owner status; gateway rejects once cache is refreshed/expired — revoke explicitly when disabling an owner).
- If Redis is unavailable the gateway rejects API token requests (fail closed) until the cache is restored; `mes-auth` re-warms cache entries on startup.

## Audit Trail

Token creation, revocation and successful usage emit structured `AUDIT` logger entries (`action=api_token.create|revoke|use`, actor, token id/prefix, target path and result) without raw secrets and persist rows to `sys_audit_log`; administrators can query/export them from **System -> Audit Logs** (`/audit-log`). See [AUDIT_LOG.md](AUDIT_LOG.md).
