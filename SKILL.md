---
name: ai-iam
description: Bootstrap, authenticate against, and integrate AI-IAM (multi-tenant OIDC/JWT IAM, Agent API keys, token exchange, APISIX forward-auth, and MCP Gateway) in local or staging environments.
---

# AI-IAM Integration & Operations Skill

Use this guide when an AI agent or automation needs to start AI-IAM locally, obtain or exchange scoped credentials, or invoke tools through `mcp-gateway`.

## 1. Local Bootstrap

Requires Docker (PostgreSQL 15), Java 17+, and Node.js 20+.

```bash
# Start PostgreSQL on 127.0.0.1:15432 and boot IAM backend on :8010
make dev-api

# Optional: load demo tenant (`demo`) and apps (`desk`, `notes`)
make seed

# Optional: start Vue 3 admin console (:8011) and sample MCP gateway (:8092)
make dev-web
make dev-mcp
```

Non-blocking verification:

```bash
make test     # IAM unit tests (849) + mcp-gateway tests (19) + Vue tests & build
make verify   # Full PostgreSQL + Flyway integration test suite (*IT)
```

## 2. Credential & Audience Model

AI-IAM isolates human login tokens from downstream AI/MCP execution planes:

- **Human session (`aud=portal`)**: Obtained via `POST /api/v1/auth/login`. Cannot directly call downstream AI or MCP gateways when `forward-auth` enforces audience separation.
- **Scoped delegation (`aud=ai` or `aud=mcp`)**: Exchange a portal JWT via `POST /api/v1/auth/token/exchange` (`audience`, optional `scope`, `tenantId`, `app`). Scopes are intersected with the caller's effective RBAC permissions.
- **Headless Agent (`sk_live_...`)**: Issued per tenant via `POST /api/v1/tenants/{tenantId}/agent-keys` (`name`, `audience`, `scopes`, optional `agentId`, optional `userId` for acting-on-behalf-of attribution and external app ID resolution). A key is locked to a single audience (`ai` or `mcp`).

Seeded gateway scopes (`V1__baseline.sql`):

| Audience | Scope | Access Level | Notes |
| --- | --- | --- | --- |
| `ai` | `ai.chat` | `READ` | LLM chat completion routes |
| `ai` | `ai.workflow.invoke` | `PRIVILEGED` | Headless workflow invocation (hidden from ordinary portal exchange unless granted) |
| `mcp` | `agent.demo.read` | `READ` | Required by sample `demo.ping` MCP tool |
| `mcp` | `agent.demo.propose` | `PROPOSE` | Sample write-proposal scope |

## 3. Token Exchange & MCP Tool Call Flow

### Ask a machine credential what it can do

`sk_live_...` keys are opaque. Do not send `X-Internal-Api-Key` from an agent. Call:

```bash
curl -fsS http://127.0.0.1:8010/api/v1/auth/credential \
  -H "Authorization: Bearer ${AGENT_KEY}"
```

The response contains `active`, `audience`, `scopes`, `tenantId`, `agentCode`, and `expiresAt` for that credential only. A `portal` token returns `active=false` here. On `mcp-gateway`, `tools/list` is already filtered by the caller's scopes and each tool includes `requiredScope`.

### Call MCP with an agent key

```bash
curl -fsS -X POST http://127.0.0.1:8092/mcp \
  -H "Authorization: Bearer ${AGENT_KEY}" \
  -H 'Content-Type: application/json' \
  -d '{
    "jsonrpc": "2.0",
    "id": 1,
    "method": "tools/list"
  }'
```

### Exchange a human JWT for MCP access

```bash
ACCESS_TOKEN=$(curl -fsS -X POST http://127.0.0.1:8010/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"admin@local.test","password":"LocalAdmin123!"}' | jq -r '.data.accessToken')

MCP_TOKEN=$(curl -fsS -X POST http://127.0.0.1:8010/api/v1/auth/token/exchange \
  -H "Authorization: Bearer ${ACCESS_TOKEN}" \
  -H 'Content-Type: application/json' \
  -d '{"audience":"mcp","scope":"agent.demo.read"}' | jq -r '.data.accessToken')
```

### Invoke `demo.ping` on `mcp-gateway` (Streamable HTTP `2025-03-26`)

```bash
curl -fsS -X POST http://127.0.0.1:8092/mcp \
  -H "Authorization: Bearer ${MCP_TOKEN}" \
  -H 'Content-Type: application/json' \
  -d '{
    "jsonrpc": "2.0",
    "id": 1,
    "method": "tools/call",
    "params": {
      "name": "demo.ping",
      "arguments": {"message": "hello from agent"}
    }
  }'
```

Legacy HTTP+SSE transport (`2024-11-05`) is also exposed on `GET /sse`.

## 4. End-to-End Gateway PoC (APISIX + LiteLLM + MCP)

```bash
make poc
```

Runs `gateway/demo/poc.sh`, spinning up APISIX, LiteLLM mock upstream, and IAM `forward-auth` (`/api/v1/internal/forward-auth?audience=...&scope=...`) to prove cross-audience rejection, scope enforcement, and per-tenant agent key auditing.

## 5. Safety Guardrails

- Never commit `.env` files, RS256 PEM private keys, `sk_live_...` keys, or real connector secrets (`DINGTALK_CLIENT_SECRET`, `FXIAOKE_APP_SECRET`).
- In `prod` profile, startup validation (`IamStartupValidation`) refuses weak/default `JWT` secrets, empty `IAM_JWT_PRIVATE_KEY_PEM`/`PUBLIC_KEY_PEM`, or wildcard CORS (`*`).
- Internal gateway/backend-to-IAM endpoints (`/api/v1/internal/**`) require `X-Internal-API-Key` unless explicitly disabled outside production.
