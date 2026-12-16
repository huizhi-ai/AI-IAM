package com.mcpgateway.backend;

import com.mcpgateway.common.BusinessException;
import com.mcpgateway.config.McpProperties;
import com.mcpgateway.security.IamPrincipal;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExternalIdClientTest {

	@Test
	void require_rejectsMissingSubject() {
		McpProperties properties = new McpProperties();
		properties.getIam().setExternalIdsUrl("http://localhost/users/{userId}/external-ids");
		ExternalIdClient client = new ExternalIdClient(properties);
		IamPrincipal principal = new IamPrincipal(null, UUID.randomUUID(), "mcp", List.of("agent.notes.read"), "j");

		assertThatThrownBy(() -> client.require(principal, "notes"))
				.isInstanceOf(BusinessException.class)
				.hasMessage("Acting user is required");
	}

	@Test
	void require_rejectsUnmappedUser() {
		McpProperties properties = new McpProperties();
		properties.getIam().setExternalIdsUrl("");
		ExternalIdClient client = new ExternalIdClient(properties);
		IamPrincipal principal = new IamPrincipal(UUID.randomUUID(), UUID.randomUUID(), "mcp",
				List.of("agent.notes.read"), "j");

		assertThatThrownBy(() -> client.require(principal, "notes"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("External id not found");
	}
}
