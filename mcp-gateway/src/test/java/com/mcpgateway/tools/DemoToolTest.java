package com.mcpgateway.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mcpgateway.security.IamPrincipal;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class DemoToolTest {

	@Test
	void ping_returnsFixedPayload() {
		UUID tenantId = UUID.randomUUID();
		IamPrincipal principal = new IamPrincipal(UUID.randomUUID(), tenantId, "mcp",
				List.of(DemoTools.SCOPE), "jti");
		DemoTools.Ping tool = new DemoTools.Ping(new ObjectMapper());

		var result = tool.call(principal, new ObjectMapper().createObjectNode());

		assertThat(result.path("ok").asBoolean()).isTrue();
		assertThat(result.path("tool").asText()).isEqualTo("demo.ping");
		assertThat(result.path("tenantId").asText()).isEqualTo(tenantId.toString());
	}
}
