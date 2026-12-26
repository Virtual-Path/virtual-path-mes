[English](README.md) | **简体中文**

# Virtual Path MES 文档中心

> 当前版本：**v1.1.1** · 最后更新：2026-12-22

## 项目入口

| 文档 | 英文版 | 说明 |
| --- | --- | --- |
| [README.zh-CN.md](../README.zh-CN.md) | [README.md](../README.md) | 简体中文 README：项目简介、动态演示、核心能力、架构、快速开始与界面预览 |
| [ROADMAP.zh-CN.md](./ROADMAP.zh-CN.md) | [ROADMAP.md](./ROADMAP.md) | 公开路线图：v1.2.0 / v1.3.0 里程碑与 Good First Issues |
| [CHANGELOG.zh-CN.md](./CHANGELOG.zh-CN.md) | [CHANGELOG.md](./CHANGELOG.md) | 版本更新日志（含 v1.1.1：安全加固、MES 核心业务、登录页焕新） |
| [DEVELOPMENT.zh-CN.md](./DEVELOPMENT.zh-CN.md) | [DEVELOPMENT.md](./DEVELOPMENT.md) | 开发指南：环境搭建、技术栈、API 调试、端口说明 |
| [FRONTEND.zh-CN.md](./FRONTEND.zh-CN.md) | [FRONTEND.md](./FRONTEND.md) | 前端架构与 i18n 贡献者指南：路由、权限、状态管理、主题与翻译流程 |
| [DEVICE_CONNECTIVITY.zh-CN.md](./DEVICE_CONNECTIVITY.zh-CN.md) | [DEVICE_CONNECTIVITY.md](./DEVICE_CONNECTIVITY.md) | 设备连接指南：MQTT、Modbus TCP / OPC UA / SECS-GEM 适配器、配置参考、模板与故障排查 |
| [INTEGRATION_ARCHITECTURE.zh-CN.md](./INTEGRATION_ARCHITECTURE.zh-CN.md) | [INTEGRATION_ARCHITECTURE.md](./INTEGRATION_ARCHITECTURE.md) | 集成模块化方案：契约、事件信封、连接器边界、安全、测试与阶段计划 |
| [contracts/README.zh-CN.md](../contracts/README.zh-CN.md) | [README.md](../contracts/README.md) | 跨语言 JSON Schema 事件信封、设备负载契约、示例与契约测试 |
| [API_TOKENS.zh-CN.md](./API_TOKENS.zh-CN.md) | [API_TOKENS.md](./API_TOKENS.md) | 限定范围的 API 令牌：格式、scopes、管理员接口、AI / 网关校验与安全检查清单 |
| [AUDIT_LOG.zh-CN.md](./AUDIT_LOG.zh-CN.md) | [AUDIT_LOG.md](./AUDIT_LOG.md) | 结构化审计日志：表结构、动作、查询/导出接口、保留策略与管理界面 |
| [WEBHOOKS.zh-CN.md](./WEBHOOKS.zh-CN.md) | [WEBHOOKS.md](./WEBHOOKS.md) | 事务型 Outbox、Webhook 订阅、HMAC 签名校验与重放 |
| [SSO_OIDC.zh-CN.md](./SSO_OIDC.zh-CN.md) | [SSO_OIDC.md](./SSO_OIDC.md) | 通用 OIDC 单点登录配置、身份映射与安全说明 |
| [AI_OPERATIONS.zh-CN.md](./AI_OPERATIONS.zh-CN.md) | [AI_OPERATIONS.md](./AI_OPERATIONS.md) | 可插拔 LLM 提供商、异常/RUL、预测性维护、知识库、指标与评估 |
| [OBSERVABILITY.zh-CN.md](./OBSERVABILITY.zh-CN.md) | [OBSERVABILITY.md](./OBSERVABILITY.md) | Prometheus 指标、OpenTelemetry 链路、本地 Prometheus/Grafana 栈与仪表盘 |
| [HA_DEPLOYMENT.zh-CN.md](./HA_DEPLOYMENT.zh-CN.md) | [HA_DEPLOYMENT.md](./HA_DEPLOYMENT.md) | 高可用生产拓扑、Helm Chart 用法、备份与扩展 |
| [DEPLOYMENT.zh-CN.md](./DEPLOYMENT.zh-CN.md) | [DEPLOYMENT.md](./DEPLOYMENT.md) | 部署文档：Docker Compose、环境变量、生产配置 |
| [DATABASE.zh-CN.md](./DATABASE.zh-CN.md) | [DATABASE.md](./DATABASE.md) | 数据库设计：表结构、ER 关系、初始化与迁移脚本 |
| [brand/README.zh-CN.md](./brand/README.zh-CN.md) | [brand/README.md](./brand/README.md) | 品牌视觉规范：Logo 设计理念、色彩、字体与 SVG / PNG 资产 |

