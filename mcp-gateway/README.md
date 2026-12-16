# mcp-gateway

Sample MCP server. It accepts an IAM access token with `aud=mcp`, or an Agent API Key issued for that audience.

The only tool is `demo.ping`. It requires `agent.demo.read` and returns a fixed JSON object.

```http
POST /mcp
Authorization: Bearer <aud=mcp>
{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"demo.ping","arguments":{}}}
```

Default port `8092`.
