[English](CONTRIBUTING.md) | **简体中文**

# 贡献指南 (Contributing Guide)

欢迎为 Virtual Path MES 贡献代码！请阅读以下指南以确保协作顺畅。

## 分支规范

| 分支 | 用途 |
|------|------|
| `master` | 默认稳定分支，接受 PR 合并 |
| `feat/*`、`fix/*`、`docs/*`、`refactor/*` | 从 `master` 拉取的主题分支 |

## 仓库结构

| 路径 | 内容 |
|------|------|
| `mes-frontend/` | Vue 3 + TypeScript + Element Plus 前端；公共组件位于 `src/components/common/`，国际化文案位于 `src/i18n/locales/en-US/` |
| `mes-common/` | 公共 Java 实体、统一返回、安全组件与 MyBatis-Plus Mapper |
| `mes-gateway/`、`mes-auth/`、`mes-workorder/`、`mes-process/`、`mes-quality/`、`mes-dashboard/` | Spring Cloud 微服务 |
| `mes-ai-service/` | FastAPI 预测、LLM、Agent 与规则/LLM 表单检查服务（`tests/` 为 pytest 测试） |
| `mes-device-gateway/`、`mes-device-simulator-wpf/` | .NET 8 设备网关（MQTT + Modbus TCP / OPC UA / SECS-GEM 适配器与可复用模板）与 WPF 模拟器（抽取的模拟核心 + Modbus TCP / HSMS-SS 端点） |
| `sql/` | 权威 `init.sql` 与带编号的幂等迁移脚本（`V*.sql`） |
| `scripts/` | 跨平台开发启动器（`dev.mjs`）、无头设备模拟器（`device-simulator.py`）、CI 冒烟脚本与文档检查器（`check-docs.mjs`） |
| `infra/` | EMQX 认证 / ACL 配置与 Docker 镜像加速示例 |
| `docs/` | 双语文档、路线图、更新日志、数据库设计与品牌资产 |

## 开发流程

1. Fork 本仓库，从 `master` 创建主题分支：`git checkout -b feat/xxx master`
2. 遵循现有分层与代码规范：
   - Java：Controller → Service → ServiceImpl → Mapper
   - 前端：优先复用 `src/components/common/` 公共组件，翻译 key 维护在 `src/i18n/locales/en-US/`
   - 数据库：新增幂等 `V{n}__*.sql` 迁移，并保持 `sql/init.sql` 同步
3. 本地启动开发环境（跨平台一键启动，详见 [scripts/README.zh-CN.md](scripts/README.zh-CN.md)）：
   - `npm run dev:doctor`（可选，检查本机工具链与端口）
   - `npm run dev`（自动生成 `.env`、启动基础设施/数据库/全部后端/AI/设备网关/前端）
   - `npm run dev:status` / `npm run dev:logs -- <服务> -f` / `npm run dev:stop` / `npm run dev:down`
4. 本地验证通过后再提交（见下方"提交前检查"）
5. 提交后推送到你的 Fork，并向 `master` 发起 Pull Request
6. 等待 Review 与 CI 通过后合并

禁止提交 `.env`、凭据、令牌或构建产物；本地密钥请使用 `npm run dev:init` 生成。

## 提交前检查

```bash
# 文档（中英配对、语言切换、本地链接）
npm run docs:check

# 后端（全模块编译 + 单元测试）
mvn test -T 4

# 前端（ESLint + 类型检查 + 单元测试 + 生产构建）
cd mes-frontend && npm run lint:check && npm run type-check && npm test && npm run build

# Python AI 服务（语法检查 + 测试）
cd mes-ai-service && python -m compileall -q src && pytest tests -q

# .NET 设备网关（构建 + 协议适配器测试）
dotnet test mes-device-gateway/MesDeviceGateway.sln
dotnet test mes-device-simulator-wpf/MesDeviceSimulator.Core.Tests/MesDeviceSimulator.Core.Tests.csproj
```

> 注意：`vue-tsc` 存在全局类型声明漏检，页面改动请确认 vite 构建（`npm run build`）通过。
> 涉及鉴权/权限改动时，请同步确认网关 `JwtAuthGlobalFilter` 白名单与各控制器 `@RequirePermission` 注解。
> CI 会执行与本地一致的后端、前端、AI pytest、文档与冒烟检查；请保持 PR 聚焦以便快速 Review。

## 提交信息规范

采用 [Conventional Commits](https://www.conventionalcommits.org/)：

- `feat: 新功能`
- `fix: 缺陷修复`
- `docs: 文档更新`
- `refactor: 重构`
- `perf: 性能优化`
- `test: 测试`
- `chore: 构建/工具链`

## Issue 与 PR

- 新手可从 [`good first issue`](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) 标签开始，路线图与里程碑见 [docs/ROADMAP.zh-CN.md](docs/ROADMAP.zh-CN.md)
- 认领任务前请先在 Issue 下留言，说明计划与预计完成时间
- Bug 请附：复现步骤、期望行为、实际行为、浏览器/环境信息
- 功能建议请描述：背景、目标、实现思路
- PR 请关联对应 Issue 编号

## 文档更新

涉及行为变更或数据库 Schema 变更时，请同步维护中英文两个版本：

- `docs/CHANGELOG.md` / `docs/CHANGELOG.zh-CN.md`（新增版本条目）
- `README.md` / `README.zh-CN.md`（如影响使用方式）
- `docs/DATABASE.md` / `docs/DATABASE.zh-CN.md`（如涉及表结构）
- 各模块 `mes-*/README.md` 与 `mes-*/README.zh-CN.md`
- `sql/`（新增迁移脚本，遵循 `V{n}__description.sql` 命名，并保持 `init.sql` 同步）
- 保留每篇文档顶部的语言切换链接，并确认中英文版本的相对链接均可正常解析
