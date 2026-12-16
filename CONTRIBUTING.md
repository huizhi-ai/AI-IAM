# Contributing

[中文](#贡献指南) | [English](#contributing-english)

## 贡献指南

感谢你的兴趣！欢迎 issue、PR、文档改进和测试补充。

**安全漏洞请不要开公开 issue**，走 [SECURITY.md](SECURITY.md) 的私密报告渠道。

### 环境要求

- JDK 17+
- Node.js 20+（前端 Vite 构建）
- Docker（本地 PostgreSQL）

### 本地启动

```bash
# 1. 启动 PostgreSQL（127.0.0.1:15432，默认口令 change-me）
docker compose up -d

# 2. 准备环境变量。Spring Boot 不会自动加载 .env，
#    请在 shell 里 export、配置到 IDE 运行环境，或使用 dotenv 插件
cp .env.example .env

# 3. 启动后端（端口 8010，默认 profile=local）
./mvnw spring-boot:run

# 4. 启动前端（端口 8011）
cd web
npm ci
npm run dev
```

完整配置项说明见 [docs/configuration.md](docs/configuration.md)。

### 测试

提交 PR 前请确保相关测试通过：

```bash
# 后端单元测试（不需要数据库之外的服务，但需要有数据库连接配置——surefire 排除 *IT）
./mvnw test

# 前端测试
cd web && npm test

# mcp-gateway 示例服务测试
cd mcp-gateway && ./mvnw test

# 集成测试：需要 127.0.0.1:15432 上可连的 PostgreSQL（docker compose 起的即可）
# 注意：集成测试会在该库中写入并清理 it-% 前缀的数据，请使用一次性数据库
./mvnw verify
```

### 提交约定

- 一个 PR 只做一件事，尽量小；
- 描述清楚「为什么」而不只是「做了什么」；
- 涉及行为变更时同步更新文档与 CHANGELOG.md 的 Unreleased 段；
- 不要提交任何真实密钥、口令、内部地址；`.env` 已在 `.gitignore` 中，请勿用 `git add -f` 强制添加；
- 新增配置项时，同步更新 `.env.example` 与 `docs/configuration.md`。

### 许可证

提交即表示你同意以本仓库的 MIT License 授权你的贡献（inbound=outbound）。

---

## Contributing (English)

Thanks for your interest! Issues, PRs, documentation improvements, and tests are all welcome.

**Do not open public issues for security vulnerabilities** — use the private reporting
channel described in [SECURITY.md](SECURITY.md).

### Requirements

- JDK 17+
- Node.js 20+ (for the Vite frontend build)
- Docker (for local PostgreSQL)

### Run locally

```bash
# 1. Start PostgreSQL (127.0.0.1:15432, default password change-me)
docker compose up -d

# 2. Prepare environment variables. Spring Boot does NOT load .env automatically;
#    export them in your shell, configure them in your IDE run config, or use a dotenv plugin
cp .env.example .env

# 3. Start the backend (port 8010, default profile=local)
./mvnw spring-boot:run

# 4. Start the frontend (port 8011)
cd web
npm ci
npm run dev
```

See [docs/configuration.md](docs/configuration.md) for the full configuration reference.

### Tests

Please make sure relevant tests pass before opening a PR:

```bash
# Backend unit tests (surefire excludes *IT)
./mvnw test

# Frontend tests
cd web && npm test

# mcp-gateway sample server tests
cd mcp-gateway && ./mvnw test

# Integration tests: require a reachable PostgreSQL on 127.0.0.1:15432
# (the docker compose instance works). NOTE: integration tests write and clean up
# rows prefixed with it-% in that database — use a disposable database.
./mvnw verify
```

### Commit conventions

- One PR does one thing; keep it small;
- Explain **why**, not just what;
- Update docs and the Unreleased section of CHANGELOG.md when behavior changes;
- Never commit real secrets, passwords, or internal addresses. `.env` is gitignored —
  do not force-add it;
- When adding a configuration item, update both `.env.example` and
  `docs/configuration.md`.

### License

By contributing, you agree that your contributions are licensed under this repository's
MIT License (inbound=outbound).
