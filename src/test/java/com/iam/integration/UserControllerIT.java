package com.iam.integration;

import com.iam.dto.UserCreateRequest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserControllerIT extends AbstractIntegrationTest {

	@Test
	void createAndGetUser_inTenant() throws Exception {
		UUID tenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "User IT Tenant").getId());
		String email = uniqueEmail();
		UserCreateRequest request = new UserCreateRequest();
		request.setTenantId(tenantId);
		request.setEmail(email);
		request.setDisplayName("Integration User");

		MvcResult createResult = mockMvc.perform(post("/api/v1/users")
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.email").value(email))
				.andReturn();

		String userId = objectMapper.readTree(createResult.getResponse().getContentAsString())
				.path("data").path("id").asText();

		mockMvc.perform(get("/api/v1/users/" + userId)
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.email").value(email))
				.andExpect(jsonPath("$.data.displayName").value("Integration User"));
	}

	@Test
	void listUsers_byTenant() throws Exception {
		UUID tenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "List Users Tenant").getId());
		String email = uniqueEmail();
		UserCreateRequest request = new UserCreateRequest();
		request.setTenantId(tenantId);
		request.setEmail(email);
		request.setDisplayName("Listed User");

		mockMvc.perform(post("/api/v1/users")
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isOk());

		mockMvc.perform(get("/api/v1/users")
						.param("tenantId", tenantId.toString())
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.items[?(@.email == '" + email + "')]").exists());
	}

	@Test
	void createUser_withoutToken_returnsUnauthorized() throws Exception {
		UserCreateRequest request = new UserCreateRequest();
		request.setEmail(uniqueEmail());
		request.setDisplayName("Denied User");

		mockMvc.perform(post("/api/v1/users")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(40100));
	}
}
