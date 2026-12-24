[English](README.md) | **简体中文**

# mes-auth — 认证与权限服务

用户认证、角色权限、菜单管理的统一服务（RBAC 模型）。

## 功能

- **登录/注册**：BCrypt 密码校验，签发携带 `tokenVersion` 声明的 JWT（HS256/384/512 由密钥长度决定）；公开自助注册默认关闭（`AUTH_REGISTRATION_ENABLED=false`）
- **登录保护**：Redis 失败计数 + Token 黑名单（15 分钟窗口内连续失败 5 次锁定 15 分钟，Redis 异常时本地内存兜底）；登出将当前 Token 加入黑名单，改密/重置密码、角色变更、禁用账号会递增 `token_version` 并立即使全部旧 Token 失效
- **用户管理**：创建/更新/重置密码/列表/角色分配均使用校验 DTO、服务端 `PasswordPolicy`、角色存在性校验与 BCrypt 加密
- **角色权限**：角色 CRUD、权限分配（分配后即时清除权限缓存）
- **菜单管理**：按当前用户权限码过滤菜单（ADMIN 全量），管理员 CRUD
- **权限码查询**：`/auth/user/permissions`（前端 v-permission 指令数据源）
- **限定范围 API 令牌**：管理员可创建 `mes_pat_` 令牌（SHA-256 哈希存储、权限码 scopes、有效期、立即吊销），活跃元数据缓存到 Redis 供网关校验，服务启动时自动预热

## 技术栈

Spring Boot 3.3.13 · MyBatis-Plus · Druid · Redis · jjwt · Knife4j

## 端口

`8081`

## 核心接口

| 方法 | 路径 | 说明 | 鉴权 |
|------|------|------|------|
| POST | `/auth/login` | 登录（返回 token + 用户信息） | 白名单 |
| POST | `/auth/register` | 注册（默认关闭，需 `AUTH_REGISTRATION_ENABLED=true` 开启） | 白名单 |
| POST | `/auth/logout` | 登出（当前 Token 加入黑名单） | Bearer |
| GET | `/auth/info` | 当前用户信息 | Bearer |
| PUT | `/auth/profile` | 更新个人资料 | Bearer |
| PUT | `/auth/password` | 修改密码 | Bearer |
| GET/PUT | `/auth/settings` | 读取/保存个人设置 | Bearer |
| GET | `/auth/user/list` | 用户列表 | ADMIN |
| GET | `/auth/user/{id}` | 用户详情 | ADMIN |
| POST | `/auth/user` | 创建用户 | ADMIN |
| PUT/DELETE | `/auth/user/{id}` | 更新/删除用户 | ADMIN |
| PUT | `/auth/user/{id}/role` | 分配角色 | ADMIN |
| GET | `/auth/menu/user` | 当前用户菜单 | Bearer |
| GET/POST/PUT/DELETE | `/auth/menu*` | 菜单管理 | ADMIN |
| GET | `/auth/role/list` | 角色列表 | ADMIN |
| PUT | `/auth/role/{id}/permissions` | 分配权限 | ADMIN |
| GET | `/auth/permission/list` | 权限码列表 | ADMIN |
| GET | `/auth/user/permissions` | 当前用户权限码 | Bearer |
| GET | `/auth/api-token/list` | API 令牌列表（仅元数据） | ADMIN + `user:manage` |
| POST | `/auth/api-token` | 创建 API 令牌（明文仅返回一次） | ADMIN + `user:manage` |
| DELETE | `/auth/api-token/{id}` | 吊销 API 令牌 | ADMIN + `user:manage` |

## 配置

```yaml
jwt:
  secret: ${JWT_SECRET:}     # 必填，从根目录 .env 自动读取
```

## 目录结构

```
src/main/java/com/mes/auth/
├── AuthApplication.java
├── controller/   # Auth/User/Role/Menu/Permission/ApiToken 控制器
├── service/      # AuthService（登录/注册/黑名单）、ApiTokenService
└── mapper/       # UserMapper 等
```

## 相关文档

- [数据库设计（sys_user/sys_role/sys_permission/sys_menu/sys_api_token）](../docs/DATABASE.zh-CN.md)
- [限定范围的 API 令牌](../docs/API_TOKENS.zh-CN.md)
- [安全设计](../SECURITY.zh-CN.md)

*最后更新: 2026-12-23*

---

## 新增能力（集成基线）

- **OIDC 单点登录**：`/auth/oidc/config`、`/auth/oidc/authorize`、`/auth/oidc/callback`（公开白名单）；Redis 一次性 state、Issuer 自动发现、服务端换取 Token、UserInfo 映射与可选 USER 自动创建；详见 `docs/SSO_OIDC.zh-CN.md`。
- **审计日志**：`/auth/audit-log/page` 与 `/auth/audit-log/export`（ADMIN + `user:manage`）；只追加 `sys_audit_log` 与 180 天保留清理任务；详见 `docs/AUDIT_LOG.zh-CN.md`。
- **Webhook**：`/auth/webhook/subscriptions` 增删改查、密钥轮换、测试事件、`/auth/webhook/deliveries` 历史与重放；定时 Outbox 扇出与 HMAC-SHA256 投递 Worker；详见 `docs/WEBHOOKS.zh-CN.md`。
- **按用户权限覆盖**：`GET/PUT /auth/user/{id}/permissions`（在角色权限上叠加 ALLOW/DENY，DENY 优先）。
- **调度**：`AuthApplication` 启用 `@EnableScheduling` 运行审计清理与 Webhook Worker。
- **可观测性**：`/actuator/prometheus` 供内网 Prometheus 抓取；包含 Micrometer OpenTelemetry 链路桥接。
