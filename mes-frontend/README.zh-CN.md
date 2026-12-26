[English](README.md) | **简体中文**

# mes-frontend — 前端应用

Vue 3 + TypeScript + Vite 构建的 MES 管理端。

## 技术栈

| 组件 | 版本 |
|------|------|
| Vue | 3.5 |
| TypeScript | 5.9 |
| Vite | 6.4 |
| Element Plus | 2.14 |
| Pinia | 2.3 |
| Vue Router | 4.6 |
| ECharts + vue-echarts | 6.1 / 8.4 |
| Three.js（数字孪生 3D） | 0.187 |
| vue-i18n | 11.5 |
| Vitest（单元测试） | 5.1 |

## 页面清单

| 路由 | 页面 | AI 助手场景 |
|------|------|------------|
| `/login` | 登录页（图形验证码/企业公告轮播/系统状态检测/演示账号） | — |
| `/dashboard` | 工作台（3D 工厂总览实时孪生 + AI 智能洞察 + 系统健康监控） | — |
| `/device` | 设备监控（列表 + 数字孪生 3D） | 设备健康/告警处置/趋势预测/自动建单 |
| `/alarm` | 报警中心（级别分布/时段图/批量操作/导出/详情 AI 分析） | 告警分布/根因定位/处置优先级 |
| `/ai-assistant` | AI 生产助理（Agent 对话） | 内置能力卡片 |
| `/workorder` | 工单管理 | 交期风险/进度瓶颈/异常排查/产能负荷 |
| `/planning-board` | 生产调度看板（甘特图 + 拖拽排产；工具栏「保存方案快照」弹窗选择仿真方案、按看板上下文预填备注并调用 `/sim/v1/scenarios/{id}/snapshots` 创建快照） | 产能负荷/冲突检查/交期优化 |
| `/scenario-workbench` | 方案工作台（方案校验、快照、仿真运行与对比、AI 方案生成；生成结果展示编排运行审批状态 / 审批人 / 时间并支持确认后调用 `POST /ai/orchestrator/runs/{runId}/approve` 批准） | — |
| `/dispatch` | 下发中心（批次列表、粘贴 / 上传 / 从仿真方案加载 Scenario JSON 创建批次、详情抽屉内干跑 / 审批 / 下发 / 回滚、命令与事件记录、可写点白名单管理） | — |
| `/exceptions` | 异常分级（分级规则 CRUD 与条件 / 动作 JSON 编辑、案例列表与级别 / 动作 / 状态标签、带示例的触发评估弹窗、详情抽屉展示 AI 诊断建议与事实并支持升级 / 解决、降级设备提示条） | — |
| `/plant-twin` | 整厂孪生（整厂级 3D 孪生：仿真方案 / 内置示例厂区布局、`twin.point.update` 实时状态 + 演示模式、工位详情、点位绑定配置、节拍校准拟合与应用） | — |
| `/process` | 工艺管理 | 参数合理性/配置建议/工序优化 |
| `/quality` | 质量管理 | 不良趋势/缺陷定位/改善建议 |
| `/report` | 生产报表 | 报表解读/异常预警/趋势分析 |
| `/bom` `/material` | BOM/物料管理（物料库存查询、初始化与调整） | — |
| `/production-line` `/workstation` | 基础数据 | — |
| `/settings` 等 | 系统管理/个人中心 | — |

## 架构要点

- **API 统一拦截器**（`src/api/index.ts`）：Bearer token、401 跳登录（登录页不重复跳）、后端未启动友好提示、HTML 错误页不直出
- **开发代理**：`/api`→网关 9090、`/auth`→8081、`/ai`→8087（rewrite）、`/dashboard`→8085 等；生产 `VITE_API_BASE_URL=/api` 统一走网关
- **权限**：路由守卫 + `v-permission` 指令 + 菜单按权限码过滤；路由/菜单与后端读权限（`dashboard`、`device:view`、`report:view`、`basic:view`、`inventory:view`）对齐
- **生产安全响应头**：容器 nginx 对 HTML、API 与静态资源响应下发 `Content-Security-Policy`、`X-Content-Type-Options`、`X-Frame-Options`、`Referrer-Policy` 与 `Permissions-Policy`
- **AI 输入检查**：基础数据编辑弹窗调用 AI 服务表单检查接口，执行字段 / 范围 / 跨字段校验并可选追加 LLM 复核，服务不可用时自动回退本地规则
- **WebSocket**：单例 + 引用计数 + 自动重连，同源网关 `/api/ws/dashboard?token=`（令牌走 `Sec-WebSocket-Protocol`）；整厂孪生复用同一通道消费 `twin.point.update` 消息（批量 `updates[]`）
- **主题**：亮/暗色切换（Pinia + CSS 变量）

## 可复用组件

公共基础组件位于 `src/components/common/`：

| 组件 | 作用 |
| --- | --- |
| `PageHeader.vue` | 列表页头：图标、描述与操作按钮插槽 |
| `StatCard.vue` | 可点击的指标 / 状态筛选卡片 |
| `DataTableCard.vue` | 表格卡片：骨架屏加载与底部插槽 |
| `ResultCount.vue` | 过滤栏右侧的国际化结果数量徽标 |
| `AiFormCheck.vue` | AI 输入检查面板（规则 + 可选 LLM 复核，本地兜底） |
| `EntitySummaryBar.vue` | 编辑弹窗摘要头：图标、描述与徽标插槽 |
| `EntityFormSection.vue` | 表单分组卡片 |
| `EntityDialogFooter.vue` | 编辑弹窗页脚：AI 提示与取消 / 确认操作 |
| `MaterialSummaryCard.vue` | BOM 弹窗中使用的已选物料摘要卡片 |

