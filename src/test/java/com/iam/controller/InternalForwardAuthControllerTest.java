package com.iam.controller;

import com.iam.dto.TokenIntrospectResponse;
import com.iam.service.AgentApiKeyService;
import com.iam.service.AuthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InternalForwardAuthControllerTest {

	@Mock
	private AgentApiKeyService agentApiKeyService;
	@Mock
	private AuthService authService;

	@InjectMocks
	private InternalForwardAuthController controller;

	@Test
	void apiKey_injectsTenantHeadersForLiteLlm() {
		UUID tenantId = UUID.randomUUID();
		UUID userId = UUID.randomUUID();
		TokenIntrospectResponse data = new TokenIntrospectResponse();
		data.setActive(true);
		data.setTenantId(tenantId);
		data.setUserId(userId);
		data.setAud("ai");
		data.setScope(List.of("ai.chat"));
		when(agentApiKeyService.introspect("sk_live_abc")).thenReturn(data);
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer sk_live_abc");

		ResponseEntity<Void> response = controller.forwardAuth(request, "ai", null, null);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getHeaders().getFirst("X-Tenant-Id")).isEqualTo(tenantId.toString());
		assertThat(response.getHeaders().getFirst("x-litellm-customer-id")).isEqualTo(tenantId.toString());
		assertThat(response.getHeaders().getFirst("x-litellm-end-user-id")).isEqualTo(userId.toString());
		assertThat(response.getHeaders().getFirst("X-IAM-Aud")).isEqualTo("ai");
	}

	@Test
	void matchingRequiredScope_ok() {
		TokenIntrospectResponse data = new TokenIntrospectResponse();
		data.setActive(true);
		data.setAud("ai");
		data.setScope(List.of("ai.chat", "ai.workflow.invoke"));
		when(agentApiKeyService.introspect("sk_live_abc")).thenReturn(data);
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer sk_live_abc");

		assertThat(controller.forwardAuth(request, "ai", null, "ai.workflow.invoke").getStatusCode())
				.isEqualTo(HttpStatus.OK);
	}

	@Test
	void requiredScopeFromPermissions_ok() {
		TokenIntrospectResponse data = new TokenIntrospectResponse();
		data.setActive(true);
		data.setAud("ai");
		data.setPermissions(List.of("ai.workflow.invoke"));
		when(agentApiKeyService.introspect("sk_live_abc")).thenReturn(data);
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer sk_live_abc");

		assertThat(controller.forwardAuth(request, "ai", null, "ai.workflow.invoke").getStatusCode())
				.isEqualTo(HttpStatus.OK);
	}

	@Test
	void missingRequiredScope_forbidden() {
		TokenIntrospectResponse data = new TokenIntrospectResponse();
		data.setActive(true);
		data.setAud("ai");
		data.setScope(List.of("ai.chat"));
		when(agentApiKeyService.introspect("sk_live_abc")).thenReturn(data);
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer sk_live_abc");

		assertThat(controller.forwardAuth(request, "ai", null, "ai.workflow.invoke").getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void wrongAudience_forbidden() {
		TokenIntrospectResponse data = new TokenIntrospectResponse();
		data.setActive(true);
		data.setAud("ai");
		when(agentApiKeyService.introspect("sk_live_abc")).thenReturn(data);
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer sk_live_abc");

		assertThat(controller.forwardAuth(request, "mcp", null, null).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void wrongApp_forbidden() {
		TokenIntrospectResponse data = new TokenIntrospectResponse();
		data.setActive(true);
		data.setAud("desk");
		data.setApp("notes");
		when(authService.introspectToken("header.payload.sig")).thenReturn(data);
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer header.payload.sig");

		assertThat(controller.forwardAuth(request, "desk", "desk", null).getStatusCode())
				.isEqualTo(HttpStatus.FORBIDDEN);
	}

	@Test
	void jwt_usesAuthIntrospect() {
		TokenIntrospectResponse data = new TokenIntrospectResponse();
		data.setActive(true);
		data.setAud("mcp");
		data.setScope(List.of("agent.notes.read"));
		when(authService.introspectToken("header.payload.sig")).thenReturn(data);
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer header.payload.sig");

		ResponseEntity<Void> response = controller.forwardAuth(request, "mcp", null, null);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getHeaders().getFirst("X-IAM-Scope")).isEqualTo("agent.notes.read");
	}
}
