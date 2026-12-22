**English** | [简体中文](CONTRIBUTING.zh-CN.md)

# Contributing Guide

Welcome to contribute code to Virtual Path MES! Please read the following guide to ensure smooth collaboration.

## Branching Conventions

| Branch | Purpose |
|--------|---------|
| `master` | Default and stable branch, accepts PR merges |
| `feat/*`, `fix/*`, `docs/*`, `refactor/*` | Topic branches created from `master` |

## Repository Map

| Path | Contents |
|------|----------|
| `mes-frontend/` | Vue 3 + TypeScript + Element Plus app; shared UI components live in `src/components/common/`, i18n locales in `src/i18n/locales/en-US/` |
| `mes-common/` | Shared Java entities, result wrappers, security and MyBatis-Plus mappers |
| `mes-gateway/`, `mes-auth/`, `mes-workorder/`, `mes-process/`, `mes-quality/`, `mes-dashboard/` | Spring Cloud microservices |
| `mes-ai-service/` | FastAPI inference, LLM, Agent and rule/LLM form-check service (`tests/` contains pytest suites) |
| `mes-device-gateway/`, `mes-device-simulator-wpf/` | .NET 8 device gateway (MQTT + Modbus TCP / OPC UA / SECS-GEM adapters, reusable templates) and WPF simulator (extracted simulation core + Modbus TCP / HSMS-SS endpoints) |
| `sql/` | Authoritative `init.sql` plus numbered idempotent migrations (`V*.sql`) |
| `scripts/` | Cross-platform dev launcher (`dev.mjs`), headless device simulator (`device-simulator.py`), CI smoke script and documentation checker (`check-docs.mjs`) |
| `infra/` | EMQX authentication / ACL configuration and Docker registry mirror example |
| `docs/` | Bilingual guides, roadmap, changelog, database design and brand assets |

## Development Workflow

1. Fork this repository and create a topic branch from `master`: `git checkout -b feat/xxx master`
2. Follow existing layering and conventions:
   - Java: Controller → Service → ServiceImpl → Mapper
   - Frontend: reuse `src/components/common/` primitives where practical and keep translation keys in `src/i18n/locales/en-US/`
   - Database: add an idempotent `V{n}__*.sql` migration and keep `sql/init.sql` aligned
3. Start the local development environment (cross-platform one-click startup, see [scripts/README.md](scripts/README.md) for details):
   - `npm run dev:doctor` (optional, checks the local toolchain and ports)
   - `npm run dev` (automatically generates `.env`, starts infrastructure / database / all backends / AI / device gateway / frontend)
   - `npm run dev:status` / `npm run dev:logs -- <service> -f` / `npm run dev:stop` / `npm run dev:down`
4. Commit only after local verification passes (see "Pre-commit Checks" below)
5. After committing, push to your fork and open a Pull Request against `master`
6. Wait for review and CI to pass, then merge

Never commit `.env`, credentials, tokens or generated build artifacts. Use `npm run dev:init` to generate local secrets.

## Pre-commit Checks

```bash
# Documentation (bilingual pairs, language switchers, local links)
npm run docs:check

# Backend (compile all modules + unit tests)
mvn test -T 4

# Frontend (ESLint + type check + unit tests + production build)
cd mes-frontend && npm run lint:check && npm run type-check && npm test && npm run build

# Python AI service (syntax check + tests)
cd mes-ai-service && python -m compileall -q src && pytest tests -q

# .NET device gateway (build + protocol adapter tests)
dotnet test mes-device-gateway/MesDeviceGateway.sln
dotnet test mes-device-simulator-wpf/MesDeviceSimulator.Core.Tests/MesDeviceSimulator.Core.Tests.csproj
```

> Note: `vue-tsc` misses some global type declarations; for page changes, make sure the Vite build (`npm run build`) passes.
> When authentication / permission logic is changed, also verify the gateway `JwtAuthGlobalFilter` whitelist and the `@RequirePermission` annotations on each controller.
> CI runs the same backend, frontend, AI pytest, documentation and smoke checks; keep changes focused so review is fast.

## Commit Message Conventions

Use [Conventional Commits](https://www.conventionalcommits.org/):

- `feat: new feature`
- `fix: bug fix`
- `docs: documentation update`
- `refactor: refactoring`
- `perf: performance optimization`
- `test: tests`
- `chore: build/toolchain`

## Issues and PRs

- Newcomers can start with the [`good first issue`](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) label; see [docs/ROADMAP.md](docs/ROADMAP.md) for the roadmap and milestones
- Before claiming a task, leave a comment under the Issue explaining your plan and estimated completion time
- For bugs, include: reproduction steps, expected behavior, actual behavior, browser/environment information
- For feature suggestions, describe: background, goal, implementation approach
- Link PRs to the corresponding Issue number

## Documentation Updates

When behavior or the database schema changes, keep both language versions in sync:

- `docs/CHANGELOG.md` / `docs/CHANGELOG.zh-CN.md` (add a new version entry)
- `README.md` / `README.zh-CN.md` (if usage is affected)
- `docs/DATABASE.md` / `docs/DATABASE.zh-CN.md` (if table structures are involved)
- Module READMEs under `mes-*/README.md` and `mes-*/README.zh-CN.md`
- `sql/` (add migration scripts following the `V{n}__description.sql` naming convention and keep `init.sql` aligned)
- Keep the language switcher at the top of every document and make sure all relative links resolve in both versions
