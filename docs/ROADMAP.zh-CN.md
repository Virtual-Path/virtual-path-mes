[English](ROADMAP.md) | **简体中文**

# Virtual Path MES 路线图

> 当前稳定版本：**v1.1.1**（2026 年 12 月）
>
> 公开路线图 Issue：[#78](https://github.com/Virtual-Path/virtual-path-mes/issues/78) · 里程碑：[v1.2.0](https://github.com/Virtual-Path/virtual-path-mes/milestone/1) · [v1.3.0](https://github.com/Virtual-Path/virtual-path-mes/milestone/2)

Virtual Path MES 是一款面向离散制造业的开源制造执行系统（MES）。本路线图聚焦三个成果方向：

1. **车间易用性** —— 在真实生产环境中提供快速、可靠的操作员工作流程。
2. **值得信赖的运营** —— 更深入的分析、可观测性与企业级集成。
3. **贡献者生态** —— 清晰的文档、稳定的扩展点与平易上手的入门任务。

所有日期均为目标而非承诺。优先级可能根据社区反馈、安全需求和生产落地情况而调整。

---

## 里程碑 v1.2.0 —— 车间体验、分析与生态

**目标：** 2027 年第一季度 · [里程碑看板](https://github.com/Virtual-Path/virtual-path-mes/milestone/1)

| 举措 | Issue | 重点 |
| --- | --- | --- |
| 车间体验与分析 | [#74](https://github.com/Virtual-Path/virtual-path-mes/issues/74) | 平板 / PWA 操作员模式、条码报工、OEE 下钻分析、报表导出 |
| 开发者平台与生态 | [#77](https://github.com/Virtual-Path/virtual-path-mes/issues/77) | 设备适配器接口、统一 OpenAPI 文档、API 令牌、Helm Chart、Demo 重置工具 |

**预期成果**

- 触控友好的操作员流程，以及用于报工与追溯的条码 / 二维码操作
- 按班次、工位、工单和产品型号进行 OEE 分析
- 生产报表支持保存筛选器与 CSV / Excel / PDF 导出
- 通过网关提供统一 API 文档，并为集成场景提供限定范围的令牌
- Kubernetes / Helm 部署参考与一键重置 Demo 数据

---

## 里程碑 v1.3.0 —— 企业集成、可观测性与 AI 运营

**目标：** 2027 年第二季度 · [里程碑看板](https://github.com/Virtual-Path/virtual-path-mes/milestone/2)

| 举措 | Issue | 重点 |
| --- | --- | --- |
| 企业集成与可观测性 | [#75](https://github.com/Virtual-Path/virtual-path-mes/issues/75) | OPC UA / Modbus 适配器、SSO / OIDC、OpenTelemetry、审计日志、Webhook |
| AI 运营与预测性维护 | [#76](https://github.com/Virtual-Path/virtual-path-mes/issues/76) | 可插拔 LLM 提供商、异常检测、RUL、主动维护、RAG 管理、评测框架 |

**预期成果**

- 在 MQTT / Kafka 之外支持更多工业协议：OPC UA 与 Modbus TCP
- 支持 SSO / OIDC 的企业身份认证与更细粒度的权限策略
- OpenTelemetry 链路追踪与指标，附带 Prometheus / Grafana 示例
- 结构化审计日志查看器、Webhook 订阅与限定范围的 API 令牌
- 可配置的 AI 提供商（OpenAI 兼容、Ollama / vLLM、智谱），并提供评测及成本 / 延迟遥测
- 预测性维护建议经审批流程转为工单，并保留完整审计轨迹

> **实现进展（未发布）：** 上述全部路线图交付项均已在 `master` 实现（附双语文档与测试）：v1.2.0 车间体验（操作员 PWA 模式、条码/二维码扫描、按班次/工位/工单/产品型号的 OEE 钻取、报表筛选保存与 CSV/Excel/PDF 导出、批量工单操作、BOM 版本对比、可打印流转单、前端组件测试扩展），开发者平台（网关统一 OpenAPI 聚合、限定范围 API 令牌 `V23`、签名 Webhook/Outbox `V25`、审计日志 `V24`、按用户权限策略 `V26`、Helm Chart 与高可用参考、一键 `npm run demo:reset`、示例适配器插件、发布工作流与贡献者认可），以及 v1.3.0 企业与 AI 能力（OIDC 单点登录、Prometheus/OpenTelemetry 观测栈与仪表盘、预测性维护流程 `V27`、可插拔 LLM 提供商、异常/RUL 接口、知识库摄入界面、AI 指标/护栏与评估工具）。后续持续通过跟进 Issue 进行加固与迭代。

---

## 新手任务（Good First Issues）

首批入门任务已全部完成（#67、#69–#73）。新的小规模任务会通过 [`good first issue`](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) 标签发布，并附带背景、验收标准与文件引用。

浏览实时标签：[`good first issue`](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) · [`help wanted`](https://github.com/Virtual-Path/virtual-path-mes/labels/help%20wanted) · [`roadmap`](https://github.com/Virtual-Path/virtual-path-mes/labels/roadmap)

### 如何认领任务

1. 在 Issue 下评论以表达意向，并提出任何需要澄清的问题。
2. Fork 仓库并从 `master` 创建分支。
3. 遵循 [CONTRIBUTING.zh-CN.md](../CONTRIBUTING.zh-CN.md)，并让 PR 聚焦于单个 Issue。
4. 运行相关的本地检查：
   ```bash
   # Frontend
   cd mes-frontend && npm run lint:check && npm run type-check && npm test && npm run build
   # Backend
   mvn compile
   ```
5. 提交 Pull Request 并注明 Issue 编号。维护者会进行评审并给予指导。

---

## 提出路线图条目建议

提交[功能请求](https://github.com/Virtual-Path/virtual-path-mes/issues/new/choose)，描述所遇到的问题、预期成果以及哪些用户会受益。每个里程碑评审前，都会审阅用例清晰、影响力高的提案。对于安全问题，请遵循 [SECURITY.zh-CN.md](../SECURITY.zh-CN.md) 的流程，而不要公开提交 Issue。

---

## v1.1.1 已发布内容

- 安全加固：EMQX 认证 / ACL、基于 `token_version` 的 Token 吊销（`V21`）、显式读权限、默认关闭公开注册与 AI 服务安全防护
- MES 核心业务：班次与工作日历、库存中心、设备主数据、工单 BOM 关联与领退料 / 完工入库（`V20`）以及实时生产报表
- 基础数据校验与 UI 优化、依赖现代化、双语文档与仓库 / CI 规范化
- 完成 Good First Issues #67 与 #69–#73，新增无头设备模拟器 `scripts/device-simulator.py`、Kafka 双监听本地修复与登录页重构
- 社区 PR 贡献：#79 与 #94（NeonKern3l）；依赖更新 PR #80、#82、#83、#85、#87、#89、#90、#91

---

## v1.1.0 已发布内容

- 英语 / 简体中文双语国际化，支持即时切换与 AI 语言同步
- 每位用户独立的系统设置中心（外观、生产、设备、质量、通知、数据、关于）
- 中性化设计系统焕新、分组侧边栏导航、通知中心与命令面板
- 重新设计的生产看板，包含 AI 洞察、3D 工厂总览与设备条
- 报工审批流程（`V18`）、工单详情 / 报工记录以及质量修复
- 跨平台零依赖开发启动器与 CI / 安全加固
- 全新品牌形象、双语 README 与更新的 v1.1.0 截图

完整历史：[CHANGELOG.zh-CN.md](./CHANGELOG.zh-CN.md)
