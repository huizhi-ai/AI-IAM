package com.iam.integration;

import com.iam.dto.PermissionCreateRequest;
import com.iam.mapper.PermissionMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PermissionControllerIT extends AbstractIntegrationTest {

	@Autowired
	private PermissionMapper permissionMapper;

	@Test
	void createAndListPermissions_asPlatformAdmin() throws Exception {
		String code = uniquePermissionCode();
		PermissionCreateRequest request = new PermissionCreateRequest();
		request.setCode(code);
		request.setName("Integration Permission");
		request.setKind("API");

		mockMvc.perform(post("/api/v1/permissions")
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.code").value(code));

		assertThat(permissionMapper.findByCode(code)).isNotNull();

		mockMvc.perform(get("/api/v1/permissions")
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[?(@.code == '" + code + "')]").exists());
	}

	@Test
	void createPermission_withoutPlatformAdmin_returnsForbidden() throws Exception {
		com.iam.domain.User tenantAdmin = runCommitted(() -> {
			com.iam.domain.Tenant tenant = seedTenant(uniqueCode("it-tenant"), "Denied Perm Tenant");
			return seedTenantAdmin(tenant.getId());
		});
		String token = jwtService.createAccessToken(
				tenantAdmin.getId(),
				java.util.List.of("tenant.admin"),
				null);
		PermissionCreateRequest request = new PermissionCreateRequest();
		request.setCode(uniquePermissionCode());
		request.setName("Denied Permission");
		request.setKind("API");

		mockMvc.perform(post("/api/v1/permissions")
						.header("Authorization", "Bearer " + token)
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(40300));
	}
}
