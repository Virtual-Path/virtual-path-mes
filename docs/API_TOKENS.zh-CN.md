[English](API_TOKENS.md) | **简体中文**

# 限定范围的 API 令牌

限定范围的 API 令牌用于让外部系统、脚本与服务账号调用 Virtual Path MES API，而无需共享用户的交互式登录会话。

相关文档：[集成架构方案](INTEGRATION_ARCHITECTURE.zh-CN.md) · [安全策略](../SECURITY.zh-CN.md) · [mes-auth README](../mes-auth/README.zh-CN.md)

## 格式与存储

- 明文令牌格式：`mes_pat_<base64url(32 字节随机数)>`（前缀 `mes_pat_`）。
- 明文令牌**仅在创建响应中返回一次**。
- `sys_api_token` 只保存 `token_hash`（SHA-256 十六进制）、`token_prefix`（前 16 位用于展示）、权限范围、所有者、过期时间、吊销时间与最近使用时间。
- Spring Cloud Gateway 通过 Redis 缓存 `auth:api-token:<token_hash>` 校验活跃令牌；`mes-auth` 启动时预热缓存，吊销时删除缓存。
- Java 服务每次请求都会校验数据库记录（最终依据，包括吊销、过期与所有者账号状态）；AI 服务直接校验 `sys_api_token` 表并 fail-closed。

## 权限范围

- 权限范围必须来自 `sys_permission` 中已存在且启用的权限码（`dashboard`、`device:view`、`report:view`、`workorder:view`、`quality:view`、`planning:view`、`basic:view`、`inventory:view` 等）。
- API 令牌**不是**交互式用户会话：即使创建者是 `ADMIN`，其访问范围也严格受所选 scopes 限制。
- 仅限角色的接口（`@RequireRole`，例如用户 / 角色 / 令牌管理）会拒绝 API 令牌。
- `/auth/*` 下的个人自助接口（个人资料、改密、设置、当前用户信息、登出）面向普通 JWT 登录，使用 API Token 访问 `/api/auth/**` 会被拒绝（网关返回 403，各服务在进入账号逻辑前即拒绝 `/auth/**`）；令牌管理接口本身仅管理员可访问。

## 管理员 API

所有接口都需要管理员 JWT（`ADMIN` 角色与 `user:manage` 权限）。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| GET | `/api/auth/api-token/list` | 查询令牌列表（仅元数据，不返回明文或哈希） |
| POST | `/api/auth/api-token` | 创建令牌；响应中仅返回一次明文 `token` |
| DELETE | `/api/auth/api-token/{id}` | 立即吊销令牌 |

创建请求：

```json
{
  "name": "ERP 工单同步",
  "scopes": ["dashboard", "workorder:view", "quality:view"],
  "expiresInDays": 90
}
```

创建响应（节选）：

```json
{
  "code": 200,
  "data": {
    "id": "1850...",
    "name": "ERP 工单同步",
    "tokenPrefix": "mes_pat_AbCdEf12",
    "scopes": ["dashboard", "workorder:view", "quality:view"],
    "expiresAt": "2027-03-20T12:00:00",
    "active": true,
    "token": "mes_pat_..."
  }
}
```

## 调用接口

将明文令牌作为 Bearer Token 使用：

```bash
curl -H "Authorization: Bearer mes_pat_<token>" \
  http://localhost:9090/api/dashboard/devices
```

同一令牌也可调用其 scopes 覆盖的 AI 服务接口，因为 AI 工具会携带该令牌访问后端 API。

## 管理界面

管理员登录后进入 **系统管理 → API 令牌**（`/api-token`）。页面展示令牌名称、前缀、权限范围、状态、过期时间、最后使用时间与创建人，支持创建（选择权限范围与有效期）及吊销。创建后请立即在弹窗中复制明文令牌，之后无法再次查看。

## 安全检查清单

- 仅授予最小必要权限，不同集成使用独立令牌。
- 临时集成设置较短有效期并定期轮换令牌。
- 集成下线或怀疑泄露时立即吊销令牌。
- 将令牌保存在密钥管理服务或环境变量中，不要提交到 git 或写入浏览器代码。
- 禁用 / 删除所有者账号后，Java 服务与 AI 服务会立即拒绝其令牌；禁用所有者时建议同时显式吊销令牌。
- Redis 不可用时网关会拒绝 API 令牌请求（fail-closed），待缓存恢复后可用；`mes-auth` 重启时会自动重新预热缓存。

## 审计日志

令牌创建、吊销与成功使用会输出结构化 `AUDIT` 日志（`action=api_token.create|revoke|use`、操作者、令牌 ID / 前缀、目标路径与结果），并持久化到 `sys_audit_log`；管理员可在 **系统管理 → 审计日志**（`/audit-log`）查询与导出。详见 [AUDIT_LOG.zh-CN.md](AUDIT_LOG.zh-CN.md)。
