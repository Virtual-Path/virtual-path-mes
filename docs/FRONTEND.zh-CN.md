[English](FRONTEND.md) | **简体中文**

# 前端架构与 i18n 贡献者指南

本文说明 `mes-frontend/` 下 Vue 3 控制台的整体结构，以及新增页面、权限、主题与双语文案时的约定。

## 技术栈与命令

Vue 3.5 · TypeScript 5.9 · Vite 6 · Element Plus 2.14 · Pinia 2.3 · Vue Router 4.6 · ECharts 6.1 / vue-echarts 8.4 · Three.js 0.187 · vue-i18n 11.5 · Vitest 5.1。

```bash
cd mes-frontend
npm ci
npm run dev         # 本地 Vite 开发服务器（http://localhost:3000）
npm run lint:check  # ESLint，禁止任何 warning
npm run type-check  # vue-tsc
npm test            # Vitest 单元测试
npm run build       # 生产构建（dist/）
```

修改文档后在仓库根目录运行 `npm run docs:check`。

## 目录结构

```text
mes-frontend/src/
├── api/            # Axios 实例与按领域拆分的 API 模块（auth、dashboard、services、agent、system、formCheck）
├── components/     # 共享组件：ai/、common/、dashboard/、device/
├── composables/    # 可复用组合函数（useAutoRefresh、useChartTheme）
├── directives/     # v-permission 指令及权限辅助函数
├── i18n/           # vue-i18n 配置、AI 语言辅助与 en-US 词典
├── router/         # 路由表与导航守卫
├── stores/         # Pinia 状态（user、permission、theme、settings、aiChat、notification）
├── styles/         # 设计 token、主题变量与 UI refresh 层
├── utils/          # 认证存储、WebSocket、安全 Markdown、表单校验、事件总线
├── views/          # 按业务域分组的页面组件
├── App.vue         # 根组件
└── main.ts         # 应用入口（Pinia、router、i18n、Element Plus）
```

## 路由与权限

- 路由定义在 `src/router/index.ts`，受保护页面作为 `MainLayout` 路由的子路由。
- `router.beforeEach` 检查 `userStore.token`，无 Token 时跳转 `/login`；首次导航会调用 `userStore.getUserInfo()` 和 `permissionStore.loadCurrentPermissions()`（数据来自 `/auth/user/permissions`）。
- 路由可声明 `meta.permission`（例如 `workorder:view`、`basic:view`、`inventory:view`、`device:view`、`report:view`）。无权限时守卫提示并重定向 `/dashboard`。
- `usePermissionStore().hasPermission(code)` 对 `ADMIN` 直接放行，其余按后端返回的权限码判断。
- 侧边栏分组与命令面板在 `src/views/layout/MainLayout.vue` 中定义，菜单项通过 `perm` 字段和 `hasPermission()` 过滤；新增页面时需保持路由 `meta.permission` 与菜单 `perm` 一致。
- 需要按权限隐藏的操作按钮使用 `v-permission="'code'"`，指令在 `mounted`/`updated` 中控制显示。
- 权限码以数据库 `sys_permission` 为唯一事实来源，不要在页面逻辑中硬编码角色名；应使用 `workorder:edit`、`inventory:view` 等权限码。

## 状态管理与 API 层

| Store | 职责 |
|-------|------|
| `user` | JWT Token 持久化、登录/登出、当前用户资料 |
| `permission` | 当前权限码、菜单加载、`hasPermission` / `hasMenu` |
| `theme` | 亮色/暗色主题状态与 DOM class 切换 |
| `settings` | 用户设置缓存（外观、生产、通知、数据偏好） |
| `aiChat` | 跨页面共享的 AI 助手会话状态 |
| `notification` | 站内通知中心状态与持久化 |

API 约定：

