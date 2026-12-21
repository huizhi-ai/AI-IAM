package com.iam.controller;

import com.iam.dto.TokenIntrospectResponse;
import com.iam.service.AgentApiKeyService;
import com.iam.service.AuthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CredentialSelfControllerTest {

	@Mock
	private AgentApiKeyService agentApiKeyService;
	@Mock
	private AuthService authService;

	@InjectMocks
	private CredentialSelfController controller;

	@Test
	void credential_returnsScopesForAgentKey() {
		TokenIntrospectResponse data = new TokenIntrospectResponse();
		data.setActive(true);
		data.setAud("mcp");
		data.setScope(List.of("agent.demo.read"));
		data.setTenantId(UUID.randomUUID());
		data.setAgentCode("notes-bot");
		when(agentApiKeyService.introspect("sk_live_abc")).thenReturn(data);

		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer sk_live_abc");

		var body = controller.credential(request).getData();
		assertThat(body.isActive()).isTrue();
		assertThat(body.getAudience()).isEqualTo("mcp");
		assertThat(body.getScopes()).containsExactly("agent.demo.read");
		assertThat(body.getAgentCode()).isEqualTo("notes-bot");
		verify(authService, never()).introspectToken("sk_live_abc");
	}

	@Test
	void credential_hidesPortalToken() {
		TokenIntrospectResponse data = new TokenIntrospectResponse();
		data.setActive(true);
		data.setAud("portal");
		data.setScope(List.of("desk.room.read"));
		when(authService.introspectToken("portal.jwt")).thenReturn(data);

		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer portal.jwt");

		assertThat(controller.credential(request).getData().isActive()).isFalse();
	}

	@Test
	void credential_requiresBearer() {
		assertThatThrownBy(() -> controller.credential(new MockHttpServletRequest()))
				.hasMessageContaining("Missing access token");
	}
}
