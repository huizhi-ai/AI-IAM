<div align="center">

# AI-IAM

**面向人与 AI 智能体的企业级多租户身份认证、RBAC 与网关治理平台**

[English](README.md) | 简体中文

<sub>由 <b>汇智 AI 实验室</b>（<a href="https://github.com/huizhi-ai">@HuiZhi AI Lab</a>）创建并维护

<sub>由 <b>苏震宇</b>（<a href="https://github.com/suzhenyu-aj">@suzhenyu-aj</a>）开源发起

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

基于 **Java 17**、**Spring Boot 3.5**、**PostgreSQL + Flyway**、**Vue 3** 与 **Apache APISIX** 构建的开源自托管身份平台，内置支持 **MCP 2025-03-26 Streamable HTTP 与 SSE** 的工具网关及完整调用审计。

</div>

---

<p align="center">
  <img src="docs/images/overview.png" alt="AI-IAM 管理控制台概览" width="100%" />
</p>

<details>
<summary><b>📑 目录</b></summary>

- [为什么需要 AI-IAM？](#为什么需要-ai-iam)
- [系统架构](#系统架构)
- [核心特性](#核心特性)
- [核心概念](#核心概念)
- [快速上手](#快速上手)
- [路线图](#路线图)
- [目录结构](#目录结构)
- [网关 Audience 与预置 Scope](#网关-audience-与预置-scope)
- [常见问题](#常见问题)
- [文档与社区资源](#文档与社区资源)
- [参与贡献](#参与贡献)
- [Star 历史](#star-历史)
- [贡献者](#贡献者)
- [开源协议](#开源协议)

</details>

**AI-IAM 是面向 AI 智能体的 OAuth 2.0（授权码 + PKCE）多租户隔离鉴权中心。** 智能体的数量增长总是快过权限模型：在同一个地方完成钉钉组织同步、建立 AI IAM 组织、设置智能体权限、自由组合权限套餐、管理用户与访问角色、签发 API 密钥——不必把校验散落在菜单、接口和数据三处。

*一个鉴权中心，管住所有智能体。*

## 为什么需要 AI IAM？

传统 IAM 只解决了“人登录后台（`aud=portal`）”的问题。一旦企业开始接入大模型网关（LiteLLM / Dify）和 MCP Tool Server，往往会把宽泛的人类会话 Token 直接透传给 AI，或在各处硬编码静态超级 API Key。

**AI IAM 把“人类的会话平面”和“AI / MCP 执行平面”在密码学和网关层面彻底隔离：**

| 能力维度 | 传统人类 IAM | **AI IAM** |
| --- | --- | --- |
| **Audience 隔离** | 单张 Token 跨后台/接口通用 | 网关强制拦截 `aud=portal` 凭证，必须换票为 `ai` 或 `mcp` |
| **一等公民 Agent** | 无独立主体，只能混用服务账号 | 租户内独立管理 AI Agent 主体、委托人与 `maxScopes` 权限上限 |
| **机器凭证管理** | 全局长期有效的通用 Key | 单网关锁定 `sk_live_...`（仅限 `ai` 或 `mcp`），服务端只存 SHA-256 哈希 |
| **动态 Token Exchange** | 缺乏原生实现，需各自手写胶水逻辑 | `POST /api/v1/auth/token/exchange` 依据实时 RBAC 权限做最小交集 |
| **MCP 治理与审计** | 缺少统一的工具发现过滤与调用审计 | 自带 `mcp-gateway`，按 Scope 动态过滤 `tools/list` 并落盘 `tools/call` 审计 |
| **边缘零信任集成** | 各下游服务重复实现 JWT 验签 | 原生支持 Apache APISIX `forward-auth`（`/api/v1/internal/forward-auth`） |

---

## 系统架构

```mermaid
flowchart LR
    H["员工 / CLI 用户"] -->|"POST /api/v1/auth/login"| IAM["AI-IAM 核心服务 (:8010)<br/>多租户 RBAC · RS256 JWKS · 审计"]
    H -->|"1. aud=portal 票据"| EX["Token Exchange<br/>POST /api/v1/auth/token/exchange"]
    EX -->|"2. 最小权限 aud=ai / aud=mcp"| APISIX["Apache APISIX 网关<br/>forward-auth + 限流"]
    A["无人值守 Agent / 脚本<br/>sk_live_...（单网关锁定）"] --> APISIX
    WEB["Vue 3 管理台 (:8011)"] --> IAM

    APISIX -->|"校验 JWT / sk_live_ 与 scope"| FA["/api/v1/internal/forward-auth"]
    FA --> IAM

    APISIX -->|"aud=ai, scope=ai.chat"| LLM["LiteLLM / 大模型上游"]
    APISIX -->|"aud=mcp, scope=agent.*"| MCP["MCP Gateway (:8092)<br/>POST /mcp · GET /sse"]
    MCP -->|"按应用解析员工外部身份 ID"| IAM
    MCP -->|"记录与查询工具调用审计"| IAM
```

---

## 核心特性

- **多租户与细粒度 RBAC 权限体系**：支持租户隔离、组织部门树、权限组、应用级角色与实时权限诊断面板。
- **企业单点登录与组织同步**：可选启用 **钉钉（DingTalk）** 与 **纷享销客（Fxiaoke）** SSO，支持定时同步组织架构镜像。
- **一等公民 AI Agent 与 `sk_live_...` 凭证**：支持以租户为边界创建 AI Agent，签发绑定单个网关的 `sk_live_...` Key，并可选绑定委托员工 `userId` 以支持按应用映射外部身份 ID（External IDs）。
- **可审计 MCP 网关（`mcp-gateway/`）**：原生支持 Streamable HTTP（`2025-03-26` `POST /mcp`、`GET /mcp`）及 HTTP+SSE（`2024-11-05` `GET /sse`），动态按 Scope 裁剪可见工具列表并记录每次 `tools/call`。
- **Fail-Closed 生产级安全基线**：
  - `prod` Profile 启动校验强约束：拒绝弱 JWT Secret、缺省 RS256 私钥、缺失 `X-Internal-API-Key` 或通配符 CORS（`*`）。
  - 支持平滑密钥轮换（`IAM_JWT_KEY_ID` 与 `IAM_JWT_PREVIOUS_PUBLIC_KEY_PEM` 自动暴露于 `/.well-known/jwks.json`）。
  - 内部接口按 Gateway / MCP / 业务读写分域隔离密钥，详见 [`SECURITY.md`](SECURITY.md)。

---

## 核心概念

第一次接触 AI 智能体身份体系？先花 60 秒掌握本 README 反复出现的几个关键词：

| 术语 | 含义 |
| --- | --- |
| **Audience（`aud`）** | Token 的有效边界：`portal` = 人类管理后台，`ai` = 大模型路由，`mcp` = 工具网关。`portal` 票据在 AI / MCP 边界会被直接拒绝。 |
| **Scope** | 凭证具体被允许做什么，例如 `ai.chat`、`agent.demo.read`。换票时会与实时 RBAC 取交集。 |
| **`sk_live_...` Key** | 签发给 AI Agent 的机器凭证，锁定单一 Audience（`ai` 或 `mcp`），服务端仅保存 SHA-256 哈希。 |
| **Token Exchange** | 用人类 `aud=portal` 会话换取降权的 `aud=ai` / `aud=mcp` 票据，接口为 `POST /api/v1/auth/token/exchange`。 |
| **Agent 主体** | 一等公民的 AI 身份，可绑定委托员工 `userId`，让每一次操作都可归属到真实员工。 |

---

## 快速上手

**前置依赖**：Docker（PostgreSQL 15）、Java 17+、Node.js 20+。

### 1. 本地一键启动 IAM 核心与控制台

```bash
git clone https://github.com/huizhi-ai/AI-IAM.git
cd AI-IAM

# 自动启动 PostgreSQL (127.0.0.1:15432)、生成 .env 并启动 IAM 后端 (:8010)
make dev-api

# 可选（另开终端）：导入演示租户 demo 与示例应用 desk / notes
make seed

# 启动 Vue 3 管理台 (:8011)
make dev-web

# 启动示例 MCP 网关 (:8092)
make dev-mcp
```

随时运行 `make help` 查看全部开发者快捷命令。

### 2. 一键体验 APISIX + LiteLLM + MCP 端到端 PoC

一键验证跨网关拦截、Token Exchange 最小权限裁剪、`sk_live_...` 鉴权与 `demo.ping` MCP 工具调用：

```bash
make poc
```

场景说明详见 [`gateway/demo/README.md`](gateway/demo/README.md)。

### 3. 运行测试与集成验证

```bash
make test     # 运行 IAM 单元测试 + MCP 网关测试 + 前端单测与 Vite 构建
make verify   # 启动本地 PostgreSQL 并运行全量 Flyway 集成测试 (*IT)
```

---

## 路线图

- [x] 多租户 RBAC + RS256 JWKS 与平滑密钥轮换
- [x] 一等公民 AI Agent 与单网关 `sk_live_...` 凭证
- [x] 可审计 MCP 网关（Streamable HTTP `2025-03-26` + SSE `2024-11-05`）
- [x] 基于 APISIX 的零信任 `forward-auth` 边缘集成
- [ ] OIDC 社交登录（Google / GitHub / Microsoft Entra ID）
- [ ] Agent Scope 的策略即代码（OPA / Cedar）
- [ ] Helm Chart 与一键云部署
- [ ] 面向换票与 Agent Key 的 Python & TypeScript SDK

有我们尚未覆盖的场景？欢迎[提交 Issue](https://github.com/huizhi-ai/AI-IAM/issues/new/choose)告诉我们。

---

## 目录结构

```text
AI-IAM/
├── src/                      # Spring Boot 3.5 IAM 核心后端（OIDC/JWT、RBAC、SSO、Agent 与审计）
├── mcp-gateway/              # 独立 MCP 网关模块（Streamable HTTP + SSE）
├── web/                      # Vue 3 + Element Plus 管理台（已配置路由懒加载与分包）
├── gateway/                  # Apache APISIX 路由编排、forward-auth、DEPLOY.md 与 PoC 脚本
├── examples/                 # 可选演示 SQL 种子数据（demo 租户与示例应用）
├── scripts/                  # 本地一键启动脚本 dev-local.sh 与构建部署脚本
├── docs/                     # 中英文环境变量参考、网关指引与控制台截图
├── SKILL.md                  # 面向 AI Agent 的集成与调用技能指南
└── llms.txt                  # 面向大模型与代码助手的仓库结构索引
```

---

## 网关 Audience 与预置 Scope

[`V1__baseline.sql`](src/main/resources/db/migration/V1__baseline.sql) 在初始化数据库表结构时仅预置 4 个最小网关 Scope，不耦合任何具体业务菜单或角色：

| Audience | Scope | 级别 | 说明 |
| --- | --- | --- | --- |
| `ai` | `ai.chat` | `READ` | 通过 APISIX 代理大模型对话路由 |
| `ai` | `ai.workflow.invoke` | `PRIVILEGED` | 后台高权限工作流机器调用 |
| `mcp` | `agent.demo.read` | `READ` | 调用 `mcp-gateway` 示例工具 `demo.ping` 所需权限 |
| `mcp` | `agent.demo.propose` | `PROPOSE` | 示例写提案级 MCP Scope |

人类换票与 AI Agent 鉴权调用示例详见 [`SKILL.md`](SKILL.md)。

---

## 常见问题

<details>
<summary><b>AI-IAM 是要替代 Keycloak / Auth0 / Okta 吗？</b></summary>

它更像互补关系。AI-IAM 聚焦 AI / MCP 执行面——Agent 主体、Audience 隔离、受限机器凭证与工具调用审计，同时仍为管理面提供人类 SSO 与 RBAC。
</details>

<details>
<summary><b>必须使用 Apache APISIX 吗？</b></summary>

不必须。APISIX 是推荐的零信任 `forward-auth` 边缘，但 IAM 核心、Token Exchange 与 MCP 网关均可独立运行，任何网关都能调用 `/api/v1/internal/forward-auth`。
</details>

<details>
<summary><b>Agent 凭证如何存储？</b></summary>

`sk_live_...` 在创建时仅展示一次，服务端只保存 SHA-256 哈希，且每把 Key 锁定单一 Audience（`ai` 或 `mcp`）。
</details>

<details>
<summary><b>支持哪些 MCP 传输方式？</b></summary>

Streamable HTTP（`2025-03-26`：`POST /mcp`、`GET /mcp`）与 HTTP+SSE（`2024-11-05`：`GET /sse`）。
</details>

<details>
<summary><b>是否支持国内企业 SSO？</b></summary>

支持。可选启用钉钉（DingTalk）与纷享销客（Fxiaoke）连接器，并支持定时组织架构同步任务。
</details>

<details>
<summary><b>是否已达到生产可用？</b></summary>

`prod` Profile 会在弱/缺失 RS256 私钥、缺少内部 API Key 或通配符 CORS 时直接失败关闭。详见 [`SECURITY.md`](SECURITY.md)。项目当前为 v0.2.0，仍在快速迭代。
</details>

---

## 文档与社区资源

- **AI-Native 文档**：[`SKILL.md`](SKILL.md) · [`llms.txt`](llms.txt)
- **配置与运维指南**：[`docs/configuration.md`](docs/configuration.md) · [`gateway/README.md`](gateway/README.md) · [`gateway/DEPLOY.md`](gateway/DEPLOY.md) · [`docs/AI身份与网关说明.md`](docs/AI身份与网关说明.md)
- **安全与版本说明**：[`SECURITY.md`](SECURITY.md) · [`CHANGELOG.md`](CHANGELOG.md) · [`CONTRIBUTING.md`](CONTRIBUTING.md)
- **社区与支持**：
  - 🐛 Bug 与需求反馈 → [Issues](https://github.com/huizhi-ai/AI-IAM/issues) · [模板](https://github.com/huizhi-ai/AI-IAM/issues/new/choose)
  - 🔐 安全漏洞披露 → 见 [`SECURITY.md`](SECURITY.md)
  - ⭐ 如果 AI-IAM 帮你省了时间，点个 Star 能让更多人发现它。

---

## 参与贡献

我们欢迎任何规模的贡献——Bug 报告、文档、新连接器与 SDK。

- 本地搭建与 PR 规范请阅读 [`CONTRIBUTING.md`](CONTRIBUTING.md)。
- 第一次参与？可从标记为 [`good first issue`](https://github.com/huizhi-ai/AI-IAM/labels/good%20first%20issue) 的 Issue 入手。
- 合并前需通过 CI（`make test` / `make verify`）。

---

## Star 历史

<a href="https://star-history.com/#huizhi-ai/AI-IAM&Date">
  <img src="https://api.star-history.com/svg?repos=huizhi-ai/AI-IAM&type=Date" alt="Star History Chart" width="600" />
</a>

---

## 贡献者

<a href="https://github.com/huizhi-ai/AI-IAM/graphs/contributors">
  <img src="https://contrib.rocks/image?repo=huizhi-ai/AI-IAM" alt="AI-IAM 贡献者" />
</a>

- **苏震宇（Zhenyu Su）**（[@suzhenyu-aj](https://github.com/suzhenyu-aj)）— 项目发起人与维护者
- 感谢所有提 Issue、提 PR、完善文档的同学，完整名单见 [Contributors](https://github.com/huizhi-ai/AI-IAM/graphs/contributors)。

---

## 开源协议

基于 [MIT License](LICENSE) 开源。

<div align="center">

# HuiZhi AI Lab
汇智 AI 创新部

**A small AI team in China, focused on vertical AI applications that work for everyone.**

我们是来自中国的 AI 应用小团队——专注让垂直领域 AI 应用发挥作用，普惠每一个人。

由 **苏震宇**（[@suzhenyu-aj](https://github.com/suzhenyu-aj)）为开源发起人。

</div>