## 社区与治理

| 文档 | 英文版 | 说明 |
| --- | --- | --- |
| [CONTRIBUTING.zh-CN.md](../CONTRIBUTING.zh-CN.md) | [CONTRIBUTING.md](../CONTRIBUTING.md) | 贡献流程、仓库结构、代码规范与 PR 清单 |
| [SUPPORT.zh-CN.md](../SUPPORT.zh-CN.md) | [SUPPORT.md](../SUPPORT.md) | 获取帮助、诊断命令、Bug 反馈内容与支持版本 |
| [SECURITY.zh-CN.md](../SECURITY.zh-CN.md) | [SECURITY.md](../SECURITY.md) | 安全策略与私密漏洞报告 |
| [CODE_OF_CONDUCT.zh-CN.md](../CODE_OF_CONDUCT.zh-CN.md) | [CODE_OF_CONDUCT.md](../CODE_OF_CONDUCT.md) | 社区行为准则 |

## 模块文档

| 模块 | 英文版 | 说明 |
| --- | --- | --- |
| [mes-gateway/README.zh-CN.md](../mes-gateway/README.zh-CN.md) | [README.md](../mes-gateway/README.md) | API 网关（JWT 鉴权 / 路由 / 限流 / CORS） |
| [mes-auth/README.zh-CN.md](../mes-auth/README.zh-CN.md) | [README.md](../mes-auth/README.md) | 认证与权限服务（RBAC / 个人设置） |
| [mes-workorder/README.zh-CN.md](../mes-workorder/README.zh-CN.md) | [README.md](../mes-workorder/README.md) | 工单、报工审核与 APS 排产服务 |
| [mes-process/README.zh-CN.md](../mes-process/README.zh-CN.md) | [README.md](../mes-process/README.md) | 工艺模板、工序与参数服务 |
| [mes-quality/README.zh-CN.md](../mes-quality/README.zh-CN.md) | [README.md](../mes-quality/README.md) | 质量检验、追溯与 SPC 服务 |
| [mes-dashboard/README.zh-CN.md](../mes-dashboard/README.zh-CN.md) | [README.md](../mes-dashboard/README.md) | 看板服务（设备 / 报警 / BOM / 库存 / WebSocket） |
| [mes-common/README.zh-CN.md](../mes-common/README.zh-CN.md) | [README.md](../mes-common/README.md) | 公共模块（安全 / 结果 / 实体） |
| [mes-frontend/README.zh-CN.md](../mes-frontend/README.zh-CN.md) | [README.md](../mes-frontend/README.md) | 前端应用（Vue 3 + TypeScript + i18n） |
| [mes-ai-service/README.zh-CN.md](../mes-ai-service/README.zh-CN.md) | [README.md](../mes-ai-service/README.md) | AI 服务（预测 / LLM / AI Agent / RAG） |
| [mes-device-gateway/README.zh-CN.md](../mes-device-gateway/README.zh-CN.md) | [README.md](../mes-device-gateway/README.md) | .NET 8 设备网关（MQTT + Modbus TCP / OPC UA / SECS-GEM 适配器） |
| [mes-device-gateway/templates/README.zh-CN.md](../mes-device-gateway/templates/README.zh-CN.md) | [README.md](../mes-device-gateway/templates/README.md) | 可复用边缘网关模板（Modbus TCP / OPC UA / SECS-GEM / WPF 本地测试） |
| [mes-device-simulator-wpf/README.zh-CN.md](../mes-device-simulator-wpf/README.zh-CN.md) | [README.md](../mes-device-simulator-wpf/README.md) | WPF 设备模拟器与抽取的模拟核心（含 Modbus TCP / HSMS 端点） |
| [sql/README.zh-CN.md](../sql/README.zh-CN.md) | [README.md](../sql/README.md) | 数据库脚本（`init.sql` + 迁移） |
| [scripts/README.zh-CN.md](../scripts/README.zh-CN.md) | [README.md](../scripts/README.md) | 一键开发启动器与 CI 冒烟脚本 |

## 文档语言约定

- 仓库与文档根目录下的 `*.md` 默认为英文版。
- 简体中文镜像统一使用 `.zh-CN.md` 后缀（例如 `DEVELOPMENT.md` 与 `DEVELOPMENT.zh-CN.md`）。
- 每对文档顶部均提供语言切换链接；修改或新增文档时请同步维护中英文两个版本及链接。
