[English](SECURITY.md) | **简体中文**

# 安全政策 (Security Policy)

## 支持的版本

| 版本 | 支持状态 |
|------|----------|
| v1.0.x | 积极维护 |
| 旧版本 | 不提供安全补丁 |

## 报告漏洞

**请勿在公开的 Issue 中提交安全漏洞细节。**

如发现安全问题（如注入、认证绕过、密钥泄露、日志泄露敏感信息等），请通过以下任一方式私下报告：

- 在 GitHub 上创建**私密**问题或通过邮件联系维护者
- 在 Issue 中仅描述问题的类别与影响，不包含利用细节

### 报告内容建议

- 受影响的版本与模块
- 漏洞类型与严重程度评估
- 复现步骤（最小化）
- 修复建议（可选）

## 已知安全设计

- 密码统一 BCrypt 加密存储（`$2a$10$`），禁止明文落库；登录/改密/管理员建号均 BCrypt 校验
- 登录失败日志仅记录用户名，不记录任何密码信息
- `JWT_SECRET` 强制环境变量注入（长度 ≥ 32，缺失启动失败），禁止硬编码于配置文件或使用公开默认值
- API 网关全局 JWT 鉴权（白名单仅登录/注册/健康检查）+ CORS 白名单（`CORS_ALLOWED_ORIGINS` 可配）
- 业务接口按 `@RequirePermission` / `@RequireRole` 细粒度鉴权，ADMIN 角色全量放行
- WebSocket 握手校验 JWT（推荐 `Sec-WebSocket-Protocol: mes-token, <jwt>`，兼容 `/api/ws/**?token=`），未授权连接拒绝
- 网关与服务共用 Redis DB 0 登出黑名单；AI 服务同样校验黑名单且不再直接暴露公网端口（默认仅绑定 127.0.0.1）
- 个人设置独立存 `sys_user.settings`，不再复用 `avatar`；用户密码哈希不随 `/auth/info` 返回
- AI 变更操作必须经人工确认令牌（HMAC 绑定工具名与参数）且服务端校验用户 JWT 权限
- 基础设施默认凭据已移除：MySQL/Redis/InfluxDB/EMQX 密码必须在 `.env` 中显式配置（缺失 compose 启动失败）

## 修复流程

1. 维护者确认漏洞后 48 小时内响应
2. 修复提交至 `develop`，验证后合并 `master` 并发布补丁版本
3. 修复发布后更新 CHANGELOG 并在 Release 说明中记录
