-- MCP Gateway tool audit.
CREATE SCHEMA IF NOT EXISTS mcp_gateway;

CREATE TABLE mcp_gateway.tool_calls (
    id              BIGSERIAL PRIMARY KEY,
    tenant_id       UUID,
    user_id         UUID,
    tool_name       VARCHAR(128) NOT NULL,
    arguments_json  TEXT,
    success         BOOLEAN      NOT NULL DEFAULT TRUE,
    error_message   VARCHAR(512),
    jti             VARCHAR(64),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_tool_calls_tenant_created ON mcp_gateway.tool_calls (tenant_id, created_at);
COMMENT ON TABLE mcp_gateway.tool_calls IS 'MCP tool audit';
