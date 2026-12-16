package com.iam.integration;

import com.iam.domain.App;
import com.iam.dto.ClientCreateRequest;
import com.iam.mapper.AppMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ClientControllerIT extends AbstractIntegrationTest {

	@Autowired
	private AppMapper appMapper;

	@Test
	void createAndListClients_inTenant() throws Exception {
		UUID tenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Client IT Tenant").getId());
		UUID appId = runCommitted(() -> seedApp(tenantId, "desk", "Desk").getId());
		String clientId = "it-client-" + UUID.randomUUID().toString().substring(0, 8);
		ClientCreateRequest request = new ClientCreateRequest();
		request.setAppId(appId);
		request.setClientId(clientId);
		request.setClientType("PUBLIC");
		request.setName("Integration Client");
		request.setGrantTypes("authorization_code");

		mockMvc.perform(post("/api/v1/tenants/{tenantId}/clients", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.clientId").value(clientId))
				.andExpect(jsonPath("$.data.appId").value(appId.toString()))
				.andExpect(jsonPath("$.data.appCode").value("desk"));

		mockMvc.perform(get("/api/v1/tenants/{tenantId}/clients", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[?(@.clientId == '" + clientId + "')]").exists());
	}

	private App seedApp(UUID tenantId, String code, String name) {
		App app = new App();
		app.setId(UUID.randomUUID());
		app.setTenantId(tenantId);
		app.setCode(code);
		app.setName(name);
		app.setSortOrder(0);
		app.setEnabled(true);
		appMapper.insert(app);
		return app;
	}
}
