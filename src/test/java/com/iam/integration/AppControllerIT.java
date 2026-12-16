package com.iam.integration;

import com.iam.dto.AppCreateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AppControllerIT extends AbstractIntegrationTest {

	@Test
	void createAndListApps_inTenant() throws Exception {
		UUID tenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "App IT Tenant").getId());
		String appCode = "it-app-" + UUID.randomUUID().toString().substring(0, 8);
		AppCreateRequest request = new AppCreateRequest();
		request.setCode(appCode);
		request.setName("Integration App");

		mockMvc.perform(post("/api/v1/tenants/{tenantId}/apps", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.code").value(appCode));

		mockMvc.perform(get("/api/v1/tenants/{tenantId}/apps", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[?(@.code == '" + appCode + "')]").exists());
	}
}
