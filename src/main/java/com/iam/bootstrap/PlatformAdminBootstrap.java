package com.iam.bootstrap;

import com.iam.config.IamProperties;
import com.iam.common.AmbiguousEmailException;
import com.iam.common.EmailNormalizer;
import com.iam.config.PostgresAdvisoryLock;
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
import com.iam.service.RoleSources;
import com.iam.service.AuthService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.UUID;

@Slf4j
@Component
@Order(50)
@RequiredArgsConstructor
public class PlatformAdminBootstrap implements ApplicationRunner {

	private final IamProperties iamProperties;
	private final TenantMapper tenantMapper;
	private final RoleMapper roleMapper;
	private final UserMapper userMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final UserRoleMapper userRoleMapper;
	private final CredentialMapper credentialMapper;
	private final PasswordEncoder passwordEncoder;
	private final PostgresAdvisoryLock advisoryLock;

	@Override
	@Transactional
	public void run(ApplicationArguments args) {
		List<String> emails = iamProperties.resolvePlatformAdminEmails();
		if (emails.isEmpty()) {
			log.info("IAM_PLATFORM_ADMIN_EMAILS is not set; skipping platform admin bootstrap");
			return;
		}
		advisoryLock.lockXact(PostgresAdvisoryLock.LOCK_PLATFORM_ADMIN_BOOTSTRAP);
		log.info("Bootstrapping platform admins: {}", emails);

		Tenant tenant = ensurePlatformTenant();
		Role role = ensurePlatformAdminRole(tenant.getId());

		boolean preferAdminUsername = true;
		for (String email : emails) {
			User user;
			try {
				user = ensurePlatformAdminUser(email, preferAdminUsername);
			}
			catch (AmbiguousEmailException ex) {
				// 不能任选一个用户授予平台管理员：跳过该邮箱，其余照常；需人工合并/修正仅大小写不同的邮箱
				log.error("Platform admin bootstrap skipped email {} (from IAM_PLATFORM_ADMIN_EMAILS): it matches {} IAM "
						+ "users case-insensitively: {}; platform tenant code={}, id={}; fix the duplicate emails manually",
						email, ex.getMatches().size(), ex.describeMatches(), tenant.getCode(), tenant.getId());
				continue;
			}
			preferAdminUsername = false;
			ensureMembership(tenant.getId(), user.getId());
			ensureUserRole(tenant.getId(), user.getId(), role.getId());
			ensureDevPassword(user.getId());
			log.info("Platform admin ready: email={}, userId={}", email, user.getId());
		}

		log.info("Platform admin bootstrap completed: count={}, tenantId={}", emails.size(), tenant.getId());
	}

	private Tenant ensurePlatformTenant() {
		Tenant existing = tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		if (existing != null) {
			return existing;
		}
		Tenant tenant = new Tenant();
		tenant.setId(UUID.randomUUID());
		tenant.setCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		tenant.setName("Platform");
		tenant.setStatus("ACTIVE");
		tenantMapper.insert(tenant);
		return tenant;
	}

	private Role ensurePlatformAdminRole(UUID tenantId) {
		Role existing = roleMapper.findByTenantIdAndCode(tenantId, PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		if (existing != null) {
			return existing;
		}
		Role role = new Role();
		role.setId(UUID.randomUUID());
		role.setTenantId(tenantId);
		role.setCode(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		role.setName("Platform Admin");
		role.setDescription("Platform super admin");
		role.setDataScope("TENANT");
		role.setSource(RoleSources.SYSTEM);
		roleMapper.insert(role);
		return role;
	}

	private User ensurePlatformAdminUser(String email, boolean preferAdminUsername) {
		User existing = userMapper.findByEmail(email);
		if (existing != null) {
			return existing;
		}
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setEmail(EmailNormalizer.normalize(email));
		user.setDisplayName(displayNameFor(email));
		user.setStatus("ACTIVE");
		if (preferAdminUsername && userMapper.findByUsername("admin") == null) {
			user.setUsername("admin");
		}
		userMapper.insert(user);
		return user;
	}

	/** 用邮箱本地部分作为展示名，避免把"Platform Admin"这种角色名写进 displayName。 */
	private String displayNameFor(String email) {
		if (email == null || email.isBlank()) {
			return "Platform Admin";
		}
		String local = email.trim();
		int at = local.indexOf('@');
		if (at > 0) {
			local = local.substring(0, at);
		}
		return local.isBlank() ? "Platform Admin" : local;
	}

	private void ensureMembership(UUID tenantId, UUID userId) {
		if (tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId) != null) {
			return;
		}
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(userId);
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		tenantMembershipMapper.insert(membership);
	}

	/** 仅当 IAM_DEV_ADMIN_PASSWORD 有值且该用户尚无密码时写入，不覆盖已激活账号。 */
	private void ensureDevPassword(UUID userId) {
		String password = iamProperties.getDevAdminPassword();
		if (!StringUtils.hasText(password)) {
			return;
		}
		if (credentialMapper.findByUserIdAndType(userId, AuthService.CREDENTIAL_PASSWORD) != null) {
			return;
		}
		Credential credential = new Credential();
		credential.setUserId(userId);
		credential.setType(AuthService.CREDENTIAL_PASSWORD);
		credential.setSecretHash(passwordEncoder.encode(password));
		credentialMapper.insert(credential);
		log.info("dev admin password set for userId={}", userId);
	}

	private void ensureUserRole(UUID tenantId, UUID userId, UUID roleId) {
		if (userRoleMapper.findByTenantIdAndUserIdAndRoleId(tenantId, userId, roleId) != null) {
			return;
		}
		UserRole userRole = new UserRole();
		userRole.setTenantId(tenantId);
		userRole.setUserId(userId);
		userRole.setRoleId(roleId);
		userRoleMapper.insert(userRole);
	}
}
