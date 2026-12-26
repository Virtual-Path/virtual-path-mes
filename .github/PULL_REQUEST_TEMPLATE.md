## Description / 变更描述

<!-- Briefly describe the change and its motivation. / 简要说明本次变更内容与动机。 -->

Closes #<issue_number>

## Change Type / 变更类型

- [ ] feat: New feature / 新功能
- [ ] fix: Bug fix / 缺陷修复
- [ ] docs: Documentation / 文档更新
- [ ] refactor: Refactoring / 重构
- [ ] perf: Performance / 性能优化
- [ ] chore: Build / tooling / 构建或工具链

## Pre-submit Checklist / 提交前检查

- [ ] Backend `mvn compile` (or `mvn test`) passes if Java changed / 后端编译或测试通过（如改动 Java）
- [ ] Frontend `npm run lint:check`, `npm run type-check`, `npm test` and `npm run build` pass if frontend changed / 前端检查、测试与构建通过（如改动前端）
- [ ] Python `python -m compileall -q src` and `pytest tests -q` pass if AI service changed / Python 语法检查与测试通过（如改动 AI 服务）
- [ ] Documentation `npm run docs:check` passes if Markdown docs changed / 文档中英配对、语言切换与链接检查通过（如改动文档）
- [ ] .NET `dotnet build` and gateway / simulator core tests pass if device gateway or simulator changed / .NET 构建与网关/模拟器核心测试通过（如改动设备网关或模拟器）
- [ ] Database schema changes include a `sql/` migration and update `docs/DATABASE.md` or `docs/DATABASE.zh-CN.md` / 数据库 Schema 变更已同步迁移脚本与数据库文档
- [ ] Documentation is updated in both English and Chinese where applicable / 文档已同步更新英文与中文版本
- [ ] `docs/CHANGELOG.md` / `docs/CHANGELOG.zh-CN.md` updated for behavior changes / 涉及行为变更时已更新更新日志

## Testing / 测试说明

<!-- Describe how the change was verified locally. / 说明本地如何验证了本次变更。 -->
