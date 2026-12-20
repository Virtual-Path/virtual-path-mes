**English** | [简体中文](CONTRIBUTING.zh-CN.md)

# Contributing Guide

Welcome to contribute code to Virtual Path MES! Please read the following guide to ensure smooth collaboration.

## Branching Conventions

| Branch | Purpose |
|--------|---------|
| `master` | Default and stable branch, accepts PR merges |
| `feat/*` | Feature development branches, branched from `master` |

## Development Workflow

1. Fork this repository and create a feature branch from `master`: `git checkout -b feat/xxx master`
2. Follow the existing code style and layering conventions (Controller → Service → ServiceImpl → Mapper)
3. Start the local development environment (cross-platform one-click startup, see [scripts/README.md](scripts/README.md) for details):
   - `npm run dev:doctor` (optional, checks the local toolchain and ports)
   - `npm run dev` (automatically generates `.env`, starts infrastructure / database / all backends / AI / device gateway / frontend)
   - `npm run dev:status` / `npm run dev:logs -- <service> -f` / `npm run dev:stop` / `npm run dev:down`
4. Commit only after local verification passes (see "Pre-commit Checks" below)
5. After committing, push to your fork and open a Pull Request against `master`
6. Wait for review and CI to pass, then merge

## Pre-commit Checks

```bash
# Backend (compile all modules + unit tests)
mvn test -T 4

# Frontend (ESLint + type check + unit tests + production build)
cd mes-frontend && npm run lint:check && npm run type-check && npm test && npm run build

# Python AI service (syntax check + tests)
cd mes-ai-service && python -m compileall -q src && pytest tests -q

# .NET device gateway
cd mes-device-gateway && dotnet build
```

> Note: `vue-tsc` misses some global type declarations; for page changes, make sure the Vite build (`npm run build`) passes.
> When authentication / permission logic is changed, also verify the gateway `JwtAuthGlobalFilter` whitelist and the `@RequirePermission` annotations on each controller.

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
