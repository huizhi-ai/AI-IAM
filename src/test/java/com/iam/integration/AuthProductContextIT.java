package com.iam.integration;

import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.RolePermission;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserRole;
import com.iam.dto.LoginRequest;
import com.iam.dto.SwitchContextRequest;
import com.iam.dto.TokenIntrospectRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.RolePermissionMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserRoleMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthProductContextIT extends AbstractIntegrationTest {

	private static final String PASSWORD = "password123";

	@Autowired
	private AppMapper appMapper;
	@Autowired
	private UserAppAssignmentMapper userAppAssignmentMapper;
	@Autowired
	private PermissionMapper permissionMapper;
	@Autowired
	private RoleMapper roleMapper;
	@Autowired
	private RolePermissionMapper rolePermissionMapper;
	@Autowired
	private UserRoleMapper userRoleMapper;
	@Autowired
	private TenantMembershipMapper tenantMembershipMapper;

	@Test
	void loginSwitchApps_andIntrospect_usesAppAssignmentAndScopedRoles() throws Exception {
		String email = uniqueEmail();
		String deskPermissionCode = uniqueCode("it-perm-desk");
		String notesPermissionCode = uniqueCode("it-perm-notes");
		UUID tenantId = runCommitted(() -> {
			var tenant = seedTenant(uniqueCode("it-tenant"), "App Context Tenant");
			User user = seedActiveUser(email);
			seedPasswordCredential(user.getId(), PASSWORD);
			App deskApp = insertApp(tenant.getId(), "desk", "Desk");
			App notesApp = insertApp(tenant.getId(), "notes", "Notes");

			Permission deskPerm = insertPermission(deskPermissionCode, "desk");
			Permission notesPerm = insertPermission(notesPermissionCode, "notes");
			Role deskRole = insertAppRole(tenant.getId(), deskApp.getId(), "admin");
			Role notesRole = insertAppRole(tenant.getId(), notesApp.getId(), "sales");
			linkRolePermission(deskRole.getId(), deskPerm.getId());
			linkRolePermission(notesRole.getId(), notesPerm.getId());
			insertMembership(tenant.getId(), user.getId());
			assignApp(tenant.getId(), user.getId(), deskApp.getId());
			assignApp(tenant.getId(), user.getId(), notesApp.getId());
			assignRole(tenant.getId(), user.getId(), deskRole.getId());
			assignRole(tenant.getId(), user.getId(), notesRole.getId());
			return tenant.getId();
		});

		LoginRequest login = new LoginRequest();
		login.setEmail(email);
		login.setPassword(PASSWORD);
		login.setTenantId(tenantId);
		login.setApp("desk");

		MvcResult loginResult = mockMvc.perform(post("/api/v1/auth/login")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(login)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.user.app").value("desk"))
				.andExpect(jsonPath("$.data.user.roles[0]").value("admin"))
				.andExpect(jsonPath("$.data.user.permissions[0]").value(deskPermissionCode))
				.andReturn();

		String token = objectMapper.readTree(loginResult.getResponse().getContentAsString())
				.path("data").path("accessToken").asText();

		mockMvc.perform(get("/api/v1/auth/apps")
						.header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.length()").value(2))
				.andExpect(jsonPath("$.data[?(@.code == 'desk')]").exists())
				.andExpect(jsonPath("$.data[?(@.code == 'notes')]").exists());

		SwitchContextRequest switchRequest = new SwitchContextRequest();
		switchRequest.setApp("notes");
		switchRequest.setTenantId(tenantId);

		MvcResult switchResult = mockMvc.perform(post("/api/v1/auth/switch-context")
						.header("Authorization", "Bearer " + token)
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(switchRequest)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.user.app").value("notes"))
				.andExpect(jsonPath("$.data.user.roles[0]").value("sales"))
				.andExpect(jsonPath("$.data.user.permissions[0]").value(notesPermissionCode))
				.andReturn();

		String notesToken = objectMapper.readTree(switchResult.getResponse().getContentAsString())
				.path("data").path("accessToken").asText();

		TokenIntrospectRequest introspectRequest = new TokenIntrospectRequest();
		introspectRequest.setToken(notesToken);

		mockMvc.perform(post("/api/v1/internal/token/introspect")
						.header("X-Internal-Api-Key", "integration-internal-key")
						.contentType(MediaType.APPLICATION_JSON)
						.content(objectMapper.writeValueAsString(introspectRequest)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.active").value(true))
				.andExpect(jsonPath("$.data.app").value("notes"))
				.andExpect(jsonPath("$.data.permissions[0]").value(notesPermissionCode));

		var claims = jwtService.parseAndValidate(notesToken);
		assertThat(jwtService.resolveApp(claims)).isEqualTo("notes");
		assertThat(jwtService.resolvePermissions(claims)).containsExactly(notesPermissionCode);
	}

	private App insertApp(UUID tenantId, String code, String name) {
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

	private Permission insertPermission(String code, String appCode) {
		Permission permission = new Permission();
		permission.setId(UUID.randomUUID());
		permission.setCode(code);
		permission.setName(code);
		permission.setKind("API");
		permission.setAppCode(appCode);
		permissionMapper.insert(permission);
		return permission;
	}

	private Role insertAppRole(UUID tenantId, UUID appId, String code) {
		Role role = new Role();
		role.setId(UUID.randomUUID());
		role.setTenantId(tenantId);
		role.setAppId(appId);
		role.setCode(code);
		role.setName(code);
		role.setDataScope("TENANT");
		roleMapper.insert(role);
		return role;
	}

	private void linkRolePermission(UUID roleId, UUID permissionId) {
		RolePermission link = new RolePermission();
		link.setRoleId(roleId);
		link.setPermissionId(permissionId);
		rolePermissionMapper.insert(link);
	}

	private void insertMembership(UUID tenantId, UUID userId) {
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(userId);
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		tenantMembershipMapper.insert(membership);
	}

	private void assignApp(UUID tenantId, UUID userId, UUID appId) {
		UserAppAssignment assignment = new UserAppAssignment();
		assignment.setTenantId(tenantId);
		assignment.setUserId(userId);
		assignment.setAppId(appId);
		userAppAssignmentMapper.insert(assignment);
	}

	private void assignRole(UUID tenantId, UUID userId, UUID roleId) {
		UserRole userRole = new UserRole();
		userRole.setTenantId(tenantId);
		userRole.setUserId(userId);
		userRole.setRoleId(roleId);
		userRoleMapper.insert(userRole);
	}
}
