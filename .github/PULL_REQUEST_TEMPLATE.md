## Summary
Describe the motivation and behavior change.

## Component(s)
- [ ] Backend IAM (`src/`)
- [ ] Admin Console (`web/`)
- [ ] MCP Gateway (`mcp-gateway/`)
- [ ] APISIX / LiteLLM Gateway / Docker (`gateway/`, `docker/`)
- [ ] Documentation / Configuration

## Checklist
- [ ] `./mvnw -B test` passes (`849+` unit tests)
- [ ] `cd mcp-gateway && ./mvnw -B test` passes
- [ ] `cd web && npm test && npm run build` passes
- [ ] No real credentials, secrets, or `.env` files committed
- [ ] Updated docs / `.env.example` / `CHANGELOG.md` if configuration or behavior changed
