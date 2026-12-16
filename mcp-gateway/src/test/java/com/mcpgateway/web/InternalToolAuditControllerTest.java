package com.mcpgateway.web;

import com.mcpgateway.audit.ToolCallEvent;
import com.mcpgateway.audit.ToolCallEventMapper;
import com.mcpgateway.common.GlobalExceptionHandler;
import com.mcpgateway.config.McpProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class InternalToolAuditControllerTest {

	@Test
	void listToolCalls_requiresValidKeyAndReturnsBoundedPagedData() throws Exception {
		ToolCallEventMapper mapper = mock(ToolCallEventMapper.class);
		McpProperties props = new McpProperties();
		props.getIam().setInternalApiKey("mcp-audit-internal-secret");

		UUID tenantId = UUID.randomUUID();
		ToolCallEvent row = new ToolCallEvent();
		row.setId(42L);
		row.setTenantId(tenantId);
		row.setToolName("notes.dashboard.overview");
		row.setAgentCode("notes-assistant");
		row.setSuccess(true);

		when(mapper.findRecent(tenantId, "notes.dashboard.overview", null, true, 200, 0))
				.thenReturn(List.of(row));
		when(mapper.countRecent(tenantId, "notes.dashboard.overview", null, true))
				.thenReturn(1L);

		InternalToolAuditController controller = new InternalToolAuditController(mapper, props);
		MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
				.setControllerAdvice(new GlobalExceptionHandler())
				.build();

		mvc.perform(get("/api/v1/internal/tool-calls")
						.header("X-Internal-Api-Key", "wrong"))
				.andExpect(status().isForbidden());

		mvc.perform(get("/api/v1/internal/tool-calls")
						.header("X-Internal-Api-Key", "mcp-audit-internal-secret")
						.param("tenantId", tenantId.toString())
						.param("toolName", "notes.dashboard.overview")
						.param("success", "true")
						.param("limit", "500"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.total").value(1))
				.andExpect(jsonPath("$.data[0].toolName").value("notes.dashboard.overview"))
				.andExpect(jsonPath("$.data[0].agentCode").value("notes-assistant"));

		verify(mapper).findRecent(tenantId, "notes.dashboard.overview", null, true, 200, 0);
	}
}
