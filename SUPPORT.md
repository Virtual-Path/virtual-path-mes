**English** | [简体中文](SUPPORT.zh-CN.md)

# Support

Thanks for using Virtual Path MES. This page explains where to get help and what to include when reporting a problem.

## Before Asking for Help

1. Check the [Documentation Hub](docs/README.md), [Development Guide](docs/DEVELOPMENT.md) and [Deployment Guide](docs/DEPLOYMENT.md).
2. Search existing [GitHub Issues](https://github.com/Virtual-Path/virtual-path-mes/issues) to see whether the problem has already been reported.
3. Run the local diagnostics and collect logs:
   ```bash
   npm run dev:doctor
   npm run dev:status
   npm run dev:logs -- <service>
   ```
4. Remove secrets before sharing logs or configuration: never include `.env` values, JWT tokens, passwords or private keys.

## Getting Help

| Need | Where to go |
| --- | --- |
| Bug report | Open a [Bug Report](https://github.com/Virtual-Path/virtual-path-mes/issues/new?template=bug_report.yml) |
| Feature or improvement idea | Open a [Feature Request](https://github.com/Virtual-Path/virtual-path-mes/issues/new?template=feature_request.yml) |
| Start contributing | Read [CONTRIBUTING.md](CONTRIBUTING.md) and browse [Good First Issues](https://github.com/Virtual-Path/virtual-path-mes/labels/good%20first%20issue) |
| Security vulnerability | Follow the [Security Policy](SECURITY.md) and report privately; do not open a public issue |
| Community expectations | Read the [Code of Conduct](CODE_OF_CONDUCT.md) |

## What to Include in a Bug Report

- Virtual Path MES version or commit hash
- Affected module(s): frontend, gateway, auth, workorder, process, quality, dashboard, AI service, device gateway, database scripts
- Operating system, browser, JDK / Node.js / Python / .NET versions
- Minimal reproduction steps, expected behavior and actual behavior
- Relevant logs or screenshots with secrets removed

## Supported Versions

Security and bug fixes target the latest `v1.1.x` release line. Older versions may receive best-effort guidance only.
