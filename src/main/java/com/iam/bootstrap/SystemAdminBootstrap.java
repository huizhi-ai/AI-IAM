package com.iam.bootstrap;

import com.iam.common.EmailNormalizer;
import com.iam.config.IamProperties;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.Credential;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserRole;
import com.iam.domain.UserTypes;
import com.iam.mapper.CredentialMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.service.RoleSources;
import com.iam.service.AdminAuditService;
import com.iam.service.AuthService;
import com.iam.service.SystemAdminPasswordPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * 启动时确保存在一个非真人的系统管理员账号（默认用户名 iam-admin，user_type = SYSTEM），它只持有 platform 租户上的
 * platform.admin（app_id 为空），从而拥有全部租户的管理权限；真人租户管理员降级后，日常调权限用这个账号。
 * <ul>
 *   <li>账号不存在：配置了 IAM_SYSTEM_ADMIN_PASSWORD 且通过密码强度校验时才创建（BCrypt 写入 credentials）；
 *       未配置 / 强度不够 / 邮箱冲突时不创建，只打日志，启动照常继续。</li>
 *   <li>账号已存在：幂等地确保 user_type = SYSTEM、状态 ACTIVE、platform 租户成员 ACTIVE 且为主租户、持有 platform.admin。
 *       <b>绝不覆盖已有密码</b>：密码只在首次创建时读取一次，之后在管理台修改，重启不会被改回。</li>
 * </ul>
 * 与 {@link PlatformAdminBootstrap} 共用同一把咨询锁，多副本同时启动时串行执行。所有改动写管理审计（操作人为空 = 系统）。
 * 日志只打码密码本身。
 */
@Slf4j
@Component
@Order(55)
@RequiredArgsConstructor
public class SystemAdminBootstrap implements ApplicationRunner {

	static final String STEP_PREFIX = "System admin bootstrap";

	private final IamProperties iamProperties;
	private final TenantMapper tenantMapper;
	private final RoleMapper roleMapper;
	private final UserMapper userMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final UserRoleMapper userRoleMapper;
	private final CredentialMapper credentialMapper;
	private final PasswordEncoder passwordEncoder;
	private final PostgresAdvisoryLock advisoryLock;
	private final AdminAuditService adminAuditService;

	@Override
	@Transactional
	public void run(ApplicationArguments args) {
		IamProperties.SystemAdmin config = iamProperties.getSystemAdmin();
		if (config == null) {
			config = new IamProperties.SystemAdmin();
		}
		String username = config.resolveUsername();
		advisoryLock.lockXact(PostgresAdvisoryLock.LOCK_PLATFORM_ADMIN_BOOTSTRAP);

		User user = userMapper.findByUsername(username);
		boolean created = false;
		if (user == null) {
			user = createIfConfigured(config, username);
			if (user == null) {
				return;
			}
			created = true;
		}
		else {
			ensureSystemAndActive(user);
		}

		Tenant tenant = ensurePlatformTenant(username);
		Role role = ensurePlatformAdminRole(tenant, username);
		ensurePrimaryMembership(tenant, user);
		ensureUserRole(tenant, user, role);
		log.info("{} completed: username={}, userId={}, created={}, tenant={}({}), role={}",
				STEP_PREFIX, username, user.getId(), created, tenant.getCode(), tenant.getId(), role.getCode());
	}

