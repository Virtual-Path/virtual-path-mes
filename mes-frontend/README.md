**English** | [简体中文](README.zh-CN.md)

# mes-frontend — Frontend Application

MES management console built with Vue 3 + TypeScript + Vite.

## Tech Stack

| Component | Version |
|------|------|
| Vue | 3.5 |
| TypeScript | 5.x |
| Vite | 6.x |
| Element Plus | 2.11 |
| Pinia | 3.x |
| Vue Router | 4.x |
| ECharts + vue-echarts | 6.1 / 8.1 |
| Three.js (3D digital twin) | 0.185 |
| Vitest (unit tests) | 3.x |

## Pages

| Route | Page | AI Assistant Scenario |
|------|------|------------|
| `/login` | Login page (graphical captcha / enterprise announcement carousel / system status check / demo accounts) | — |
| `/dashboard` | Dashboard (real-time 3D factory overview twin + AI insights + system health monitoring) | — |
| `/device` | Device monitoring (list + 3D digital twin) | Device health / alarm handling / trend prediction / auto work-order creation |
| `/alarm` | Alarm center (level distribution / time-slot charts / batch operations / export / AI analysis in details) | Alarm distribution / root cause localization / handling priority |
| `/ai-assistant` | AI Production Assistant (Agent chat) | Built-in capability cards |
| `/workorder` | Work order management | Delivery risk / progress bottleneck / anomaly troubleshooting / capacity load |
| `/planning` | Production planning board (Gantt chart + drag-and-drop scheduling) | Capacity load / conflict check / delivery optimization |
| `/process` | Process management | Parameter reasonableness / configuration suggestions / operation optimization |
| `/quality` | Quality management | Defect trends / defect localization / improvement suggestions |
| `/report` | Production reports | Report interpretation / anomaly alerts / trend analysis |
| `/bom` `/material` | BOM / material management | — |
| `/line` `/workstation` | Basic data | — |
| `/settings` etc. | System management / personal center | — |

## Architecture Highlights

- **Unified API interceptor** (`src/api/index.ts`): Bearer token, 401 redirects to login (no duplicate redirect on the login page), friendly message when the backend is not running, HTML error pages are not shown raw
- **Development proxy**: `/api`→gateway 9090, `/auth`→8081, `/ai`→8087 (rewrite), `/dashboard`→8085, etc.; in production `VITE_API_BASE_URL=/api` routes everything through the gateway
- **Permissions**: route guards + `v-permission` directive + menu filtering by permission code
- **WebSocket**: singleton + reference counting + automatic reconnection, same-origin gateway `/api/ws/dashboard?token=`
- **Themes**: light/dark switching (Pinia + CSS variables)

## Quick Start

```bash
npm install
npm run dev        # http://localhost:3000
npm run lint       # ESLint
npm run type-check # vue-tsc
npm test           # Vitest unit tests
npm run build      # Production build
```

## Directory Structure

```
src/
├── api/          # axios instance + API modules (services/dashboard/agent/auth/system)
├── stores/       # Pinia (user/permission/theme/aiChat)
├── router/       # Routes + guards
├── components/   # ai/AiAssistant (page-level AI assistant), device/DigitalTwinScene (3D)
├── utils/        # auth/websocket/markdown (with unit tests)
└── views/        # Pages
```

## Related Documentation

- [Development Guide](../docs/DEVELOPMENT.md)
- [AI Service](../mes-ai-service/README.md)

*Last updated: 2026-08-15*
