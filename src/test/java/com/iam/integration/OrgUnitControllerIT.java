package com.iam.integration;

import com.iam.dto.OrgUnitCreateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrgUnitControllerIT extends AbstractIntegrationTest {

	@Test
	void createOrgUnitTree_andList() throws Exception {
		UUID tenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Org IT Tenant").getId());
		OrgUnitCreateRequest rootRequest = new OrgUnitCreateRequest();
		rootRequest.setCode("root");
		rootRequest.setName("Root Department");

		MvcResult rootResult = mockMvc.perform(post("/api/v1/tenants/{tenantId}/org-units", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(rootRequest)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.path").value("/root"))
				.andReturn();

		String rootId = objectMapper.readTree(rootResult.getResponse().getContentAsString())
				.path("data").path("id").asText();

		OrgUnitCreateRequest childRequest = new OrgUnitCreateRequest();
		childRequest.setCode("sales");
		childRequest.setName("Sales");
		childRequest.setParentId(UUID.fromString(rootId));

		mockMvc.perform(post("/api/v1/tenants/{tenantId}/org-units", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(childRequest)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.path").value("/root/sales"))
				.andExpect(jsonPath("$.data.depth").value(1));

		mockMvc.perform(get("/api/v1/tenants/{tenantId}/org-units", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data").isArray())
				.andExpect(jsonPath("$.data[0].code").value("root"))
				.andExpect(jsonPath("$.data[0].children[0].code").value("sales"));
	}
}
