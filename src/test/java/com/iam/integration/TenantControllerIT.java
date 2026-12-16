package com.iam.integration;

import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.User;
import com.iam.domain.UserRole;
import com.iam.dto.TenantCreateRequest;
import com.iam.dto.TenantUpdateRequest;
import com.iam.mapper.TenantMapper;
import com.iam.security.PlatformAdminAuthorization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TenantControllerIT extends AbstractIntegrationTest {

	@Autowired
	private TenantMapper tenantMapper;

	@Test
	void createTenant_asPlatformAdmin() throws Exception {
		String code = uniqueCode("it-tenant");
		TenantCreateRequest request = new TenantCreateRequest();
		request.setCode(code);
		request.setName("Integration Tenant");

		mockMvc.perform(post("/api/v1/tenants")
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.code").value(code));

		assertThat(tenantMapper.findByCode(code)).isNotNull();
		assertThat(tenantMapper.findByCode(code).getName()).isEqualTo("Integration Tenant");
	}

	@Test
	void listTenants_withoutToken_returnsUnauthorized() throws Exception {
		mockMvc.perform(get("/api/v1/tenants"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(40100));
	}

	@Test
	void createTenant_withoutPlatformAdmin_returnsForbidden() throws Exception {
		User tenantAdmin = runCommitted(() -> {
			Tenant tenant = seedTenant(uniqueCode("it-tenant"), "Denied Caller Tenant");
			return seedTenantAdmin(tenant.getId());
		});
		String token = jwtService.createAccessToken(
				tenantAdmin.getId(),
				List.of("tenant.admin"),
				null);
		TenantCreateRequest request = new TenantCreateRequest();
		request.setCode(uniqueCode("it-denied"));
		request.setName("Denied");

		mockMvc.perform(post("/api/v1/tenants")
						.header("Authorization", "Bearer " + token)
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(40300));
	}

	@Test
	void listAndGetTenant_asPlatformAdmin() throws Exception {
		String code = uniqueCode("it-tenant");
		TenantCreateRequest create = new TenantCreateRequest();
		create.setCode(code);
		create.setName("List Get Tenant");

		MvcResult createResult = mockMvc.perform(post("/api/v1/tenants")
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(create)))
				.andExpect(status().isOk())
				.andReturn();

		String tenantId = objectMapper.readTree(createResult.getResponse().getContentAsString())
				.path("data").path("id").asText();

		mockMvc.perform(get("/api/v1/tenants")
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[?(@.code == '" + code + "')]").exists());

		mockMvc.perform(get("/api/v1/tenants/{id}", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.code").value(code));
	}

	@Test
	void updateTenant_asPlatformAdmin() throws Exception {
		String code = uniqueCode("it-tenant");
		UUID tenantId = runCommitted(() -> seedTenant(code, "Original Name").getId());
		TenantUpdateRequest update = new TenantUpdateRequest();
		update.setName("Updated Name");

		mockMvc.perform(put("/api/v1/tenants/{id}", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(update)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.name").value("Updated Name"));

		assertThat(tenantMapper.findById(tenantId).getName()).isEqualTo("Updated Name");
	}

	@Test
	void createTenant_spoofedPlatformAdminJwt_returnsForbidden() throws Exception {
		User tenantAdmin = runCommitted(() -> {
			Tenant tenant = seedTenant(uniqueCode("it-tenant"), "Spoof Admin Tenant");
			User user = seedTenantAdmin(tenant.getId());
			Role spoof = new Role();
			spoof.setId(UUID.randomUUID());
			spoof.setTenantId(tenant.getId());
			spoof.setCode(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
			spoof.setName("Spoofed Platform Admin");
			spoof.setDataScope("TENANT");
			roleMapper.insert(spoof);
			UserRole userRole = new UserRole();
			userRole.setTenantId(tenant.getId());
			userRole.setUserId(user.getId());
			userRole.setRoleId(spoof.getId());
			userRoleMapper.insert(userRole);
			return user;
		});
		String token = jwtService.createAccessToken(
				tenantAdmin.getId(),
				List.of(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN),
				null);

		TenantCreateRequest request = new TenantCreateRequest();
		request.setCode(uniqueCode("it-denied"));
		request.setName("Denied Spoof");

		mockMvc.perform(post("/api/v1/tenants")
						.header("Authorization", "Bearer " + token)
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(40300));
	}
}