- `src/api/index.ts` 创建全局 Axios 实例。开发环境 `VITE_API_BASE_URL` 为空，由 Vite 代理 `/api` 到网关；生产构建 `VITE_API_BASE_URL=/api`，由 nginx 反代 `/api` 到 `mes-gateway:9090`。
- AI 请求使用 `VITE_AI_SERVICE_URL`（默认 `/ai`），经网关拼接为 `/api/ai/**`。
- 请求拦截器附加 `Authorization: Bearer <token>`；响应拦截器处理 401 登出/跳转并返回本地化错误信息。
- 领域接口统一放在 `src/api/services.ts` 或专用模块（`agent.ts`、`system.ts`、`dashboard.ts`、`auth.ts`），不要在页面中直接调用 Axios；后端列表结构不统一时用 `toList()` 归一化。
- 后端始终执行最终权限校验，前端权限检查只用于导航与交互体验。

## i18n 工作流

- 简体中文是源语言：中文原文本身就是消息 Key（例如 `$t('保存成功')`）。
- 英文词典为扁平对象，位于 `src/i18n/locales/en-US/*.ts`（`common`、`layout`、`dashboard`、`workorder`、`quality`、`process`、`bom`、`material`、`alarm`、`report`、`device`、`planning`、`basic`、`admin`、`settings`、`login`、`ai`、`formCheck`、`operations`），由 `en-US/index.ts` 合并导出。
- 组件内使用 `const { t } = useI18n()` 及 `$t()` / `t()`；组件外（store、API 辅助、工具函数）使用 `@/i18n` 的 `translate()`。
- 缺少英文 Key 时会自动回退中文，但新增 UI 文案必须同步在对应英文词典中补齐，保证双语完整。
- 带参数文案使用命名占位符：`$t('已导出 {n} 条工单', { n: rows.length })`，英文词典对应 `'已导出 {n} 条工单': 'Exported {n} work orders'`。
- AI 请求使用 `withAiLanguage(message)` 与 `pickPrompt(zh, en)`，让回复语言跟随当前界面语言。
- 语言切换：`useSettingsStore().setLanguage(locale)` 会持久化到本地并同步 `/auth/settings`；启动时由 `initI18n()` 恢复。
- 文档与 UI 文案禁止使用 emoji；英文翻译应表达清晰含义，避免生硬直译。

## 主题与设计 Token

- 主题变量定义在 `src/styles/`，通过 CSS 自定义属性使用（`var(--bg-app)`、`var(--text-primary)`、`var(--accent)` 等）；有 token 时避免在页面样式中硬编码颜色。
- `themeStore` 通过切换根节点 class 实现亮/暗主题；组件需同时适配两套主题，ECharts 配色通过 `useChartTheme()` 同步。
- 紧凑模式由 `html.compact-mode` 与设置项驱动，间距规则应复用共享 token。
- `src/styles/` 同时包含 UI refresh 层；优先复用现有组件（`PageHeader`、`StatCard`、`DataTableCard`、`EntitySummaryBar`、`EntityFormSection`、`AiFormCheck`）与共享类，避免重复实现。

## 新增页面检查清单

1. 在 `src/router/index.ts` 的 `MainLayout` 子路由中新增页面，按需声明 `meta.permission`。
2. 在 `MainLayout.vue` 添加侧边栏菜单项，保持 `perm` 与路由一致，并补充本地化标题与 Element Plus 图标。
3. 在 `src/views/<domain>/` 实现页面，使用共享 API 模块，并显式处理加载、空数据、错误与无权限状态。
4. 模板中使用中文 Key，并在对应 `src/i18n/locales/en-US/*.ts` 中补齐英文翻译（包含 aria-label 与 toast 文案）。
5. 检查亮/暗主题、窄屏、键盘焦点，以及纯图标按钮的可访问名称（`aria-label` + `title`）。
6. 运行 `npm run lint:check`、`npm run type-check`、`npm test`、`npm run build`；若修改文档再运行 `npm run docs:check`。
7. 若页面改变已文档化的行为，同步更新 `README.md` 与 `README.zh-CN.md`（或对应模块文档）。