	/** @return 新建的用户；不满足创建条件时返回 null（已打日志）。 */
	private User createIfConfigured(IamProperties.SystemAdmin config, String username) {
		if (!config.hasPassword()) {
			log.warn("{} skipped: system admin account username={} does not exist and IAM_SYSTEM_ADMIN_PASSWORD is not set; "
					+ "the account is not created (existing logins are unaffected). Set IAM_SYSTEM_ADMIN_PASSWORD and "
					+ "restart to create it", STEP_PREFIX, username);
			return null;
		}
		String weakness = SystemAdminPasswordPolicy.validate(config.getPassword());
		if (weakness != null) {
			log.error("{} skipped at step=validate-password: system admin account username={} was not created because "
					+ "IAM_SYSTEM_ADMIN_PASSWORD (value masked) fails the password policy: {}; fix the variable and restart",
					STEP_PREFIX, username, weakness);
			return null;
		}
		String email = config.resolveEmail();
		if (email != null) {
			List<User> sameEmail = userMapper.findAllByEmailIgnoreCase(email);
			if (sameEmail != null && !sameEmail.isEmpty()) {
				log.error("{} skipped at step=check-email: system admin account username={} was not created because "
						+ "IAM_SYSTEM_ADMIN_EMAIL={} is already used by {} IAM user(s): {}; use another email or leave it empty",
						STEP_PREFIX, username, email, sameEmail.size(), describe(sameEmail));
				return null;
			}
		}
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setUsername(username);
		user.setDisplayName(config.resolveDisplayName());
		user.setEmail(email);
		user.setStatus("ACTIVE");
		user.setUserType(UserTypes.SYSTEM);
		userMapper.insert(user);

		Credential credential = new Credential();
		credential.setUserId(user.getId());
		credential.setType(AuthService.CREDENTIAL_PASSWORD);
		credential.setSecretHash(passwordEncoder.encode(config.getPassword()));
		credentialMapper.insert(credential);

		adminAuditService.record("users", user.getId(), AdminAuditService.CREATE, null,
				AdminAuditService.snapshot(
						"id", user.getId(),
						"username", username,
						"displayName", user.getDisplayName(),
						"email", email,
						"status", "ACTIVE",
						"userType", UserTypes.SYSTEM,
						"passwordSet", true,
						"source", "system-admin-bootstrap"));
		log.info("{}: created system admin account username={}, userId={}, displayName={}, email={} "
				+ "(password taken from IAM_SYSTEM_ADMIN_PASSWORD, value masked; later restarts never overwrite it)",
				STEP_PREFIX, username, user.getId(), user.getDisplayName(), email);
		return user;
	}

	private void ensureSystemAndActive(User user) {
		String beforeType = UserTypes.normalize(user.getUserType());
		String beforeStatus = user.getStatus();
		if (!UserTypes.SYSTEM.equals(beforeType)) {
			log.warn("{}: existing account username={}, userId={}, email={} had userType={}; marking it SYSTEM "
					+ "(it will be password-only and protected from disable / demotion)",
					STEP_PREFIX, user.getUsername(), user.getId(), user.getEmail(), beforeType);
			userMapper.updateUserType(user.getId(), UserTypes.SYSTEM);
			user.setUserType(UserTypes.SYSTEM);
		}
		if (!"ACTIVE".equals(beforeStatus)) {
			log.warn("{}: existing system admin username={}, userId={} was {}; re-activating it",
					STEP_PREFIX, user.getUsername(), user.getId(), beforeStatus);
			userMapper.updateStatus(user.getId(), "ACTIVE");
			user.setStatus("ACTIVE");
		}
		if (!UserTypes.SYSTEM.equals(beforeType) || !"ACTIVE".equals(beforeStatus)) {
			adminAuditService.record("users", user.getId(), AdminAuditService.UPDATE,
					AdminAuditService.snapshot("id", user.getId(), "username", user.getUsername(),
							"status", beforeStatus, "userType", beforeType),
					AdminAuditService.snapshot("id", user.getId(), "username", user.getUsername(),
							"status", "ACTIVE", "userType", UserTypes.SYSTEM, "source", "system-admin-bootstrap"));
		}
	}

	private Tenant ensurePlatformTenant(String username) {
		Tenant existing = tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		if (existing != null) {
			if (!"ACTIVE".equals(existing.getStatus())) {
				log.warn("{}: platform tenant {}({}) is {}; the system admin username={} cannot act as platform admin "
						+ "until the tenant is re-enabled (not changed automatically)",
						STEP_PREFIX, existing.getCode(), existing.getId(), existing.getStatus(), username);
			}
			return existing;
		}
		Tenant tenant = new Tenant();
		tenant.setId(UUID.randomUUID());
		tenant.setCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		tenant.setName("Platform");
		tenant.setStatus("ACTIVE");
		tenantMapper.insert(tenant);
		adminAuditService.record("tenants", tenant.getId(), AdminAuditService.CREATE, null,
				AdminAuditService.snapshot("id", tenant.getId(), "code", tenant.getCode(), "name", tenant.getName(),
						"status", "ACTIVE", "source", "system-admin-bootstrap"));
		log.info("{}: created platform tenant id={}", STEP_PREFIX, tenant.getId());
		return tenant;
	}

