package com.iam.integration;

import com.iam.common.ErrorCodes;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserRole;
import com.iam.domain.UserTypes;
import com.iam.security.PlatformAdminAuthorization;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** V21 user_type 列、平台超管人数查询与超管 / 系统账号保护在真实 PostgreSQL 上的端到端验证。 */
class PrivilegedAccountGuardIT extends AbstractIntegrationTest {

	@AfterEach
	void cleanupPlatformRows() {
		// 基类清理只管 it-% 租户；这里先清掉本测试在 platform 租户上给 it-% 用户加的成员身份和角色
		jdbcTemplate.update("""
				DELETE FROM user_roles
				WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'it-%@example.com')
				""");
		jdbcTemplate.update("""
				DELETE FROM tenant_memberships
				WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'it-%@example.com')
				""");
	}

	private Tenant platform() {
		return tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
	}

	private User seedPlatformAdmin(String userType) {
		return runCommitted(() -> {
			ensureItPlatformAdmin();
			Tenant platform = platform();
			Role role = roleMapper.findByTenantIdAndCode(platform.getId(), PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
			User user = new User();
			user.setId(UUID.randomUUID());
			user.setEmail(uniqueEmail());
			user.setUsername("it-" + user.getId());
			user.setDisplayName("IT Second Admin");
			user.setStatus("ACTIVE");
			user.setUserType(userType);
			userMapper.insert(user);
			TenantMembership membership = new TenantMembership();
			membership.setTenantId(platform.getId());
			membership.setUserId(user.getId());
			membership.setIsPrimary(true);
			membership.setStatus("ACTIVE");
			tenantMembershipMapper.insert(membership);
			UserRole userRole = new UserRole();
			userRole.setTenantId(platform.getId());
			userRole.setUserId(user.getId());
			userRole.setRoleId(role.getId());
			userRoleMapper.insert(userRole);
			return user;
		});
	}

	private long countActiveAdminsExcluding(UUID userId) {
		return userRoleMapper.countActivePlatformAdminsExcluding(PlatformAdminAuthorization.PLATFORM_TENANT_CODE,
				PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN, userId);
	}

	@Test
	void userType_defaultsToHuman_andRoundTripsSystem() {
		User human = runCommitted(() -> seedActiveUser(uniqueEmail()));
		User system = seedPlatformAdmin(UserTypes.SYSTEM);

		assertThat(userMapper.findById(human.getId()).getUserType()).isEqualTo(UserTypes.HUMAN);
		assertThat(userMapper.findById(system.getId()).getUserType()).isEqualTo(UserTypes.SYSTEM);
		Integer invalid = jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM pg_constraint WHERE conname = 'chk_users_user_type'", Integer.class);
		assertThat(invalid).isEqualTo(1);
	}

	@Test
	void countActivePlatformAdmins_excludesTargetAndDisabledUsers() {
		User second = seedPlatformAdmin(UserTypes.HUMAN);
		long all = countActiveAdminsExcluding(null);

		assertThat(countActiveAdminsExcluding(second.getId())).isEqualTo(all - 1);
		runCommitted(() -> {
			userMapper.updateStatus(second.getId(), "DISABLED");
		});
		assertThat(countActiveAdminsExcluding(null)).isEqualTo(all - 1);
	}

	@Test
	void platformAdminCannotRemoveOwnPlatformAdmin() throws Exception {
		User self = runCommitted(this::ensureItPlatformAdmin);
		UUID platformId = platform().getId();

		mockMvc.perform(delete("/api/v1/users/" + self.getId() + "/roles")
						.header("Authorization", "Bearer " + platformAdminToken())
						.param("tenantId", platformId.toString())
						.param("roleCode", PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value(ErrorCodes.SELF_PROTECTION));
		assertThat(userRoleMapper.findByUserId(self.getId())).isNotEmpty();
	}

	@Test
	void platformAdminCanRemoveAnotherAdmin_whenOthersRemain() throws Exception {
		User second = seedPlatformAdmin(UserTypes.HUMAN);
		UUID platformId = platform().getId();

		mockMvc.perform(delete("/api/v1/users/" + second.getId() + "/roles")
						.header("Authorization", "Bearer " + platformAdminToken())
						.param("tenantId", platformId.toString())
						.param("roleCode", PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.userType").value("HUMAN"));
		assertThat(userRoleMapper.findByUserId(second.getId())).isEmpty();
	}

	@Test
	void systemAccountCannotBeDisabledOrLosePlatformAdmin() throws Exception {
		User system = seedPlatformAdmin(UserTypes.SYSTEM);
		UUID platformId = platform().getId();

		mockMvc.perform(get("/api/v1/users/" + system.getId())
						.header("Authorization", "Bearer " + platformAdminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.userType").value("SYSTEM"));

		mockMvc.perform(patch("/api/v1/users/" + system.getId() + "/status")
						.header("Authorization", "Bearer " + platformAdminToken())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"status\":\"DISABLED\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED));

		mockMvc.perform(delete("/api/v1/users/" + system.getId() + "/roles")
						.header("Authorization", "Bearer " + platformAdminToken())
						.param("tenantId", platformId.toString())
						.param("roleCode", PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED));

		assertThat(userMapper.findById(system.getId()).getStatus()).isEqualTo("ACTIVE");
		assertThat(userRoleMapper.findByUserId(system.getId())).hasSize(1);
	}

	@Test
	void tenantAdminCannotDisablePlatformAdminInSameTenant() throws Exception {
		User second = seedPlatformAdmin(UserTypes.HUMAN);
		UUID tenantId = runCommitted(() -> seedTenant(uniqueCode("it-tenant"), "Guard IT Tenant").getId());
		User tenantAdmin = runCommitted(() -> {
			TenantMembership membership = new TenantMembership();
			membership.setTenantId(tenantId);
			membership.setUserId(second.getId());
			membership.setIsPrimary(false);
			membership.setStatus("ACTIVE");
			tenantMembershipMapper.insert(membership);
			return seedTenantAdmin(tenantId);
		});
		String token = jwtService.createAccessToken(tenantAdmin.getId(),
				List.of(PlatformAdminAuthorization.ROLE_TENANT_ADMIN), tenantId);

		mockMvc.perform(patch("/api/v1/users/" + second.getId() + "/status")
						.header("Authorization", "Bearer " + token)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"status\":\"DISABLED\"}"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value(ErrorCodes.FORBIDDEN));
		assertThat(userMapper.findById(second.getId()).getStatus()).isEqualTo("ACTIVE");
	}
}
