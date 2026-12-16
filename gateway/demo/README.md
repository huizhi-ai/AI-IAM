# 本地 PoC

验证路径：客户端 → APISIX :4000 → IAM 验票 → LiteLLM（mock 模型）或 mcp-gateway。不调用外部模型。

## 依赖

- Docker
- Java 17、本仓库 `mvnw`
- Python 3、curl

## 运行

```bash
cd gateway/demo
chmod +x poc.sh
./poc.sh
```

脚本会：

1. 启动独立 Postgres `:25432`（不占用本机 15432）与 IAM `:8010`（`IAM_DEV_ADMIN_PASSWORD=PocAdmin123`，跳过邮箱激活）
2. 创建租户 `poc` / `poc-b`，签发对话、工作流、MCP、仅 `agent.demo.propose`、待吊销 Key
3. 启动 mcp-gateway `:8092`
4. `docker compose` 叠加 mock 模型（含流式、`qwen-plus` 500）+ chat 限频 5 次/分钟
5. 断言下列状态

| 用例 | 期望 |
|------|------|
| 四条路由 `OPTIONS` | 200 |
| 无凭证对话 | 401 |
| portal / mcp Key 调对话 | 403 |
| ai Key 调对话 | 200 + `X-Request-Id` |
| `stream: true` | 200，含 `data:` 与 `[DONE]` |
| `qwen-plus`（mock 500） | 200，落到 `qwen-turbo` |
| ai.chat Key 调工作流 | 403 |
| `ai.workflow.invoke` Key 调工作流 | 200（mock） |
| ai Key 调 `/mcp`、`/sse` | 403 |
| mcp Key `tools/list` | 200 |
| mcp Key `tools/call` `demo.ping` | 200，固定 JSON |
| 仅 `agent.demo.propose` 调 `demo.ping` | JSON-RPC `Missing scope` |
| mcp Key `GET /sse` | 200，`event: endpoint` |
| `DELETE` Agent Key 后再对话 | 401 |
| 租户 poc 429 时 poc-b 对话 | 200 |

浏览器联调 CORS：

```bash
python3 -m http.server 8099 --directory gateway/demo
```

打开 `http://127.0.0.1:8099/`，填入 `demo/.run/ai.key`。

## 环境变量

| 变量 | 默认 |
|------|------|
| `IAM_POC_EMAIL` | `poc-admin@localhost` |
| `IAM_DEV_ADMIN_PASSWORD` | `PocAdmin123` |
| `IAM_INTERNAL_API_KEY` | `poc-internal-key` |
| `IAM_POC_PG_PORT` | `25432` |

网关叠加配置使用 `demo/poc.env`，须与 IAM 的内部密钥一致。

若 IAM 已在运行且该邮箱无密码，需带 `IAM_DEV_ADMIN_PASSWORD` 重启 IAM 后再执行脚本。
