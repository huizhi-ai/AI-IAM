-- MCP Gateway 工具审计扩展：记录发起工具调用的 Agent 上下文与 jti 索引
ALTER TABLE mcp_gateway.tool_calls
    ADD COLUMN IF NOT EXISTS agent_id        UUID,
    ADD COLUMN IF NOT EXISTS agent_code      VARCHAR(64),
    ADD COLUMN IF NOT EXISTS delegation_mode VARCHAR(32);

CREATE INDEX IF NOT EXISTS idx_tool_calls_jti
    ON mcp_gateway.tool_calls (jti);
