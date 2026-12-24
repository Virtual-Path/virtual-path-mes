[English](README.md) | **简体中文**

# mes-common — 公共模块

被所有 Java 微服务依赖的基础组件库。

## 组件清单

### 安全（security）

| 类 | 说明 |
|-----|------|
| `JwtUtils` | JWT 签发/解析（HS256/384/512 按密钥长度）；启动校验 `JWT_SECRET` ≥ 32 字符，缺失拒绝启动 |
| `TokenAuthFilter` | 全局认证过滤器：白名单由 `mes.security.whitelist` 配置（默认 `/auth/login,/auth/register,/actuator/health`），解析 Bearer → `UserContext`；要求 `tokenVersion` 声明并实时校验账号状态/Token 版本；仅 `mes.security.websocket-path`（默认 `/ws/**`）额外接受 `Sec-WebSocket-Protocol` / `?token=` |
| `WebSocketTokenSupport` | WebSocket 握手取 Token 工具：子协议头 `bearer, <token>` / `bearer.<token>` 与 `?token=`，**仅**在 WS 路径生效 |
| `TokenBlacklistChecker` | Token 黑名单检查接口（登出/改密后失效） |
| `RedisTokenBlacklistChecker` | Redis 黑名单实现（`auth:blacklist:<sha256>`，TTL = Token 剩余有效期），Redis 不可用时默认 fail-closed 拒绝请求（`mes.security.blacklist.fail-closed=false` 可显式降级放行并告警） |
| `SecurityInterceptor` | 权限拦截器：读取 `@RequireRole` / `@RequirePermission`（方法级优先于类级），ADMIN 全量放行 |
| `PermissionService` | 权限码查询（sys_role_permission → sys_permission），有界本地缓存（默认 5 分钟 TTL + 1000 条上限），按实时 `role_id` 校验缓存使角色变更跨服务立即生效 |
| `UserContext` | ThreadLocal 用户上下文（userId/username/role） |
| `@RequireRole` / `@RequirePermission` | 权限注解 |

### 结果与异常

| 类 | 说明 |
|-----|------|
| `Result<T>` | 统一返回 `{code, message, data}`（200 成功） |
| `PageResult<T>` | 分页结果 |
| `BizException` | 业务异常（HTTP 400） |
| `ErrorCode` | 错误码枚举 |
| `GlobalExceptionHandler` | 全局异常处理：业务 400 / 未认证 401 / 其他 500（不泄露内部细节） |

### 实体与 Mapper

- `BaseEntity`：id / createTime / updateTime / deleted（物理删除）
- `User` / `Role` / `Permission` / `Menu` / `RolePermission` / `Bom` / `BomItem` / `Material` / `Inventory`（`availableQuantity` 为 DB 生成列，`@TableField(exist=false)`）/ `InventoryTransaction` / `Workstation` / `ProductionLine`
- 对应 `com.mes.common.mapper.*` Mapper 接口

### 工具

- 雪花 ID 配置（`MybatisPlusConfig`，`id-type: assign_id`）

## 安全配置项

| 配置项 | 默认值 | 说明 |
|-------|-------|------|
| `mes.security.whitelist` | 网关 `/api/auth/login,/api/auth/register,/api/auth/health`；业务服务 `/auth/login,/auth/register,/actuator/health` | 免鉴权路径，各服务在 `application.yml` 中显式声明 |
| `mes.security.websocket-path` | 网关 `/api/ws/**`；业务服务 `/ws/**` | 允许从子协议头 / `?token=` 读取 Token 的路径 |
| `mes.security.permission-cache.ttl-ms` | `300000` | 权限缓存 TTL |
| `mes.security.permission-cache.max-size` | `1000` | 权限缓存条目上限 |
| `mes.security.blacklist.fail-closed` | `true` | Redis 黑名单查询失败时拒绝请求；设为 `false` 可显式降级放行并告警 |

## 单元测试

```bash
mvn test -pl mes-common
```

共 52 个单元测试，覆盖 `JwtUtilsTest`、`JwtUtilsExpiryTest`、`ResultTest`、`TokenAuthFilterTest`、`WebSocketTokenSupportTest`、`RedisTokenBlacklistCheckerTest` 与 `PermissionServiceCacheTest`（Token 签发/解析/过期/防篡改/跨密钥拒绝、`tokenVersion`/账号状态校验、认证过滤器、WebSocket Token 提取、黑名单 fail-closed 与按角色校验的权限缓存行为）。

## 使用

```xml
<dependency>
    <groupId>com.mes</groupId>
    <artifactId>mes-common</artifactId>
</dependency>
```

所有微服务启动时自动扫描（`@MapperScan("com.mes.common.mapper")` + Filter/Interceptor 自动注册）。

## 相关文档

- [安全设计](../SECURITY.zh-CN.md)
- [开发指南](../docs/DEVELOPMENT.zh-CN.md)

*最后更新: 2026-12-22*

---

## 新增能力

- `AuditService` / `AuditLog`：只追加 `sys_audit_log` 写入与结构化 `AUDIT` 日志（绝不记录密钥）；`SysAuditLogMapper`。
- `OutboxService`：事务型 Outbox 写入，生成规范事件信封（`sys_outbox_event`）。
- `SysApiToken`、`SysUserPermission`、`SysOutboxEvent`、`SysWebhookSubscription`、`SysWebhookDelivery` 实体与 Mapper。
- `PermissionService`：API 令牌 scopes 校验、禁止 API 令牌访问仅限角色接口，以及按用户 ALLOW/DENY 覆盖（DENY 优先）。
- `TokenAuthFilter`：API 令牌数据库校验、拒绝 `/auth/**` 自助接口、最近使用时间更新与审计日志；`/actuator/prometheus` 加入内网指标抓取白名单。
