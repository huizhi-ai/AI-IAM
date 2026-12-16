# 身份与网关

人登录拿到 `aud=portal` 的 access token。要进模型或 MCP 时，用 token exchange 换成 `aud=ai` 或 `aud=mcp`。机器没有浏览器，用租户上的 Agent API Key（`sk_live_...`），签发时就选定 audience。

网关只做一件事：校验这张票，再按 scope 放行。示例 MCP 工具是 `demo.ping`，需要 `agent.demo.read`，返回一段固定 JSON。

权限码、菜单和角色由每个部署自己建。Flyway 只建表，并写入上面这几个网关 scope。
