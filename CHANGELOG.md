# Changelog

All notable changes to this project will be documented in this file.

## [0.2.0] - 2026-12-16

### Added

- **CI/CD & Security Automation (`.github/workflows/`)**:
  - `ci.yml`: Automated builds and tests across IAM backend (including PostgreSQL 15 + Flyway `*IT` integration suites), `mcp-gateway`, `web` (`npm test` + Vite build), and Gitleaks secret scanning with `.gitleaks.toml`.
  - `codeql.yml`: Static security analysis for `java-kotlin` and `javascript-typescript`.
  - `release.yml`: Automated tagged builds publishing IAM JAR, MCP Gateway JAR, Admin Console dist bundle, and `SHA256SUMS.txt`.
- **Developer Onboarding & AI-Native Docs**:
  - Added [`Makefile`](Makefile) and [`scripts/dev-local.sh`](scripts/dev-local.sh) for one-command PostgreSQL startup, optional demo seeding (`examples/seed-demo.sql`), and full test/verify runs.
  - Added [`SKILL.md`](SKILL.md) and [`llms.txt`](llms.txt) for AI agent discovery, token exchange workflows, and MCP invocation.
  - Added GitHub Issue/PR templates and Dependabot configuration for Maven, npm, and GitHub Actions.
- **Documentation**:
  - Upgraded [`README.md`](README.md) with Mermaid architecture diagram, capability comparison matrix, security guardrails, and quickstart commands.
  - Added complete Simplified Chinese guide [`README.zh-CN.md`](README.zh-CN.md).

### Changed

- **Frontend Code Splitting (`web/`)**: Converted all 16 view routes in [`web/src/router.js`](web/src/router.js) to dynamic lazy imports and added `manualChunks` (`vue-vendor`, `element-plus`) in [`web/vite.config.js`](web/vite.config.js), reducing the main entry chunk from `1,379.29 kB` to `74.69 kB` (zero Vite chunk warnings).
- **Version Alignment**: Unified project version to `0.2.0` across [`pom.xml`](pom.xml), [`mcp-gateway/pom.xml`](mcp-gateway/pom.xml), [`web/package.json`](web/package.json), and [`web/package-lock.json`](web/package-lock.json).

### Fixed

- Fixed unchecked Mockito generic varargs compiler warnings in [`PermissionGroupAdminServiceTest.java`](src/test/java/com/iam/service/PermissionGroupAdminServiceTest.java) by chaining `.thenReturn(...)` calls.
- Fixed APISIX Admin API port typo (`9181` -> `9180`) in [`gateway/DEPLOY.md`](gateway/DEPLOY.md) to match [`gateway/docker-compose.yml`](gateway/docker-compose.yml) and [`gateway/.env.example`](gateway/.env.example).
- Fixed unquoted `IAM_VERIFICATION_MAIL_SUBJECT` value in [`.env.example`](.env.example) for POSIX shell sourcing and stabilized PostgreSQL integration assertions in [`InternalOrgQueryIT.java`](src/test/java/com/iam/integration/InternalOrgQueryIT.java) and [`RefreshTokenScopesIT.java`](src/test/java/com/iam/integration/RefreshTokenScopesIT.java).

## [0.1.0] - 2026-04-01

### Added

- Initial open-source release with multi-tenant OIDC/JWT IAM core, first-class Agent principals, `sk_live_...` Agent API Keys, RFC 8693 token exchange, APISIX forward-auth gateway integration, sample MCP gateway, and Vue 3 admin console.
