[English](SECURITY.md) | **简体中文**

# 安全政策 (Security Policy)

## 支持的版本

| 版本 | 支持状态 |
|------|----------|
| v1.1.x | 积极维护 |
| 旧版本 | 不提供安全补丁 |

## 报告漏洞

**请勿在公开的 Issue 或 Discussions 中提交安全漏洞细节。**

请通过 [GitHub 私密漏洞报告](https://github.com/Virtual-Path/virtual-path-mes/security/advisories/new) 私下提交漏洞。若该入口暂时不可用，可提交一个不含漏洞细节的最小公开 Issue，请维护者提供私密沟通渠道。

### 报告内容建议

- 受影响的版本与模块
- 漏洞类型与严重程度评估
- 复现步骤（最小化）
- 概念验证或日志（请先脱敏真实密钥与个人数据）
- 修复建议（可选）

## 协同披露

- 我们会在确认后 48 小时内响应并给出初步评估。
- 请给维护者合理的时间调查与发布修复，再公开披露；披露时间将与报告者协商。
- 经报告者同意后，我们会在发布说明中致谢。

## 善意研究保护

对于遵守本政策的善意安全研究，我们视为获得授权；对于不涉及隐私侵犯、数据破坏、服务中断以及超出验证漏洞所需范围的未授权访问且无恶意影响的研究，我们不会追究法律责任。

## 已知安全设计

- 密码统一 BCrypt 加密存储（`$2a$10$`），禁止明文落库；自助注册、改密与管理员建号/重置密码均执行服务端密码强度策略；登录失败日志仅记录用户名，不记录任何密码信息
- 公开自助注册默认关闭（`AUTH_REGISTRATION_ENABLED=false`）；账号由管理员通过受校验的用户管理接口创建（DTO 字段白名单、角色存在性校验、密码策略，避免批量赋值）
- `JWT_SECRET` 强制环境变量注入（长度 ≥ 32，缺失启动失败），禁止硬编码于配置文件或使用公开默认值
- JWT 携带 `tokenVersion` 声明；网关、Java 服务与 AI 服务均实时校验账号状态、删除标记与 `token_version`，改密、管理员重置密码、角色变更、禁用账号会立即使该用户全部旧 Token 失效（缺少 `tokenVersion` 的旧 Token 一律拒绝）
- API 网关全局 JWT 鉴权（白名单仅登录/注册/健康检查）+ CORS 白名单（`CORS_ALLOWED_ORIGINS` 可配）；网关剥离客户端伪造的身份头
- 限定范围的 API 令牌（`mes_pat_`）仅以 SHA-256 哈希存储并记录前缀、经校验的权限码 scopes、有效期与吊销状态；无论所有者角色如何都严格受所选 scopes 限制，不能调用仅限角色的接口，网关（Redis 缓存）、Java 服务与 AI 服务均实时校验所有者状态、吊销与过期（fail-closed）；详见 [docs/API_TOKENS.zh-CN.md](docs/API_TOKENS.zh-CN.md)
- 业务接口按 `@RequirePermission` / `@RequireRole` 细粒度鉴权，看板、设备/告警、报表、基础数据与库存读接口均要求显式权限（`dashboard`、`device:view`、`report:view`、`basic:view`、`inventory:view`），ADMIN 角色全量放行
- WebSocket 握手校验 JWT（推荐 `Sec-WebSocket-Protocol: mes-token, <jwt>`，兼容 `/api/ws/**?token=`），未授权连接拒绝
- 网关与服务共用 Redis DB 0 登出黑名单；Redis 不可用时黑名单校验默认 fail-closed（`mes.security.blacklist.fail-closed=true`，可按可用性权衡显式放宽），AI 服务同样校验黑名单
- AI 服务默认仅绑定 127.0.0.1（容器通过 `AI_HOST=0.0.0.0` 显式开放），全部接口要求有效 JWT 且实时校验账号状态与后端 RBAC 权限码；AI 分析通过用户 JWT 调用后端 API 读取设备/工艺数据，不再直连业务库绕过权限
- AI 变更操作必须经人工确认令牌（HMAC 绑定调用用户、工具名、参数与有效期，一次性 nonce 防重放），且服务端校验用户 JWT 权限；模型推理使用 ONNX，Pickle 回退默认禁用（仅 `AI_ALLOW_PICKLE_MODEL=true` 显式开启）
- 个人设置独立存 `sys_user.settings`，不再复用 `avatar`；用户密码哈希不随 `/auth/info` 返回
- MQTT 接入启用认证与授权：EMQX 内置数据库认证（`mes-gateway` 订阅账号、`mes-device` 发布账号）+ 默认拒绝 ACL，禁止匿名访问；1883 端口默认仅绑定 127.0.0.1（局域网设备接入需显式设置 `MQTT_BIND_ADDRESS=0.0.0.0`，并启用 TLS 与防火墙控制）
- 基础设施默认凭据已移除：MySQL/Redis/InfluxDB/EMQX/MQTT 密码必须在 `.env` 中显式配置（缺失 compose 启动失败）；前端 nginx 下发安全响应头（CSP、X-Frame-Options、nosniff、Referrer-Policy、Permissions-Policy），AI 错误响应不暴露原始异常或内部细节

- 结构化审计日志（`sys_audit_log`）记录认证、令牌生命周期、管理员变更、Webhook 操作与 AI 写操作确认，绝不记录密钥；应用接口只追加，默认保留 180 天（`mes.audit.retention-days`）
- OIDC 登录使用 Redis 一次性 `state` 校验、服务端换取 Token 与 UserInfo 查询；自动创建的账号仅拥有 `USER` 角色，禁用账号会被拒绝
- 按用户权限覆盖（`sys_user_permission`）在角色权限之上叠加 ALLOW/DENY，DENY 优先，仅管理员可配置
- Webhook 列表接口绝不返回密钥；出站投递使用 HMAC-SHA256 签名（`X-MES-Timestamp` + 请求体）、有界重试、不跟随重定向并设置超时；接收端应校验时间戳并按 `X-MES-Event-Id` 去重
- Prometheus 指标通过 `/actuator/prometheus`（Java）与 `/metrics`（AI）仅供内网抓取；禁止通过公网 Ingress 暴露 Actuator 端点
## 修复流程

1. 维护者确认漏洞后 48 小时内响应
2. 修复在私有分支或 Fork 中完成，验证后合并 `master` 并发布补丁版本
3. 修复发布后更新 CHANGELOG 并在 Release 说明中记录
