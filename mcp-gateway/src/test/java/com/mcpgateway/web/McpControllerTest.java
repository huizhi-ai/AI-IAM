package com.mcpgateway.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mcpgateway.audit.ToolAuditService;
import com.mcpgateway.security.IamAuthInterceptor;
import com.mcpgateway.security.IamPrincipal;
import com.mcpgateway.tools.McpTool;
import com.mcpgateway.tools.ToolRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class McpControllerTest {

	private static McpTool stubTool(String name, String requiredScope) {
		return new McpTool() {
			@Override
			public String name() {
				return name;
			}

			@Override
			public String description() {
				return name;
			}

			@Override
			public String requiredScope() {
				return requiredScope;
			}

			@Override
			public com.fasterxml.jackson.databind.JsonNode call(IamPrincipal principal,
					com.fasterxml.jackson.databind.JsonNode arguments) {
				return new ObjectMapper().createObjectNode();
			}
		};
	}

	@Test
	void toolsList_returnsRegisteredTools() throws Exception {
		McpTool tool = new McpTool() {
			@Override
			public String name() {
				return "notes.dashboard.overview";
			}

			@Override
			public String description() {
				return "overview";
			}

			@Override
			public String requiredScope() {
				return "agent.notes.read";
			}

			@Override
			public com.fasterxml.jackson.databind.JsonNode call(IamPrincipal principal,
					com.fasterxml.jackson.databind.JsonNode arguments) {
				return new ObjectMapper().createObjectNode();
			}
		};
		McpController controller = new McpController(new ToolRegistry(List.of(tool)), mock(ToolAuditService.class),
				new ObjectMapper());
		MockHttpServletRequest http = new MockHttpServletRequest();
		http.setAttribute(IamAuthInterceptor.PRINCIPAL_ATTR,
				new IamPrincipal(UUID.randomUUID(), null, "mcp", List.of("agent.notes.read"), "j"));
		Map<String, Object> response = controller.handle(new ObjectMapper().readTree(
				"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"), http);
		String result = response.get("result").toString();
		assertThat(result).contains("notes.dashboard.overview");
		assertThat(result).contains("inputSchema");
		assertThat(result).contains("\"type\":\"object\"");
		assertThat(result).doesNotContain("$schema");
	}

	@Test
	void toolsCall_rejectsMissingScope() throws Exception {
		McpTool tool = new McpTool() {
			@Override
			public String name() {
				return "desk.propose";
			}

			@Override
			public String description() {
				return "propose";
			}

			@Override
			public String requiredScope() {
				return "agent.desk.propose";
			}

			@Override
			public com.fasterxml.jackson.databind.JsonNode call(IamPrincipal principal,
					com.fasterxml.jackson.databind.JsonNode arguments) {
				throw new IllegalStateException("should not run");
			}
		};
		McpController controller = new McpController(new ToolRegistry(List.of(tool)), mock(ToolAuditService.class),
				new ObjectMapper());
		MockHttpServletRequest http = new MockHttpServletRequest();
		http.setAttribute(IamAuthInterceptor.PRINCIPAL_ATTR,
				new IamPrincipal(UUID.randomUUID(), null, "mcp", List.of("agent.notes.read"), "j"));
		Map<String, Object> response = controller.handle(new ObjectMapper().readTree(
				"{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"desk.propose\",\"arguments\":{}}}"),
				http);
		assertThat(response.get("error").toString()).contains("agent.desk.propose");
	}

	@Test
	void toolsList_filtersOutToolsWhoseRequiredScopeCallerLacks() throws Exception {
		McpController controller = new McpController(
				new ToolRegistry(List.of(
						stubTool("notes.dashboard.overview", "agent.notes.read"),
						stubTool("desk.propose", "agent.desk.propose"))),
				mock(ToolAuditService.class),
				new ObjectMapper());
		MockHttpServletRequest http = new MockHttpServletRequest();
		http.setAttribute(IamAuthInterceptor.PRINCIPAL_ATTR,
				new IamPrincipal(UUID.randomUUID(), null, "mcp", List.of("agent.notes.read"), "j"));
		Map<String, Object> response = controller.handle(new ObjectMapper().readTree(
				"{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"), http);
		String result = response.get("result").toString();
		assertThat(result).contains("notes.dashboard.overview");
		assertThat(result).doesNotContain("desk.propose");
	}

	@Test
	void streamableHttp_notificationsAndSseSessionsWork() throws Exception {
		McpSseSessionRegistry registry = new McpSseSessionRegistry();
		try {
			McpController controller = new McpController(
					new ToolRegistry(List.of(stubTool("notes.dashboard.overview", "agent.notes.read"))),
					mock(ToolAuditService.class),
					new ObjectMapper(),
					registry);
			UUID userId = UUID.randomUUID();
			MockHttpServletRequest http = new MockHttpServletRequest();
			http.setAttribute(IamAuthInterceptor.PRINCIPAL_ATTR,
					new IamPrincipal(userId, UUID.randomUUID(), "mcp", List.of("agent.notes.read"), "j"));

			ResponseEntity<?> notif = controller.handleHttp(
					new ObjectMapper().readTree("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}"),
					null,
					null,
					http);
			assertThat(notif.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);

			ResponseEntity<?> streamResp = controller.streamableSse(http);
			String streamSessionId = streamResp.getHeaders().getFirst("Mcp-Session-Id");
			assertThat(streamSessionId).isNotBlank();
			assertThat(registry.activeCount()).isEqualTo(1);

			assertThat(controller.sse(http)).isNotNull();
			assertThat(registry.activeCount()).isEqualTo(2);

			ResponseEntity<?> asyncPost = controller.handleHttp(
					new ObjectMapper().readTree("{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"ping\"}"),
					streamSessionId,
					null,
					http);
			assertThat(asyncPost.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);

			ResponseEntity<?> headerPost = controller.handleHttp(
					new ObjectMapper().readTree("{\"jsonrpc\":\"2.0\",\"id\":5,\"method\":\"ping\"}"),
					null,
					streamSessionId,
					http);
			assertThat(headerPost.getStatusCode()).isEqualTo(HttpStatus.OK);
			assertThat(headerPost.getHeaders().getFirst("Mcp-Session-Id")).isEqualTo(streamSessionId);
			assertThat(headerPost.getBody()).isInstanceOf(Map.class);

			ResponseEntity<?> unknownSession = controller.handleHttp(
					new ObjectMapper().readTree("{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"ping\"}"),
					"missing-session",
					null,
					http);
			assertThat(unknownSession.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		}
		finally {
			registry.shutdown();
		}
	}

	@Test
	void expiredOrWrongOwnerSession_doesNotExecuteToolsCall() throws Exception {
		McpSseSessionRegistry registry = new McpSseSessionRegistry(10, 2);
		try {
			McpTool spyTool = org.mockito.Mockito.spy(stubTool("desk.propose", "agent.desk.propose"));
			McpController controller = new McpController(
					new ToolRegistry(List.of(spyTool)),
					mock(ToolAuditService.class),
					new ObjectMapper(),
					registry);
			UUID tenantId = UUID.randomUUID();
			UUID ownerA = UUID.randomUUID();
			UUID callerB = UUID.randomUUID();

			var regA = registry.open(null, tenantId, ownerA);
			var regA2 = registry.open(null, tenantId, ownerA);
			assertThat(regA.sessionId()).isNotBlank();
			assertThat(regA2.sessionId()).isNotBlank();

			// 第 3 条同主体并发会话超出单主体上限（429）
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> registry.open(null, tenantId, ownerA))
					.isInstanceOf(com.mcpgateway.common.BusinessException.class)
					.satisfies(ex -> assertThat(((com.mcpgateway.common.BusinessException) ex).getCode())
							.isEqualTo(com.mcpgateway.common.ErrorCodes.TOO_MANY_REQUESTS));

			MockHttpServletRequest callerBReq = new MockHttpServletRequest();
			callerBReq.setAttribute(IamAuthInterceptor.PRINCIPAL_ATTR,
					new IamPrincipal(callerB, tenantId, "mcp", List.of("agent.desk.propose"), "j"));

			ResponseEntity<?> hijackAttempt = controller.handleHttp(
					new ObjectMapper().readTree(
							"{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"tools/call\",\"params\":{\"name\":\"desk.propose\",\"arguments\":{}}}"),
					regA.sessionId(),
					null,
					callerBReq);
			assertThat(hijackAttempt.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

			ResponseEntity<?> expiredHeaderAttempt = controller.handleHttp(
					new ObjectMapper().readTree(
							"{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"tools/call\",\"params\":{\"name\":\"desk.propose\",\"arguments\":{}}}"),
					null,
					"expired-header-session",
					callerBReq);
			assertThat(expiredHeaderAttempt.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);

			org.mockito.Mockito.verify(spyTool, org.mockito.Mockito.never()).call(org.mockito.Mockito.any(), org.mockito.Mockito.any());
		}
		finally {
			registry.shutdown();
		}
	}
}