	private Role ensurePlatformAdminRole(Tenant tenant, String username) {
		Role existing = roleMapper.findByTenantIdAndCode(tenant.getId(), PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		if (existing != null) {
			return existing;
		}
		Role role = new Role();
		role.setId(UUID.randomUUID());
		role.setTenantId(tenant.getId());
		role.setCode(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		role.setName("Platform Admin");
		role.setDescription("Platform super admin");
		role.setDataScope("TENANT");
		role.setSource(RoleSources.SYSTEM);
		roleMapper.insert(role);
		adminAuditService.record("roles", role.getId(), AdminAuditService.CREATE, null,
				AdminAuditService.snapshot("id", role.getId(), "tenantId", tenant.getId(), "code", role.getCode(),
						"source", "system-admin-bootstrap"));
		log.info("{}: created role {} in tenant {}({}) for username={}",
				STEP_PREFIX, role.getCode(), tenant.getCode(), tenant.getId(), username);
		return role;
	}

	private void ensurePrimaryMembership(Tenant tenant, User user) {
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenant.getId(), user.getId());
		if (membership == null) {
			TenantMembership created = new TenantMembership();
			created.setTenantId(tenant.getId());
			created.setUserId(user.getId());
			created.setIsPrimary(true);
			created.setStatus("ACTIVE");
			tenantMembershipMapper.insert(created);
			// 新加的 platform 成员身份是主租户：其他租户上的主租户标记一并清掉
			tenantMembershipMapper.activateAsPrimary(tenant.getId(), user.getId());
			adminAuditService.record("tenant_memberships", user.getId(), AdminAuditService.CREATE, null,
					AdminAuditService.snapshot("userId", user.getId(), "username", user.getUsername(),
							"tenantId", tenant.getId(), "isPrimary", true, "status", "ACTIVE",
							"source", "system-admin-bootstrap"));
			return;
		}
		if ("ACTIVE".equals(membership.getStatus()) && Boolean.TRUE.equals(membership.getIsPrimary())) {
			return;
		}
		tenantMembershipMapper.activateAsPrimary(tenant.getId(), user.getId());
		adminAuditService.record("tenant_memberships", user.getId(), AdminAuditService.UPDATE,
				AdminAuditService.snapshot("userId", user.getId(), "username", user.getUsername(),
						"tenantId", tenant.getId(), "isPrimary", membership.getIsPrimary(),
						"status", membership.getStatus()),
				AdminAuditService.snapshot("userId", user.getId(), "username", user.getUsername(),
						"tenantId", tenant.getId(), "isPrimary", true, "status", "ACTIVE",
						"source", "system-admin-bootstrap"));
		log.warn("{}: platform membership of system admin username={}, userId={} was status={}, isPrimary={}; "
				+ "set to ACTIVE + primary", STEP_PREFIX, user.getUsername(), user.getId(), membership.getStatus(),
				membership.getIsPrimary());
	}

	private void ensureUserRole(Tenant tenant, User user, Role role) {
		if (userRoleMapper.findByTenantIdAndUserIdAndRoleId(tenant.getId(), user.getId(), role.getId()) != null) {
			return;
		}
		UserRole userRole = new UserRole();
		userRole.setTenantId(tenant.getId());
		userRole.setUserId(user.getId());
		userRole.setRoleId(role.getId());
		userRoleMapper.insert(userRole);
		adminAuditService.record("user_roles", user.getId(), AdminAuditService.CREATE, null,
				AdminAuditService.snapshot("userId", user.getId(), "username", user.getUsername(),
						"tenantId", tenant.getId(), "roleId", role.getId(), "roleCode", role.getCode(),
						"appId", null, "source", "system-admin-bootstrap"));
		log.info("{}: granted {} to system admin username={}, userId={}",
				STEP_PREFIX, role.getCode(), user.getUsername(), user.getId());
	}

	private static String describe(List<User> users) {
		return users.stream()
				.map(u -> "(userId=" + u.getId() + ", username=" + u.getUsername() + ", email="
						+ EmailNormalizer.normalize(u.getEmail()) + ")")
				.toList()
				.toString();
	}
}
