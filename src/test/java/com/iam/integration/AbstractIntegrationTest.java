package com.iam.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.domain.Credential;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserRole;
import com.iam.mapper.CredentialMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.service.AuthService;
import com.iam.service.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@Import(IntegrationTestConfig.class)
@Tag("integration")
public abstract class AbstractIntegrationTest {

	private static final String IT_PLATFORM_ADMIN_EMAIL = "iam-it-platform-admin@localhost";

	@Autowired
	protected MockMvc mockMvc;

	@Autowired
	protected ObjectMapper objectMapper;

	@Autowired
	protected JwtService jwtService;

	@Autowired
	protected PasswordEncoder passwordEncoder;

	@Autowired
	protected UserMapper userMapper;

	@Autowired
	protected TenantMapper tenantMapper;

	@Autowired
	protected RoleMapper roleMapper;

	@Autowired
	protected TenantMembershipMapper tenantMembershipMapper;

	@Autowired
	protected UserRoleMapper userRoleMapper;

	@Autowired
	protected CredentialMapper credentialMapper;

	@Autowired
	protected JdbcTemplate jdbcTemplate;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@AfterEach
	void cleanupIntegrationData() {
		jdbcTemplate.update("""
				DELETE FROM agent_api_keys
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM authorization_codes
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM user_external_ids
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("DELETE FROM revoked_jtis");
		jdbcTemplate.update("DELETE FROM sso_states");
		jdbcTemplate.update("""
				DELETE FROM refresh_tokens
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				   OR user_id IN (SELECT id FROM users WHERE email LIKE 'it-%@example.com')
				""");
		jdbcTemplate.update("""
				DELETE FROM audit_events
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				   OR actor_user_id IN (SELECT id FROM users WHERE email LIKE 'it-%@example.com')
				""");
		jdbcTemplate.update("""
				DELETE FROM admin_audit_logs
				WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'it-%@example.com')
				   OR target_table_id IN (SELECT id::text FROM users WHERE email LIKE 'it-%@example.com')
				   OR target_table_id IN (
						SELECT id::text FROM roles
						WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				   )
				   OR target_table_id IN (
						SELECT id::text FROM permissions WHERE code LIKE 'it-perm-%'
				   )
				""");
		jdbcTemplate.update("""
				DELETE FROM user_roles
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM role_permissions
				WHERE role_id IN (
					SELECT id FROM roles
					WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				)
				""");
		jdbcTemplate.update("""
				DELETE FROM user_org_memberships
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM org_units
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				  AND parent_id IS NOT NULL
				""");
		jdbcTemplate.update("""
				DELETE FROM org_units
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM user_app_assignments
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM clients
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				UPDATE roles SET includes_role_id = NULL
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM roles
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM apps
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM tenant_memberships
				WHERE tenant_id IN (SELECT id FROM tenants WHERE code LIKE 'it-%')
				""");
		jdbcTemplate.update("""
				DELETE FROM credentials
				WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'it-%@example.com')
				""");
		jdbcTemplate.update("""
				DELETE FROM federated_identities
				WHERE user_id IN (SELECT id FROM users WHERE email LIKE 'it-%@example.com')
				""");
		jdbcTemplate.update("DELETE FROM email_verification_codes WHERE email LIKE 'it-%@example.com'");
		jdbcTemplate.update("DELETE FROM users WHERE email LIKE 'it-%@example.com'");
		jdbcTemplate.update("""
				DELETE FROM permission_group_items
				WHERE permission_id IN (
					SELECT id FROM permissions
					WHERE code LIKE 'it-perm-%'
				)
				""");
		jdbcTemplate.update("""
				DELETE FROM role_permissions
				WHERE permission_id IN (
					SELECT id FROM permissions
					WHERE code LIKE 'it-perm-%'
				)
				""");
		jdbcTemplate.update("""
				DELETE FROM client_scopes
				WHERE permission_id IN (
					SELECT id FROM permissions
					WHERE code LIKE 'it-perm-%'
				)
				""");
		jdbcTemplate.update("""
				DELETE FROM permissions
				WHERE code LIKE 'it-perm-%'
				""");
		jdbcTemplate.update("DELETE FROM tenants WHERE code LIKE 'it-%'");
	}

	protected void runCommitted(Runnable action) {
		TransactionTemplate template = new TransactionTemplate(transactionManager);
		template.executeWithoutResult(status -> action.run());
	}

	protected <T> T runCommitted(Supplier<T> action) {
		TransactionTemplate template = new TransactionTemplate(transactionManager);
		return template.execute(status -> action.get());
	}

	protected String uniqueEmail() {
		return "it-" + UUID.randomUUID() + "@example.com";
	}

	protected String uniqueCode(String prefix) {
		return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
	}

	protected String uniquePermissionCode() {
		return uniqueCode("it-perm");
	}

	protected Tenant seedTenant(String code, String name) {
		Tenant tenant = new Tenant();
		tenant.setId(UUID.randomUUID());
		tenant.setCode(code);
		tenant.setName(name);
		tenant.setStatus("ACTIVE");
		tenantMapper.insert(tenant);
		return tenant;
	}

	/**
	 * 平台管理员票必须对应 platform 租户上的真实绑定；JWT 角色字符串不再构成授权。
	 */
	protected String platformAdminToken() {
		User user = ensureItPlatformAdmin();
		return jwtService.createAccessToken(
				user.getId(),
				List.of(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN),
				null);
	}

	protected User ensureItPlatformAdmin() {
		Tenant platform = tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		if (platform == null) {
			platform = new Tenant();
			platform.setId(UUID.randomUUID());
			platform.setCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
			platform.setName("Platform");
			platform.setStatus("ACTIVE");
			tenantMapper.insert(platform);
		}
		Role role = roleMapper.findByTenantIdAndCode(platform.getId(), PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		if (role == null) {
			role = new Role();
			role.setId(UUID.randomUUID());
			role.setTenantId(platform.getId());
			role.setCode(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
			role.setName("Platform Admin");
			role.setDataScope("TENANT");
			roleMapper.insert(role);
		}
		User user = userMapper.findByEmail(IT_PLATFORM_ADMIN_EMAIL);
		if (user == null) {
			user = new User();
			user.setId(UUID.randomUUID());
			user.setEmail(IT_PLATFORM_ADMIN_EMAIL);
			user.setDisplayName("IT Platform Admin");
			user.setStatus("ACTIVE");
			userMapper.insert(user);
		}
		if (tenantMembershipMapper.findByTenantIdAndUserId(platform.getId(), user.getId()) == null) {
			TenantMembership membership = new TenantMembership();
			membership.setTenantId(platform.getId());
			membership.setUserId(user.getId());
			membership.setIsPrimary(true);
			membership.setStatus("ACTIVE");
			tenantMembershipMapper.insert(membership);
		}
		if (userRoleMapper.findByTenantIdAndUserIdAndRoleId(platform.getId(), user.getId(), role.getId()) == null) {
			UserRole userRole = new UserRole();
			userRole.setTenantId(platform.getId());
			userRole.setUserId(user.getId());
			userRole.setRoleId(role.getId());
			userRoleMapper.insert(userRole);
		}
		return user;
	}

	protected User seedTenantAdmin(UUID tenantId) {
		User user = seedActiveUser(uniqueEmail());
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(user.getId());
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		tenantMembershipMapper.insert(membership);
		Role role = roleMapper.findByTenantIdAndCode(tenantId, PlatformAdminAuthorization.ROLE_TENANT_ADMIN);
		if (role == null) {
			role = new Role();
			role.setId(UUID.randomUUID());
			role.setTenantId(tenantId);
			role.setCode(PlatformAdminAuthorization.ROLE_TENANT_ADMIN);
			role.setName("Tenant Admin");
			role.setDataScope("TENANT");
			roleMapper.insert(role);
		}
		if (userRoleMapper.findByTenantIdAndUserIdAndRoleId(tenantId, user.getId(), role.getId()) == null) {
			UserRole userRole = new UserRole();
			userRole.setTenantId(tenantId);
			userRole.setUserId(user.getId());
			userRole.setRoleId(role.getId());
			userRoleMapper.insert(userRole);
		}
		return user;
	}

	protected User seedActiveUser(String email) {
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setEmail(email);
		user.setDisplayName("Integration Test User");
		user.setStatus("ACTIVE");
		userMapper.insert(user);
		return user;
	}

	protected void seedPasswordCredential(UUID userId, String rawPassword) {
		Credential credential = new Credential();
		credential.setId(UUID.randomUUID());
		credential.setUserId(userId);
		credential.setType(AuthService.CREDENTIAL_PASSWORD);
		credential.setSecretHash(passwordEncoder.encode(rawPassword));
		credentialMapper.insert(credential);
	}
}
