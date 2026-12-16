package com.iam.integration;

import com.iam.domain.App;
import com.iam.mapper.AppMapper;
import com.iam.security.PlatformAdminAuthorization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 跨租户开通与自助账号：平台管理员把已有用户（含自己）加入业务租户并开通应用，
 * 再经 /auth/my-access 看到可进入的应用上下文；非平台管理员调全量 apps 接口应被拒。
 */
class CrossTenantAccessIT extends AbstractIntegrationTest {

	@Autowired
	private AppMapper appMapper;

	@Test
	void platformAdmin_canSeeAllApps_andAssignAcrossTenants() throws Exception {
		String bizCode = uniqueCode("it-biz");
		UUID businessTenantId = runCommitted(() -> seedTenant(bizCode, "Business Tenant").getId());
		UUID appId = runCommitted(() -> seedApp(businessTenantId, "desk", "示例应用").getId());

		// 平台管理员能看到跨租户应用，并带 tenantCode
		mockMvc.perform(get("/api/v1/apps")
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[?(@.code == 'desk' && @.tenantCode == '" + bizCode + "')]").exists());

		// 把平台管理员自己加入业务租户并开通 desk
		UUID platformAdminId = ensureItPlatformAdmin().getId();
		mockMvc.perform(post("/api/v1/users/{id}/apps", platformAdminId)
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"tenantId\":\"" + businessTenantId + "\",\"appCode\":\"desk\"}"))
				.andExpect(status().isOk());

		// my-access 应出现该业务租户与 desk
		mockMvc.perform(get("/api/v1/auth/my-access")
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data[?(@.tenantCode == '" + bizCode + "')]").exists())
				.andExpect(jsonPath("$.data..apps[?(@.code == 'desk')]").exists());
	}

	@Test
	void tenantAdmin_cannotListAllApps() throws Exception {
		UUID tenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Tenant").getId());
		runCommitted(() -> seedTenantAdmin(tenantId));
		String token = jwtService.createAccessToken(
				seedActiveUser(uniqueEmail()).getId(),
				java.util.List.of(PlatformAdminAuthorization.ROLE_TENANT_ADMIN),
				tenantId);

		mockMvc.perform(get("/api/v1/apps")
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isForbidden());
	}

	@Test
	void updateMe_changesDisplayName() throws Exception {
		UUID platformAdminId = ensureItPlatformAdmin().getId();
		String token = jwtService.createAccessToken(
				platformAdminId,
				java.util.List.of(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN),
				null);

		mockMvc.perform(put("/api/v1/auth/me")
						.header("Authorization", "Bearer " + token)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"displayName\":\"New Name\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.displayName").value("New Name"));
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
