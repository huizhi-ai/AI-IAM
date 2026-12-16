package com.mcpgateway.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mcpgateway.security.IamPrincipal;
import org.springframework.stereotype.Component;

/** Example MCP tool. It returns a fixed payload and does not call another service. */
@Component
public class DemoTools {

	public static final String SCOPE = "agent.demo.read";

	@Component
	public static class Ping implements McpTool {

		private final ObjectMapper objectMapper;

		public Ping(ObjectMapper objectMapper) {
			this.objectMapper = objectMapper;
		}

		@Override
		public String name() {
			return "demo.ping";
		}

		@Override
		public String description() {
			return "Example tool that returns a fixed JSON payload.";
		}

		@Override
		public String requiredScope() {
			return SCOPE;
		}

		@Override
		public JsonNode call(IamPrincipal principal, JsonNode arguments) {
			ObjectNode body = objectMapper.createObjectNode();
			body.put("ok", true);
			body.put("tool", name());
			if (principal.tenantId() != null) {
				body.put("tenantId", principal.tenantId().toString());
			}
			return body;
		}
	}
}