公共工具包括 `src/utils/formCheck.ts`（前端本地兜底校验规则）与 `src/utils/id.ts`（后端 ID 标准化）。

## 快速开始

```bash
npm ci
npm run dev         # http://localhost:3000
npm run lint:check  # ESLint（不自动修复）
npm run type-check  # vue-tsc
npm test            # Vitest 单测
npm run build       # 生产构建
```

## 目录结构

```
src/
├── api/          # axios 实例 + 各模块 API（services/dashboard/agent/auth/system）
├── stores/       # Pinia（user/permission/theme/aiChat）
├── router/       # 路由 + 守卫
├── i18n/         # vue-i18n 初始化与英文字典
├── components/   # AiAssistant、Factory3D/FactoryTwin、DigitalTwinScene
├── utils/        # auth/websocket/markdown（含单测）
└── views/        # 页面
```

## 相关文档

- [开发指南](../docs/DEVELOPMENT.zh-CN.md)
- [前端架构与 i18n 指南](../docs/FRONTEND.zh-CN.md)
- [AI 服务](../mes-ai-service/README.zh-CN.md)

*最后更新: 2026-12-25*

---

## 新增页面与测试

新增路由：`/operator`（PWA 平板操作员模式，含条码扫码、离线报工队列与 SN 追溯）、`/workorder/:id/traveler`（可打印流转单）、`/maintenance`（预测性维护建议 + 异常/RUL + AI 指标）、`/knowledge-base`（知识库管理与摄入）、`/audit-log`、`/webhook`、`/api-docs`、`/oidc/callback`（SSO 回调）。PWA Manifest/Service Worker 位于 `public/`。组件测试使用 `src/test/mount.ts` 中的轻量 `mountComponent` 辅助函数（Vitest + happy-dom；示例见 `src/components/BarcodeScanner.test.ts`、`src/views/operator/OperatorView.test.ts`）。

### M6 页面：下发中心与异常分级

- `src/api/dispatch.ts` + `src/views/dispatch/` — `/dispatch`（菜单权限 `planning:view`，写操作后端要求 `planning:edit`）。批次列表带状态标签；新建弹窗支持粘贴 Scenario v1 JSON、选择 `.json` 文件或从 `/sim/v1/scenarios` 加载方案；详情抽屉提供干跑 / 审批（`X-Approved-By`）/ 下发 / 回滚（均带二次确认）、命令表（地址、设备、类型、目标值、状态、回读值、错误）与批次事件记录；白名单页签支持列出、新增、编辑、启停与删除可写点模式。
- `src/api/exceptions.ts` + `src/views/exceptions/` — `/exceptions`（菜单权限 `device:view`，写操作后端要求 `device:control`）。案例页签支持状态 / 级别筛选、降级设备提示条、详情抽屉展示 AI 诊断建议与事实并支持升级 / 解决；规则页签提供带校验的条件 / 动作 JSON 编辑器；"触发评估"弹窗内置覆盖预置规则的示例（`CRITICAL` 设备报警 → 自动处置，`deviceStatus=FAULT` / `qualityDefectRate>0.05` → 降级运行，`delayMinutes>30` → 人工介入）。
- 两个页面均完成中英双语（中文源键 + `dispatch.ts` / `exceptions.ts` 英文字典），通过归一化函数兼容 camelCase / snake_case 载荷，并配有 API、辅助函数、i18n 与页面测试（前端共 207 个 Vitest 测试）。

## 整厂孪生（M5）

- `src/views/plant-twin/index.vue` — 整厂级 3D 孪生页面（`/plant-twin`，权限 `planning:view`，位于「生产管理」菜单组，标题「整厂孪生」）。通过网关读取仿真方案（`/sim/v1/scenarios`，`listScenarios` + `getScenario`），不可用时回退内置示例 `demoPlant.json`（由 `contracts/sim/examples/scenario-inspection-line.json` 扩展出第二个装配车间）。页面包含 3D 布局、状态图例、工位详情面板（名称、模型、占地、坐标、节拍分布、实时属性）与工位实时状态表。
- `PlantTwinScene.vue` — Three.js 场景：车间区域轮廓与标签、输送连线、按 footprint/transform 生成的工位占位盒（mm → 米，含 rotY），支持悬停高亮与点击选中，颜色随工位状态变化。
- 实时状态 — 复用现有单例 WebSocket（`src/utils/websocket.ts`），仅处理 `twin.point.update` 消息（批量 `updates[]` 或单条结构），更新工位属性并由 `state` / `runState` / `status` 推导状态；原有看板广播被忽略。WebSocket 不可用时可开启「演示模式」，每 2 秒本地模拟状态。
- `BindingsDialog.vue` + `bindingForm.ts` — 点位绑定表（按设备 / 模型实例过滤）与编辑弹窗：映射字段（`scale`、`offset`、`min`、`max`、`bitIndex`、`enumMap`、`enumDefault`、`trueValue`、`falseValue`）及映射试算；通过 `src/api/twin.ts` 调用 `/dashboard/twin/bindings`。
- 节拍校准卡片 — 选择仿真方案、工位、时间范围与可选聚合窗口 → `POST /dashboard/sim-calibration/fit` 展示 count / mean / stdDev / min / max / p50 / p95、建议分布与当前分布及偏差 → 「应用校准」二次确认后以 `approved: true` 调用 `POST /dashboard/sim-calibration/apply`，并展示回写结果。
- 纯函数 `plantTwinModel.ts`（布局转换、更新消息解析、状态推导、演示 tick、统计）与 `bindingForm.ts` 均有单测，配合 `src/api/twin.test.ts`、`BindingsDialog.test.ts`、`index.test.ts`、`i18n.test.ts`（翻译覆盖守卫）。
