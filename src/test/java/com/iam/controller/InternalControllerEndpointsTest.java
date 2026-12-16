package com.iam.controller;

import com.iam.common.BusinessException;
import com.iam.dto.AgentApiKeyIntrospectRequest;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.dto.UserExternalIdRequest;
import com.iam.dto.UserExternalIdResponse;
import com.iam.dto.UserResponse;
import com.iam.service.AgentApiKeyService;
import com.iam.service.UserAdminService;
import com.iam.service.UserExternalIdService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InternalControllerEndpointsTest {

	@Mock
	private AgentApiKeyService agentApiKeyService;
	@Mock
	private UserExternalIdService userExternalIdService;
	@Mock
	private UserAdminService userAdminService;
	@Mock
	private com.iam.service.InternalOrgQueryService internalOrgQueryService;

	@Test
	void agentKeyIntrospect_readsFromBodyOrBearerHeader() {
		InternalAgentKeyController controller = new InternalAgentKeyController(agentApiKeyService);
		TokenIntrospectResponse active = new TokenIntrospectResponse();
		active.setActive(true);
		when(agentApiKeyService.introspect("sk_live_123")).thenReturn(active);

		AgentApiKeyIntrospectRequest body = new AgentApiKeyIntrospectRequest();
		body.setApiKey("sk_live_123");
		assertThat(controller.introspect(new MockHttpServletRequest(), body).getData().isActive()).isTrue();

		MockHttpServletRequest headerReq = new MockHttpServletRequest();
		headerReq.addHeader("Authorization", "Bearer sk_live_123");
		assertThat(controller.introspect(headerReq, null).getData().isActive()).isTrue();

		assertThatThrownBy(() -> controller.introspect(new MockHttpServletRequest(), null))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("apiKey or Authorization Bearer is required");
	}

	@Test
	void internalUserController_delegatesAllThreeEndpoints() {
		InternalUserController controller = new InternalUserController(userExternalIdService, userAdminService,
				internalOrgQueryService);
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();

		UserResponse userResp = new UserResponse();
		userResp.setId(userId);
		when(userAdminService.getInternal(userId, tenantId, "desk")).thenReturn(userResp);
		assertThat(controller.getUser(userId, tenantId, "desk").getData().getId()).isEqualTo(userId);

		UserExternalIdResponse ext = new UserExternalIdResponse();
		ext.setExternalId("emp-1");
		when(userExternalIdService.listInternal(userId)).thenReturn(List.of(ext));
		assertThat(controller.listByUser(userId).getData()).hasSize(1);

		when(userExternalIdService.findInternal(tenantId, "desk", "emp-1")).thenReturn(ext);
		assertThat(controller.find(tenantId, "desk", "emp-1").getData().getExternalId()).isEqualTo("emp-1");
	}

	@Test
	void internalUserController_writeBack_passesClientIpToService() {
		InternalUserController controller = new InternalUserController(userExternalIdService, userAdminService,
				internalOrgQueryService);
		UUID userId = UUID.randomUUID();
		UserExternalIdRequest req = new UserExternalIdRequest();
		req.setTenantId(UUID.randomUUID());
		req.setSystem("notes");
		req.setExternalId("notes-100");
		UserExternalIdResponse resp = new UserExternalIdResponse();
		resp.setExternalId("notes-100");

		MockHttpServletRequest forwarded = new MockHttpServletRequest();
		forwarded.addHeader("X-Forwarded-For", "198.51.100.7, 10.0.0.1");
		forwarded.setRemoteAddr("10.0.0.1");
		when(userExternalIdService.upsertInternal(userId, req, "198.51.100.7")).thenReturn(resp);
		assertThat(controller.writeBack(userId, req, forwarded).getData().getExternalId()).isEqualTo("notes-100");

		MockHttpServletRequest direct = new MockHttpServletRequest();
		direct.setRemoteAddr("10.0.0.9");
		when(userExternalIdService.upsertInternal(userId, req, "10.0.0.9")).thenReturn(resp);
		assertThat(controller.writeBack(userId, req, direct).getData().getExternalId()).isEqualTo("notes-100");
	}
}
