[English](SUPPORT.md) | **简体中文**

# 获取支持

感谢使用 Virtual Path MES。本页说明如何获取帮助以及反馈问题时需要提供的信息。

## 提问前先检查

1. 阅读[文档中心](docs/README.zh-CN.md)、[开发指南](docs/DEVELOPMENT.zh-CN.md)与[部署指南](docs/DEPLOYMENT.zh-CN.md)。
2. 搜索已有的 [GitHub Issue](https://github.com/Virtual-Path/virtual-path-mes/issues)，确认问题是否已被报告。
3. 运行本地诊断并收集日志：
   ```bash
   npm run dev:doctor
   npm run dev:status
   npm run dev:logs -- <service>
   ```
4. 分享日志或配置前先脱敏：不要包含 `.env` 内容、JWT 令牌、密码或私钥。

## 获取帮助

| 需求 | 途径 |
| --- | --- |
| 缺陷反馈 | 提交 [Bug Report](https://github.com/Virtual-Path/virtual-path-mes/issues/new?template=bug_report.yml) |
| 功能或改进建议 | 提交 [Feature Request](https://github.com/Virtual-Path/virtual-path-mes/issues/new?template=feature_request.yml) |
| 参与贡献 | 阅读 [CONTRIBUTING.zh-CN.md](CONTRIBUTING.zh-CN.md) 并浏览 [Good First Issues](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) |
| 安全漏洞 | 按[安全政策](SECURITY.zh-CN.md)私下报告，请勿提交公开 Issue |
| 社区行为准则 | 阅读[行为准则](CODE_OF_CONDUCT.zh-CN.md) |

## Bug 反馈建议内容

- Virtual Path MES 版本号或 commit hash
- 受影响的模块：前端、网关、认证、工单、工艺、质量、看板、AI 服务、设备网关、数据库脚本
- 操作系统、浏览器、JDK / Node.js / Python / .NET 版本
- 最小复现步骤、期望行为与实际行为
- 已脱敏的日志或截图

## 支持的版本

安全修复与缺陷修复面向最新的 `v1.1.x` 版本线；旧版本仅提供力所能及的指导。
