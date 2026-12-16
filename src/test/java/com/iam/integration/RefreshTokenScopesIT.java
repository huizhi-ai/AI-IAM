package com.iam.integration;

import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.RolePermission;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserRole;
import com.iam.dto.LoginRequest;
import com.iam.dto.RefreshRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RolePermissionMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * admin / notes_director 的权限码拼起来已超过 refresh_tokens.scopes 原先的 VARCHAR(1024)，
 * 登录写 refresh token 会 500。这里构造一个超过 1024 字符的权限列表，确认登录和续期都能写库。
 */
class RefreshTokenScopesIT extends AbstractIntegrationTest {

	private static final String PASSWORD = "password123";
	private static final int PERMISSION_COUNT = 80;

	@Autowired
	private AppMapper appMapper;
	@Autowired
	private PermissionMapper permissionMapper;
	@Autowired
	private RolePermissionMapper rolePermissionMapper;
	@Autowired
	private UserAppAssignmentMapper userAppAssignmentMapper;

	@Test
	void loginAndRefresh_succeedsWhenJoinedScopesExceed1024Chars() throws Exception {
		String email = uniqueEmail();
		UUID userId = runCommitted(() -> {
			Tenant tenant = seedTenant(uniqueCode("it-tenant"), "Long Scopes Tenant");
			User user = seedActiveUser(email);
			seedPasswordCredential(user.getId(), PASSWORD);

			App app = new App();
			app.setId(UUID.randomUUID());
			app.setTenantId(tenant.getId());
			app.setCode("notes");
			app.setName("Notes");
			app.setSortOrder(0);
			app.setEnabled(true);
			appMapper.insert(app);

			Role role = new Role();
			role.setId(UUID.randomUUID());
			role.setTenantId(tenant.getId());
			role.setAppId(app.getId());
			role.setCode("admin");
			role.setName("admin");
			role.setDataScope("TENANT");
			roleMapper.insert(role);

			for (int i = 0; i < PERMISSION_COUNT; i++) {
				String code = uniquePermissionCode() + String.format("-pad%04d", i);
				Permission permission = new Permission();
				permission.setId(UUID.randomUUID());
				permission.setCode(code);
				permission.setName(code);
				permission.setKind("API");
				permission.setAppCode("notes");
				permissionMapper.insert(permission);
				RolePermission link = new RolePermission();
				link.setRoleId(role.getId());
				link.setPermissionId(permission.getId());
				rolePermissionMapper.insert(link);
			}

			TenantMembership membership = new TenantMembership();
			membership.setTenantId(tenant.getId());
			membership.setUserId(user.getId());
			membership.setIsPrimary(true);
			membership.setStatus("ACTIVE");
			tenantMembershipMapper.insert(membership);

			UserAppAssignment assignment = new UserAppAssignment();
			assignment.setTenantId(tenant.getId());
			assignment.setUserId(user.getId());
			assignment.setAppId(app.getId());
			userAppAssignmentMapper.insert(assignment);

			UserRole userRole = new UserRole();
			userRole.setTenantId(tenant.getId());
			userRole.setUserId(user.getId());
			userRole.setRoleId(role.getId());
			userRoleMapper.insert(userRole);
			return user.getId();
		});

		assertThat(scopesColumnType("refresh_tokens")).isEqualTo("text");
		assertThat(scopesColumnType("authorization_codes")).isEqualTo("text");
		assertThat(scopesColumnType("agent_api_keys")).isEqualTo("text");

		LoginRequest login = new LoginRequest();
		login.setEmail(email);
		login.setPassword(PASSWORD);
		login.setApp("notes");

		MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(login)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.accessToken").isNotEmpty())
				.andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
				.andReturn();

		var loginBody = objectMapper.readTree(loginResult.getResponse().getContentAsString()).path("data");
		List<String> permissions = new ArrayList<>();
		loginBody.path("user").path("permissions").forEach(node -> permissions.add(node.asText()));
		int expectedLength = String.join(" ", permissions).length();
		assertThat(permissions).hasSize(PERMISSION_COUNT);
		assertThat(expectedLength).isGreaterThan(1024);

		assertStoredScopesLength(userId, expectedLength);

		RefreshRequest refresh = new RefreshRequest();
		refresh.setRefreshToken(loginBody.path("refreshToken").asText());
		mockMvc.perform(post("/api/v1/auth/refresh")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(refresh)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value(0))
				.andExpect(jsonPath("$.data.refreshToken").isNotEmpty());

		assertStoredScopesLength(userId, expectedLength);
	}

	private String scopesColumnType(String table) {
		return jdbcTemplate.queryForObject("""
				SELECT data_type
				FROM information_schema.columns
				WHERE table_schema = 'public'
				  AND table_name = ?
				  AND column_name = 'scopes'
				""", String.class, table);
	}

	private void assertStoredScopesLength(UUID userId, int expectedLength) {
		List<Map<String, Object>> rows = jdbcTemplate.queryForList("""
				SELECT length(scopes) AS scope_len, scopes
				FROM refresh_tokens
				WHERE user_id = ?
				  AND revoked_at IS NULL
				ORDER BY created_at DESC
				""", userId);
		assertThat(rows).isNotEmpty();
		assertThat(((Number) rows.get(0).get("scope_len")).intValue()).isEqualTo(expectedLength);
		assertThat((String) rows.get(0).get("scopes")).hasSizeGreaterThan(1024);
	}
}
