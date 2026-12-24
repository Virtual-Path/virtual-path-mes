[English](SSO_OIDC.md) | **简体中文**

# SSO / OIDC 登录

`mes-auth` 在本地用户名 / 密码账号之外支持通用 OpenID Connect 授权码登录（`#75`），默认关闭。

## 配置

在 `mes-auth` 上设置环境变量（或等价 `mes.oidc.*` 配置），并确保公开回调地址可经网关访问：

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `MES_OIDC_ENABLED` / `mes.oidc.enabled` | `false` | 总开关 |
| `mes.oidc.provider-name` | `OIDC` | 登录按钮显示的提供商名称 |
| `mes.oidc.issuer-uri` | 空 | OIDC Issuer；通过 `/.well-known/openid-configuration` 自动发现缺失的端点 |
| `mes.oidc.authorization-endpoint` | 空 | 可选，显式授权端点 |
| `mes.oidc.token-endpoint` | 空 | 可选，显式 Token 端点 |
| `mes.oidc.userinfo-endpoint` | 空 | 可选，显式 UserInfo 端点 |
| `mes.oidc.client-id` | 空 | OIDC Client ID |
| `mes.oidc.client-secret` | 空 | OIDC Client Secret（机密客户端） |
| `mes.oidc.redirect-uri` | `http://localhost:9090/api/auth/oidc/callback` | 必须与 IdP 客户端回调地址一致 |
| `mes.oidc.frontend-callback-url` | `http://localhost:3000/oidc/callback` | 回调完成后浏览器跳转地址 |
| `mes.oidc.scope` | `openid profile email` | 请求的 Scope |
| `mes.oidc.auto-provision` | `true` | 首次登录的 IdP 用户自动创建本地 `USER` 账号 |

公开端点 `/api/auth/oidc/config`、`/api/auth/oidc/authorize`、`/api/auth/oidc/callback` 已加入网关与认证服务白名单。回调会校验存储在 Redis（5 分钟 TTL）中的一次性 `state`，服务端换取 Token、获取 UserInfo，按用户名或邮箱关联本地用户，并签发带 `authMethod=oidc` 的普通 MES JWT。登录成功 / 失败会写入审计日志（`auth.login`）。

## 登录页

当 `/api/auth/oidc/config` 返回 `enabled=true` 时，登录页在密码表单下方显示“使用 {provider} 单点登录”按钮。回调后浏览器跳转至 `/oidc/callback#token=...`，前端保存 Token 后立即清理地址栏 hash。

## 身份映射与安全说明

- 用户名依次取 `preferred_username`、邮箱、`oidc_<sub>`；非法字符替换为 `_`，最长 50 字符。
- 已存在相同用户名或邮箱的本地用户会被关联；禁用账号会被拒绝。
- 不会自动授予 `ADMIN` 角色；首次登录后请在 MES 中分配角色与权限。
- 生产环境 Issuer、回调地址与网关必须使用 HTTPS；客户端密钥通过密钥管理或环境变量注入，禁止提交到仓库。
- 发现文档缓存 5 分钟；若认证服务无法访问 Issuer，请显式配置端点。
