package com.iam.integration;

import com.iam.domain.Tenant;
import com.iam.domain.User;
import com.iam.dto.RoleCreateRequest;
import com.iam.security.PlatformAdminAuthorization;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RoleControllerIT extends AbstractIntegrationTest {

	@Test
	void createAndListRoles_inTenant() throws Exception {
		UUID tenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Role IT Tenant").getId());
		String roleCode = "it-role-" + UUID.randomUUID().toString().substring(0, 8);
		RoleCreateRequest request = new RoleCreateRequest();
		request.setCode(roleCode);
		request.setName("Integration Role");

		mockMvc.perform(post("/api/v1/tenants/{tenantId}/roles", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.code").value(roleCode));

		mockMvc.perform(get("/api/v1/tenants/{tenantId}/roles", tenantId)
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data[?(@.code == '" + roleCode + "')]").exists());
	}

	@Test
	void createPlatformAdminRole_asTenantAdmin_returnsForbidden() throws Exception {
		User tenantAdmin = runCommitted(() -> {
			Tenant tenant = seedTenant(uniqueCode("it-tenant"), "Spoof Role Tenant");
			return seedTenantAdmin(tenant.getId());
		});
		UUID tenantId = tenantMembershipMapper.findByUserId(tenantAdmin.getId()).get(0).getTenantId();
		String token = jwtService.createAccessToken(
				tenantAdmin.getId(),
				List.of(PlatformAdminAuthorization.ROLE_TENANT_ADMIN),
				tenantId);
		RoleCreateRequest request = new RoleCreateRequest();
		request.setCode(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		request.setName("Platform Admin");

		mockMvc.perform(post("/api/v1/tenants/{tenantId}/roles", tenantId)
						.header("Authorization", "Bearer " + token)
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(request)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(40300));
	}

	@Test
	void listRoles_withoutToken_returnsUnauthorized() throws Exception {
		UUID tenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Denied Roles Tenant").getId());

		mockMvc.perform(get("/api/v1/tenants/{tenantId}/roles", tenantId))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(40100));
	}
}
