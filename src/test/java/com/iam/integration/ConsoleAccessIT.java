package com.iam.integration;

import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * B 方案：IAM 管理台只给平台超管和租户管理员。普通用户仍能调 /auth/me 等自助接口，
 * 但 GET /api/v1/tenants、/api/v1/users 返回 403。删除用户开关默认关闭 → 404。
 */
class ConsoleAccessIT extends AbstractIntegrationTest {

	@Test
	void plainUser_selfServiceWorks_butConsoleEndpointsAre403() throws Exception {
		Fixture f = runCommitted(this::seedPlainUserAndTenant);
		String token = jwtService.createAccessToken(f.user().getId(), List.of(), f.tenant().getId());

		mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.consoleAccess").value(false))
				.andExpect(jsonPath("$.data.platformAdmin").value(false))
				.andExpect(jsonPath("$.data.userHardDeleteEnabled").value(false));
		mockMvc.perform(get("/api/v1/tenants").header("Authorization", "Bearer " + token))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(40300));
		mockMvc.perform(get("/api/v1/users").param("tenantId", f.tenant().getId().toString())
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isForbidden());
		mockMvc.perform(get("/api/v1/users/" + f.user().getId()).header("Authorization", "Bearer " + token))
				.andExpect(status().isForbidden());
	}

	@Test
	void tenantAdmin_canListOwnTenantAndUsers() throws Exception {
		Tenant tenant = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Console Tenant"));
		User admin = runCommitted(() -> seedTenantAdmin(tenant.getId()));
		String token = jwtService.createAccessToken(admin.getId(), List.of("tenant.admin"), tenant.getId());

		mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.consoleAccess").value(true))
				.andExpect(jsonPath("$.data.userHardDeleteEnabled").value(false));
		mockMvc.perform(get("/api/v1/tenants").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.length()").value(1))
				.andExpect(jsonPath("$.data[0].id").value(tenant.getId().toString()));
		mockMvc.perform(get("/api/v1/users").param("tenantId", tenant.getId().toString())
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isOk());
		// 删除用户只给平台超管
		mockMvc.perform(delete("/api/v1/users/" + UUID.randomUUID()).param("confirmEmail", "x@example.com")
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isForbidden());
	}

	@Test
	void platformAdmin_hardDeleteFlagOff_returns404_andMeSaysDisabled() throws Exception {
		String token = runCommitted(this::platformAdminToken);
		Fixture f = runCommitted(this::seedPlainUserAndTenant);

		mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.consoleAccess").value(true))
				.andExpect(jsonPath("$.data.userHardDeleteEnabled").value(false));
		mockMvc.perform(delete("/api/v1/users/" + f.user().getId()).param("confirmEmail", f.user().getEmail())
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isNotFound());
		mockMvc.perform(get("/api/v1/users/" + f.user().getId()).header("Authorization", "Bearer " + token))
				.andExpect(status().isOk());
	}

	private Fixture seedPlainUserAndTenant() {
		Tenant tenant = seedTenant(uniqueCode("it-tenant"), "Plain Tenant");
		User user = seedActiveUser(uniqueEmail());
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenant.getId());
		membership.setUserId(user.getId());
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		tenantMembershipMapper.insert(membership);
		return new Fixture(tenant, user);
	}

	record Fixture(Tenant tenant, User user) {
	}
}
