<div align="center">

# AI IAM

**Enterprise Identity, RBAC & Gateway Governance for Humans and AI Agents**

English | [简体中文](README.zh-CN.md)

<sub>Created & maintained by <b>HuiZhi AI Lab </b> (<a href="https://github.com/huizhi-ai">@HuiZhi AI Lab</a>) 

<sub>OpenSource Initiator by <b>Zhenyu Su</b> (<a href="https://github.com/suzhenyu-aj">@suzhenyu-aj</a>) 


[![CI](https://github.com/huizhi-ai/AI-IAM/actions/workflows/ci.yml/badge.svg)](https://github.com/huizhi-ai/AI-IAM/actions/workflows/ci.yml)
[![CodeQL](https://github.com/huizhi-ai/AI-IAM/actions/workflows/codeql.yml/badge.svg)](https://github.com/huizhi-ai/AI-IAM/actions/workflows/codeql.yml)
[![Release](https://img.shields.io/github/v/release/huizhi-ai/AI-IAM?display_name=tag)](https://github.com/huizhi-ai/AI-IAM/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Java 17](https://img.shields.io/badge/Java-17-orange.svg)](pom.xml)
[![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F.svg)](pom.xml)
[![Vue 3](https://img.shields.io/badge/Vue-3-4FC08D.svg)](web/package.json)

[![GitHub Stars](https://img.shields.io/github/stars/huizhi-ai/AI-IAM?style=social)](https://github.com/huizhi-ai/AI-IAM/stargazers)
[![GitHub Forks](https://img.shields.io/github/forks/huizhi-ai/AI-IAM?style=social)](https://github.com/huizhi-ai/AI-IAM/forks)
[![Contributors](https://img.shields.io/github/contributors/huizhi-ai/AI-IAM)](https://github.com/huizhi-ai/AI-IAM/graphs/contributors)
[![PRs Welcome](https://img.shields.io/badge/PRs-welcome-brightgreen.svg)](CONTRIBUTING.md)

Self-hosted, multi-tenant IAM platform built with **Java 17**, **Spring Boot 3.5**, **PostgreSQL + Flyway**, **Vue 3**, **Apache APISIX**, and an auditable **MCP Gateway** (`2025-03-26` Streamable HTTP + `2024-11-05` SSE).

</div>

---

<p align="center">
  <img src="docs/images/overview.png" alt="AI-IAM Admin Console Overview" width="100%" />
</p>

<details>
<summary><b>📑 Table of Contents</b></summary>

- [Why AI-IAM?](#why-ai-iam)
- [Architecture](#architecture)
- [Core Capabilities](#core-capabilities)
- [Key Concepts](#key-concepts)
- [Quick Start](#quick-start)
- [Roadmap](#roadmap)
- [Repository Structure](#repository-structure)
- [Gateway Audiences & Seeded Scopes](#gateway-audiences--seeded-scopes)
- [FAQ](#faq)
- [Documentation & Community](#documentation--community)
- [Contributing](#contributing)
- [Star History](#star-history)
- [Contributors](#contributors)
- [License](#license)

</details>

**AI-IAM is an OAuth 2.0 (authorization code + PKCE) + multi-tenant isolation auth center built for AI agents.** Agents multiply faster than your permission model: sync a DingTalk org, create an AI IAM org, set agent permissions, compose permission bundles freely, manage users and access roles, and issue API keys — all in one place instead of scattering checks across menus, APIs and data.

*One auth center, every agent.*

## Why AI-IAM?


Traditional IAM systems stop at human login (`aud=portal`). When teams connect LLMs, workflow orchestrators, or Model Context Protocol (MCP) tool servers, they often leak broad user sessions or hardcode static shared API keys.

**AI IAM enforces strict audience isolation and least privilege across human sessions and autonomous AI agents:**

| Capability | Traditional Human IAM | **AI-IAM** |
| --- | --- | --- |
| **Audience Isolation** | Single session token reused everywhere | `aud=portal` is rejected at AI & MCP gateways; requires explicit exchange |
| **AI Agent Principals** | Treated as service accounts without delegation | First-class Agent entities with delegator attribution and `maxScopes` caps |
| **Machine Credentials** | Long-lived wildcard bearer tokens | Single-audience `sk_live_...` keys (`ai` or `mcp` only), SHA-256 hashed at rest |
| **Token Exchange** | Limited or manual custom glue | `POST /api/v1/auth/token/exchange` intersects requested scopes with live RBAC |
| **MCP Governance** | Application-specific ad-hoc wrappers | Built-in `mcp-gateway` with scope-filtered `tools/list` and tool-call auditing |
| **Edge Integration** | Manual JWT verification per service | Zero-trust APISIX `forward-auth` (`/api/v1/internal/forward-auth`) out of the box |


---

## Architecture

```mermaid
flowchart LR
    H["Human User<br/>Browser / CLI"] -->|"POST /api/v1/auth/login"| IAM["AI-IAM Core (:8010)<br/>Multi-Tenant RBAC · RS256 JWKS · Audit"]
    H -->|"1. aud=portal JWT"| EX["Token Exchange<br/>POST /api/v1/auth/token/exchange"]
    EX -->|"2. Scoped aud=ai / aud=mcp"| APISIX["Apache APISIX Edge<br/>forward-auth + rate limits"]
    A["Autonomous Agent / Script<br/>sk_live_... (single audience)"] --> APISIX
    WEB["Vue 3 Admin Console (:8011)"] --> IAM

    APISIX -->|"Verify JWT / sk_live_ + scope"| FA["/api/v1/internal/forward-auth"]
    FA --> IAM

    APISIX -->|"aud=ai, scope=ai.chat"| LLM["LiteLLM / Model Upstream"]
    APISIX -->|"aud=mcp, scope=agent.*"| MCP["MCP Gateway (:8092)<br/>POST /mcp · GET /sse"]
    MCP -->|"Resolve acting employee external ID"| IAM
    MCP -->|"Query tool audit trail"| IAM
```

---

## Core Capabilities

- **Multi-Tenant Identity & Fine-Grained RBAC**: Tenant isolation, org units, hierarchical permission groups, application-scoped roles, and dynamic access diagnostics.
- **Enterprise SSO & Org Sync**: Pluggable **DingTalk** and **Fxiaoke** connectors (opt-in via env flags) plus weekly organization mirror sync jobs.
- **First-Class Agents & `sk_live_...` Keys**: Model AI agents separately from human accounts, constrain selectable scopes per tenant/gateway, and bind optional `userId` for acting-on-behalf-of accountability and downstream external ID lookup.
- **Auditable MCP Gateway (`mcp-gateway/`)**: Implements MCP Streamable HTTP (`2025-03-26` `POST /mcp`, `GET /mcp`) and HTTP+SSE (`2024-11-05` `GET /sse`), filters `tools/list` by caller scopes, and records every `tools/call` invocation.
- **Production-Hardened Defaults**:
  - `prod` startup validation fails closed on weak/missing JWT keys (`RS256` required), missing `X-Internal-API-Key`, or wildcard CORS (`*`).
  - Smooth RS256 key rotation (`IAM_JWT_KEY_ID` + `IAM_JWT_PREVIOUS_PUBLIC_KEY_PEM` exposed at `/.well-known/jwks.json`).
  - Scoped internal keys across Gateway, MCP, and Business Read/Write boundaries. See [`SECURITY.md`](SECURITY.md).

---

## Key Concepts

New to AI-agent identity? Here is the 60-second vocabulary used throughout this README:

| Term | What it means |
| --- | --- |
| **Audience (`aud`)** | The boundary a token is valid for: `portal` = human admin console, `ai` = model / LLM routes, `mcp` = tool gateway. A `portal` token is rejected at the AI & MCP edges. |
| **Scope** | What a credential is actually allowed to do, e.g. `ai.chat`, `agent.demo.read`. Requested scopes are intersected with live RBAC at exchange time. |
| **`sk_live_...` key** | A machine credential issued to an AI Agent, locked to a single audience (`ai` or `mcp`), stored only as a SHA-256 hash. |
| **Token Exchange** | Swap a human `aud=portal` session for a down-scoped `aud=ai` / `aud=mcp` token via `POST /api/v1/auth/token/exchange`. |
| **Agent principal** | A first-class AI identity with an optional delegating `userId`, so every action is attributable to a real employee. |

---

## Quick Start

**Prerequisites**: Docker (PostgreSQL 15), Java 17+, Node.js 20+.

### 1. Boot IAM Core + Admin Console Locally

```bash
# Clone repository
git clone https://github.com/huizhi-ai/AI-IAM.git
cd AI-IAM

# Start PostgreSQL (127.0.0.1:15432), create .env, and run IAM API (:8010)
make dev-api

# Optional (in another terminal): load demo tenant ('demo') & apps ('desk', 'notes')
make seed

# Start Vue 3 Admin Console (:8011)
make dev-web

# Start sample MCP Gateway (:8092)
make dev-mcp
```

All local startup and PoC targets can be inspected anytime via `make help`.

### 2. Run the Full APISIX + LiteLLM + MCP End-to-End PoC

Verify cross-audience token rejection, `sk_live_...` key enforcement, and live MCP tool calls in a single command:

```bash
make poc
```

See [`gateway/demo/README.md`](gateway/demo/README.md) for scenario walkthroughs.

### 3. Run Automated Tests

```bash
make test     # IAM unit tests + MCP Gateway tests + Vue 3 tests & Vite production build
make verify   # Full PostgreSQL 15 + Flyway integration suites (*IT)
```

---

## Roadmap

- [x] Multi-tenant RBAC + RS256 JWKS with smooth key rotation
- [x] First-class AI Agents & single-audience `sk_live_...` keys
- [x] Auditable MCP Gateway (Streamable HTTP `2025-03-26` + SSE `2024-11-05`)
- [x] Zero-trust APISIX `forward-auth` edge integration
- [ ] OIDC social login (Google / GitHub / Microsoft Entra ID)
- [ ] Policy-as-code for agent scopes (OPA / Cedar)
- [ ] Helm chart & one-click cloud deployment
- [ ] Python & TypeScript SDKs for token exchange and agent keys

Have a use case we're missing? [Open an issue](https://github.com/huizhi-ai/AI-IAM/issues/new/choose) and tell us about it.

---

## Repository Structure

```text
AI-IAM/
├── src/                      # Spring Boot 3.5 IAM Core (OIDC/JWT, RBAC, SSO, Agents, Audits)
├── mcp-gateway/              # Standalone Spring Boot MCP server (Streamable HTTP + SSE)
├── web/                      # Vue 3 + Element Plus Admin Console (lazy-loaded & chunked)
├── gateway/                  # Apache APISIX routes, forward-auth config, DEPLOY.md & PoC
├── examples/                 # Optional demo SQL seed (tenant + apps)
├── scripts/                  # Local dev bootstrap (dev-local.sh) & Docker build/deploy scripts
├── docs/                     # Configuration reference, gateway guides & screenshots
├── SKILL.md                  # AI Agent integration playbook
└── llms.txt                  # LLM-friendly architecture & entrypoint index
```

---

## Gateway Audiences & Seeded Scopes

[`V1__baseline.sql`](src/main/resources/db/migration/V1__baseline.sql) creates the schema and seeds four minimal gateway scopes across two isolated audiences (app-level menus/roles are intentionally left for your deployment):

| Audience | Scope | Type / Tier | Purpose |
| --- | --- | --- | --- |
| `ai` | `ai.chat` | `READ` | Model completion routes via APISIX + LiteLLM |
| `ai` | `ai.workflow.invoke` | `PRIVILEGED` | Headless workflow invocation |
| `mcp` | `agent.demo.read` | `READ` | Required to call sample `demo.ping` tool on `mcp-gateway` |
| `mcp` | `agent.demo.propose` | `PROPOSE` | Sample proposal-level MCP scope |

For how humans exchange `aud=portal` tokens for `aud=ai`/`mcp` and how agents authenticate with `sk_live_...`, read [`SKILL.md`](SKILL.md).

---

## FAQ

<details>
<summary><b>Is AI-IAM a replacement for Keycloak / Auth0 / Okta?</b></summary>

It complements them. AI-IAM focuses on the AI / MCP execution plane — agent principals, audience isolation, scoped machine keys, and tool-call auditing — while still providing human SSO and RBAC for the admin plane.
</details>

<details>
<summary><b>Do I need Apache APISIX to use it?</b></summary>

No. APISIX is the recommended edge for zero-trust `forward-auth`, but the IAM core, token exchange, and MCP gateway run standalone. You can call `/api/v1/internal/forward-auth` from any gateway.
</details>

<details>
<summary><b>How are agent keys stored?</b></summary>

`sk_live_...` keys are shown once at creation and stored only as a SHA-256 hash; each key is bound to a single audience (`ai` or `mcp`).
</details>

<details>
<summary><b>Which MCP transports are supported?</b></summary>

Streamable HTTP (`2025-03-26`: `POST /mcp`, `GET /mcp`) and HTTP+SSE (`2024-11-05`: `GET /sse`).
</details>

<details>
<summary><b>Does it support Chinese enterprise SSO?</b></summary>

Yes — opt-in DingTalk and Fxiaoke connectors plus scheduled organization-sync jobs.
</details>

<details>
<summary><b>Is it production-ready?</b></summary>

The `prod` profile fails closed on weak/missing RS256 keys, missing internal API keys, or wildcard CORS. See [`SECURITY.md`](SECURITY.md). The project is at v0.2.0 — expect fast iteration.
</details>

---

## Documentation & Community

- **AI-Native Guides**: [`SKILL.md`](SKILL.md) · [`llms.txt`](llms.txt)
- **Configuration & Operations**: [`docs/configuration.md`](docs/configuration.md) · [`gateway/README.md`](gateway/README.md) · [`gateway/DEPLOY.md`](gateway/DEPLOY.md)
- **Security & Releases**: [`SECURITY.md`](SECURITY.md) · [`CHANGELOG.md`](CHANGELOG.md) · [`CONTRIBUTING.md`](CONTRIBUTING.md)
- **Community & Support**:
  - 🐛 Bug reports & feature requests → [Issues](https://github.com/huizhi-ai/AI-IAM/issues) · [templates](https://github.com/huizhi-ai/AI-IAM/issues/new/choose)
  - 🔐 Security disclosures → see [`SECURITY.md`](SECURITY.md)
  - ⭐ If AI-IAM saves you time, a star helps others discover it.

---

## Contributing

Contributions of every size are welcome — bug reports, docs, new connectors, and SDKs.

- Read [`CONTRIBUTING.md`](CONTRIBUTING.md) for local setup and PR guidelines.
- New to the codebase? Start with issues labeled [`good first issue`](https://github.com/huizhi-ai/AI-IAM/labels/good%20first%20issue).
- CI must pass (`make test` / `make verify`) before a PR is merged.

---

## Star History

<a href="https://star-history.com/#huizhi-ai/AI-IAM&Date">
  <img src="https://api.star-history.com/svg?repos=huizhi-ai/AI-IAM&type=Date" alt="Star History Chart" width="600" />
</a>

---

## Contributors

<a href="https://github.com/huizhi-ai/AI-IAM/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=huizhi-ai/AI-IAM" alt="AI-IAM contributors" />
</a>

- **Zhenyu Su** ([@suzhenyu-aj](https://github.com/suzhenyu-aj)) — creator & maintainer
- Thanks to everyone who has reported issues, opened PRs, or improved the docs — see the full list in [Contributors](https://github.com/huizhi-ai/AI-IAM/graphs/contributors).

---

## License

Released under the [MIT License](LICENSE).


<div align="center">

# HuiZhi AI Lab
汇智 AI 创新部

**A small AI team in China, focused on vertical AI applications that work for everyone.**

我们是来自中国的 AI 应用小团队——专注让垂直领域 AI 应用发挥作用，普惠每一个人。

Created and maintained by **Zhenyu Su** ([@suzhenyu-aj](https://github.com/suzhenyu-aj)).

</div>
