**English** | [简体中文](FRONTEND.zh-CN.md)

# Frontend Architecture and i18n Contributor Guide

This guide explains how the Vue 3 console under `mes-frontend/` is organized and how to add pages, permissions, themes and bilingual copy safely.

## Tech Stack and Commands

Vue 3.5 · TypeScript 5.9 · Vite 6 · Element Plus 2.14 · Pinia 2.3 · Vue Router 4.6 · ECharts 6.1 / vue-echarts 8.4 · Three.js 0.187 · vue-i18n 11.5 · Vitest 5.1.

```bash
cd mes-frontend
npm ci
npm run dev         # local Vite dev server (http://localhost:3000)
npm run lint:check  # ESLint, zero warnings allowed
npm run type-check  # vue-tsc
npm test            # Vitest unit tests
npm run build       # production bundle (dist/)
```

Run `npm run docs:check` from the repository root after changing documentation.

## Directory Layout

```text
mes-frontend/src/
├── api/            # Axios instance + typed API modules (auth, dashboard, services, agent, system, formCheck)
├── components/     # Shared UI: ai/, common/, dashboard/, device/
├── composables/    # Reusable composition functions (useAutoRefresh, useChartTheme)
├── directives/     # v-permission directive and permission helpers
├── i18n/           # vue-i18n setup, AI language helpers and en-US dictionaries
├── router/         # Route table and navigation guards
├── stores/         # Pinia stores (user, permission, theme, settings, aiChat, notification)
├── styles/         # Design tokens, theme variables and UI refresh layer
├── utils/          # Auth storage, WebSocket, safe Markdown, form checks, event bus
├── views/          # Page components grouped by domain
├── App.vue         # Root component
└── main.ts         # App bootstrap (Pinia, router, i18n, Element Plus)
```

## Routing and Permissions

- Routes live in `src/router/index.ts`. Protected pages are children of the `MainLayout` route.
- `router.beforeEach` checks `userStore.token`; missing tokens redirect to `/login`. On first navigation it loads `userStore.getUserInfo()` and `permissionStore.loadCurrentPermissions()` from `/auth/user/permissions`.
- Routes can declare `meta.permission` (for example `workorder:view`, `basic:view`, `inventory:view`, `device:view`, `report:view`). If the user lacks the permission, the guard warns and redirects to `/dashboard`.
- `usePermissionStore().hasPermission(code)` returns `true` for `ADMIN` and checks the backend permission codes otherwise.
- Sidebar groups and command-palette entries are defined in `src/views/layout/MainLayout.vue`; each item may declare `perm` and is filtered with `hasPermission()`. Keep route meta and menu `perm` values aligned when adding a page.
- Use `v-permission="'code'"` on action buttons that should disappear without the permission. The directive hides the element in `mounted`/`updated` hooks.
- Backend permission codes are the source of truth (`sys_permission`); do not hardcode role names in page logic. Use permission codes such as `workorder:edit` or `inventory:view`.

## Stores and API Layer

| Store | Responsibility |
|------|----------------|
| `user` | JWT token persistence, login/logout, current user profile |
| `permission` | Current permission codes, menu list loading, `hasPermission` / `hasMenu` |
| `theme` | Light / dark theme state and DOM class switching |
| `settings` | User settings cache (appearance, production, notifications, data preferences) |
| `aiChat` | AI assistant conversation state shared across pages |
| `notification` | In-app notification center state and persistence |

API conventions:

- `src/api/index.ts` creates the shared Axios instance. In development `VITE_API_BASE_URL` is empty and Vite proxies `/api` to the gateway; in production `VITE_API_BASE_URL=/api` and nginx proxies `/api` to `mes-gateway:9090`.
- AI calls use `VITE_AI_SERVICE_URL` (default `/ai`), which becomes `/api/ai/**` through the gateway.
- The request interceptor attaches `Authorization: Bearer <token>`; the response interceptor handles 401 logout/redirect and surfaces localized error messages.
- Add domain calls to `src/api/services.ts` or a dedicated module (`agent.ts`, `system.ts`, `dashboard.ts`, `auth.ts`) instead of calling Axios directly from views. Normalize backend list shapes with `toList()` where needed.
- Backend permissions are enforced server-side; frontend checks are only for navigation and UX.

## i18n Workflow

- Simplified Chinese is the source language: the Chinese string itself is the message key (for example `$t('保存成功')`).
- English dictionaries are flat objects under `src/i18n/locales/en-US/*.ts` (`common`, `layout`, `dashboard`, `workorder`, `quality`, `process`, `bom`, `material`, `alarm`, `report`, `device`, `planning`, `basic`, `admin`, `settings`, `login`, `ai`, `formCheck`, `operations`) and are merged in `en-US/index.ts`.
- Inside components use `const { t } = useI18n()` and `$t()` / `t()`; outside setup (stores, API helpers, utilities) use `translate()` from `@/i18n`.
- Missing English keys fall back to the Chinese key automatically, but new UI text must add an English entry to the matching dictionary so both languages are complete.
- Parameterized messages use named placeholders: `$t('已导出 {n} 条工单', { n: rows.length })` and a matching `'已导出 {n} 条工单': 'Exported {n} work orders'` entry.
- For AI requests use `withAiLanguage(message)` and `pickPrompt(zh, en)` so replies follow the active locale.
- Locale switching: `useSettingsStore().setLanguage(locale)` persists the choice locally and to `/auth/settings`; `initI18n()` restores it at startup.
- Documentation and UI copy must not contain emoji. Keep Chinese keys and English values meaningful rather than literal word-for-word translations.

## Theming and Design Tokens

- Theme variables are defined in `src/styles/` and consumed through CSS custom properties (`var(--bg-app)`, `var(--text-primary)`, `var(--accent)`, etc.). Avoid hardcoded colors in page styles when a token exists.
- `themeStore` toggles light/dark mode by updating the root class; components should work in both themes and keep ECharts colors in sync via `useChartTheme()`.
- Compact mode is driven by `html.compact-mode` and settings; spacing rules should use the shared tokens.
- `src/styles/` also contains the UI refresh layer; prefer shared classes and existing components (`PageHeader`, `StatCard`, `DataTableCard`, `EntitySummaryBar`, `EntityFormSection`, `AiFormCheck`) over duplicating markup.

## Checklist for Adding a New Page

1. Add the route under `MainLayout` in `src/router/index.ts` with `meta.permission` when the page requires a permission.
2. Add the sidebar entry in `MainLayout.vue` with matching `perm`, localized title and an Element Plus icon.
3. Implement the view under `src/views/<domain>/` and use shared API modules; keep loading, empty, error and permission-denied states explicit.
4. Add Chinese keys in the template and English translations to the matching `src/i18n/locales/en-US/*.ts` file (including aria-labels and toasts).
5. Verify dark/light theme, narrow screens, keyboard focus and accessible names for icon-only buttons (`aria-label` + `title`).
6. Run `npm run lint:check`, `npm run type-check`, `npm test`, `npm run build`, and `npm run docs:check` if documentation changed.
7. Update both `README.md` and `README.zh-CN.md` (or module docs) when the page changes documented behavior.
