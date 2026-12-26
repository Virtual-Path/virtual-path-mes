**English** | [简体中文](SSO_OIDC.zh-CN.md)

# SSO / OIDC Login

`mes-auth` supports generic OpenID Connect Authorization Code login alongside local username/password accounts (`#75`). The feature is disabled by default.

## Configuration

Set environment variables (or equivalent `mes.oidc.*` properties) on `mes-auth` and ensure the public callback URL is reachable through the gateway:

| Variable | Default | Description |
| --- | --- | --- |
| `MES_OIDC_ENABLED` / `mes.oidc.enabled` | `false` | Master switch |
| `mes.oidc.provider-name` | `OIDC` | Button label provider name |
| `mes.oidc.issuer-uri` | empty | OIDC issuer URL; discovery at `/.well-known/openid-configuration` fills missing endpoints |
| `mes.oidc.authorization-endpoint` | empty | Optional explicit authorization endpoint |
| `mes.oidc.token-endpoint` | empty | Optional explicit token endpoint |
| `mes.oidc.userinfo-endpoint` | empty | Optional explicit userinfo endpoint |
| `mes.oidc.client-id` | empty | OIDC client ID |
| `mes.oidc.client-secret` | empty | OIDC client secret (confidential client) |
| `mes.oidc.redirect-uri` | `http://localhost:9090/api/auth/oidc/callback` | Must match the IdP client redirect URI |
| `mes.oidc.frontend-callback-url` | `http://localhost:3000/oidc/callback` | Browser redirect target after callback |
| `mes.oidc.scope` | `openid profile email` | Requested scopes |
| `mes.oidc.auto-provision` | `true` | Create a local `USER` account for first-time IdP users |

Public endpoints `/api/auth/oidc/config`, `/api/auth/oidc/authorize` and `/api/auth/oidc/callback` are whitelisted through the gateway and auth service. The callback validates single-use `state` stored in Redis (5 minute TTL), exchanges the code server-side, fetches userinfo, links by username or email, and issues a normal MES JWT with `authMethod=oidc`. Login success/failure is audited (`auth.login`).

## Login page

When `/api/auth/oidc/config` reports `enabled=true`, the login page shows a "Sign in with {provider}" button below the password form. After callback the browser is redirected to `/oidc/callback#token=...`; the token is stored and the URL hash is cleared immediately.

## Identity mapping and security notes

- Username comes from `preferred_username`, then email, then `oidc_<sub>`; non-matching characters are replaced with `_` and truncated to 50 chars.
- Existing local users with the same username or email are linked; disabled accounts are rejected.
- Users are not granted `ADMIN` automatically; assign roles/permissions in MES after first login.
- Always use HTTPS for issuer, redirect URI and gateway in production; configure client secrets via secret manager/env, never commit them.
- Discovery responses are cached for 5 minutes; configure explicit endpoints if the issuer is not reachable from the auth service.
