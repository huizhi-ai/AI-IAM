# HuiZhi ACH IAM（Convergent AI Control Hub）

Multi-tenant identity and access management: login, RBAC, OAuth/OIDC, and a small admin console. An optional gateway in `gateway/` checks tokens in front of AI and MCP routes. `mcp-gateway/` is a sample MCP server with one demo tool.

License: [MIT](LICENSE).

![Overview](docs/images/overview.png)

## What you get

- Tenants, users, org tree, apps, roles, and permission codes
- Password login, email verification codes, refresh tokens
- OIDC discovery, authorization code + PKCE, and token exchange
- Agent API keys (`sk_live_...`) for callers that have no browser
- DingTalk and Fxiaoke connectors, both off until you fill in your own app credentials
- Vue admin console

Business apps, menus, and roles are not seeded. Create them in the console, or load [examples/seed-demo.sql](examples/seed-demo.sql).

## Stack

- Java 17, Spring Boot 3.5, PostgreSQL, Flyway, MyBatis
- Vue 3 admin UI in `web/`

Production tokens should be RS256. Local development can use HS256.

## Security

- All example credentials in this repo (`change-me`, `changeme-*`, `local-*`, `poc-*`) are for **local development only**. Replace every one of them before deploying anywhere reachable by others. / 仓库内所有示例口令仅供本地开发，部署前必须全部替换。
- Do not expose port `8010` directly to the internet; the recommended topology is "internet → reverse proxy/gateway → IAM". / 不要把 8010 直接暴露公网，推荐「公网 → 网关 → IAM」。
- The APISIX/LiteLLM compose under `gateway/` is a demo: etcd has no authentication. Do not use it as-is in production. / `gateway/` 是演示编排，etcd 无认证，勿原样上生产。
- Never commit `.env`. / 不要提交 `.env`。
- Report vulnerabilities privately via [SECURITY.md](SECURITY.md). / 安全漏洞请通过 [SECURITY.md](SECURITY.md) 私密报告。

## Documentation / 文档

- [SECURITY.md](SECURITY.md) — vulnerability reporting and production security notes / 漏洞报告与生产安全须知
- [CONTRIBUTING.md](CONTRIBUTING.md) — dev setup, tests, PR conventions / 开发环境、测试与 PR 约定
- [docs/configuration.md](docs/configuration.md) — full environment variable reference / 全部配置项说明
- [CHANGELOG.md](CHANGELOG.md) — release history / 版本变更记录

## Run locally

```bash
docker compose up -d
cp .env.example .env
# export the variables in .env, then:
./mvnw spring-boot:run
```

Postgres listens on `127.0.0.1:15432`. The API listens on `8010`.

- Health: http://localhost:8010/actuator/health
- Swagger: http://localhost:8010/swagger-ui.html
- Admin UI: `cd web && npm install && npm run dev` → http://localhost:8011

Set `IAM_PLATFORM_ADMIN_EMAILS` before the first boot. The platform admin has no password until you activate it:

```http
POST /api/v1/auth/activation/send-code
{ "email": "admin@example.com" }

POST /api/v1/auth/activation/confirm
{ "email": "admin@example.com", "code": "123456", "newPassword": "...", "confirmPassword": "..." }
```

For a local password without mail, set `IAM_DEV_ADMIN_PASSWORD`. Leave it empty outside local development.

## Gateway scopes

Access tokens carry `aud`. `portal` is the console login. Exchange it for `ai` or `mcp`, or for an app code you created.

| Scope | Audience | Notes |
|---|---|---|
| `ai.chat` | `ai` | Chat completion |
| `ai.workflow.invoke` | `ai` | Privileged. Machine credentials only |
| `agent.demo.read` | `mcp` | Example read scope for an app named `demo` |
| `agent.demo.propose` | `mcp` | Example propose scope. It does not call another system |

`mcp-gateway` exposes `demo.ping`, which returns a fixed JSON payload when the caller has `agent.demo.read`.

## External ids

`user_external_ids.system` is a name you choose. The default allowlist is `app-a`:

```bash
IAM_EXTERNAL_ID_SYSTEMS=app-a
IAM_EXTERNAL_ID_INTERNAL_WRITABLE_SYSTEMS=app-a
```

## Not included

This repository does not ship a tenant, a company directory, or product menus. Connectors read every secret from the environment. Do not commit `.env`.

<div align="center">

<div align="center">

# Huizhi AI Lab
汇智 AI 创新部

**A small AI team in China, focused on vertical AI applications that work for everyone.**

我们是来自中国的 AI 应用小团队——专注让垂直领域 AI 应用发挥作用，普惠每一个人。


</div>




