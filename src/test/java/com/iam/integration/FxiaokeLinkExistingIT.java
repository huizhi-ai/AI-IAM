package com.iam.integration;

import com.iam.config.FxiaokeProperties;
import com.iam.domain.App;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.mapper.AppMapper;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.service.FxiaokeAccountProvisioner;
import com.iam.service.FxiaokeAccountProvisioner.LinkOutcome;
import com.iam.service.FxiaokeAccountProvisioner.LinkRejectReason;
import com.iam.service.FxiaokeAccountProvisioner.LinkResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * iam.fxiaoke.link-existing-by-email：首登按邮箱绑定已有用户，真实 Postgres 上验证写入、幂等和唯一约束回滚。
 */
class FxiaokeLinkExistingIT extends AbstractIntegrationTest {

	@Autowired
	private FxiaokeAccountProvisioner provisioner;
	@Autowired
	private FxiaokeProperties fxiaokeProperties;
	@Autowired
	private AppMapper appMapper;
	@Autowired
	private FederatedIdentityMapper federatedIdentityMapper;

	private String savedTenantCode;
	private List<String> savedRoleCodes;
	private List<String> savedAppCodes;

	private Tenant defaultTenant;
	private Role userRole;
	private App notesApp;

	@BeforeEach
	void setUpDefaults() {
		savedTenantCode = fxiaokeProperties.getDefaultTenantCode();
		savedRoleCodes = fxiaokeProperties.getDefaultRoleCodes();
		savedAppCodes = fxiaokeProperties.getDefaultAppCodes();

		defaultTenant = runCommitted(() -> seedTenant(uniqueCode("it-fx"), "IT Fxiaoke Default"));
		userRole = new Role();
		userRole.setId(UUID.randomUUID());
		userRole.setTenantId(defaultTenant.getId());
		userRole.setCode("user");
		userRole.setName("User");
		userRole.setDataScope("SELF");
		notesApp = new App();
		notesApp.setId(UUID.randomUUID());
		notesApp.setTenantId(defaultTenant.getId());
		notesApp.setCode("notes");
		notesApp.setName("Notes");
		notesApp.setEnabled(true);
		runCommitted(() -> {
			roleMapper.insert(userRole);
			appMapper.insert(notesApp);
		});

		fxiaokeProperties.setDefaultTenantCode(defaultTenant.getCode());
		fxiaokeProperties.setDefaultRoleCodes(List.of("user"));
		fxiaokeProperties.setDefaultAppCodes(List.of("notes"));
	}

	@AfterEach
	void restoreDefaults() {
		fxiaokeProperties.setDefaultTenantCode(savedTenantCode);
		fxiaokeProperties.setDefaultRoleCodes(savedRoleCodes);
		fxiaokeProperties.setDefaultAppCodes(savedAppCodes);
	}

	private static String openUserId() {
		return "FSUID_it_" + UUID.randomUUID().toString().replace("-", "");
	}

	private void seedMembership(UUID tenantId, UUID userId, boolean primary, String status) {
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(userId);
		membership.setIsPrimary(primary);
		membership.setStatus(status);
		tenantMembershipMapper.insert(membership);
	}

	@Test
	void linksExistingUser_caseInsensitive_grantsDefaults_andRacingDuplicateRollsBack() {
		String suffix = UUID.randomUUID().toString();
		String storedEmail = "it-MiXed-" + suffix + "@example.com";
		Tenant otherTenant = runCommitted(() -> seedTenant(uniqueCode("it-fx-other"), "IT Other"));
		User existing = runCommitted(() -> {
			User user = seedActiveUser(storedEmail);
			seedMembership(otherTenant.getId(), user.getId(), true, "ACTIVE");
			return user;
		});
		String openUserId = openUserId();

		LinkResult result = provisioner.linkExistingUserByEmail(openUserId,
				"  IT-mixed-" + suffix.toUpperCase() + "@Example.COM ");

		assertThat(result.outcome()).isEqualTo(LinkOutcome.LINKED);
		assertThat(result.userId()).isEqualTo(existing.getId());
		FederatedIdentity identity = federatedIdentityMapper.findByProviderAndSubject("FXIAOKE", openUserId);
		assertThat(identity).isNotNull();
		assertThat(identity.getUserId()).isEqualTo(existing.getId());
		assertThat(identity.getEmail()).isEqualTo(storedEmail.toLowerCase());
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(defaultTenant.getId(), existing.getId());
		assertThat(membership.getStatus()).isEqualTo("ACTIVE");
		assertThat(membership.getIsPrimary()).isFalse();
		assertThat(userRoleMapper.findByTenantIdAndUserIdAndRoleId(defaultTenant.getId(), existing.getId(), userRole.getId()))
				.isNotNull();
		assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM user_app_assignments WHERE tenant_id = ? AND user_id = ? AND app_id = ?",
				Long.class, defaultTenant.getId(), existing.getId(), notesApp.getId())).isEqualTo(1L);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM users WHERE LOWER(email) = ?",
				Long.class, storedEmail.toLowerCase())).isEqualTo(1L);

		// 并发首登的第二个请求：唯一约束 (provider, subject) 冲突，整个事务回滚，身份仍只有一条
		assertThatThrownBy(() -> provisioner.linkExistingUserByEmail(openUserId, storedEmail))
				.isInstanceOf(DuplicateKeyException.class);
		assertThat(jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM federated_identities WHERE provider = 'FXIAOKE' AND user_id = ?",
				Long.class, existing.getId())).isEqualTo(1L);
	}

	@Test
	void disabledMembershipInDefaultTenant_isRejected_withoutWrites() {
		String email = uniqueEmail();
		User existing = runCommitted(() -> {
			User user = seedActiveUser(email);
			seedMembership(defaultTenant.getId(), user.getId(), true, "DISABLED");
			return user;
		});
		String openUserId = openUserId();

		LinkResult result = provisioner.linkExistingUserByEmail(openUserId, email);

		assertThat(result.outcome()).isEqualTo(LinkOutcome.REJECTED);
		assertThat(result.reason()).isEqualTo(LinkRejectReason.MEMBERSHIP_DISABLED);
		assertThat(federatedIdentityMapper.findByProviderAndSubject("FXIAOKE", openUserId)).isNull();
		assertThat(tenantMembershipMapper.findByTenantIdAndUserId(defaultTenant.getId(), existing.getId()).getStatus())
				.isEqualTo("DISABLED");
		assertThat(userRoleMapper.findByTenantIdAndUserIdAndRoleId(defaultTenant.getId(), existing.getId(), userRole.getId()))
				.isNull();
	}

	@Test
	void userAlreadyBoundToAnotherFxiaokeAccount_isRejected() {
		String email = uniqueEmail();
		User existing = runCommitted(() -> {
			User user = seedActiveUser(email);
			FederatedIdentity other = new FederatedIdentity();
			other.setId(UUID.randomUUID());
			other.setUserId(user.getId());
			other.setProvider("FXIAOKE");
			other.setSubject(openUserId());
			other.setEmail(email);
			federatedIdentityMapper.insert(other);
			return user;
		});
		String openUserId = openUserId();

		LinkResult result = provisioner.linkExistingUserByEmail(openUserId, email);

		assertThat(result.outcome()).isEqualTo(LinkOutcome.REJECTED);
		assertThat(result.reason()).isEqualTo(LinkRejectReason.OTHER_IDENTITY);
		assertThat(result.userId()).isEqualTo(existing.getId());
		assertThat(federatedIdentityMapper.findByProviderAndSubject("FXIAOKE", openUserId)).isNull();
		assertThat(tenantMembershipMapper.findByTenantIdAndUserId(defaultTenant.getId(), existing.getId())).isNull();
	}

	@Test
	void disabledUser_isRejected() {
		String email = uniqueEmail();
		User existing = runCommitted(() -> {
			User user = seedActiveUser(email);
			userMapper.updateStatus(user.getId(), "DISABLED");
			return user;
		});

		LinkResult result = provisioner.linkExistingUserByEmail(openUserId(), email);

		assertThat(result.outcome()).isEqualTo(LinkOutcome.REJECTED);
		assertThat(result.reason()).isEqualTo(LinkRejectReason.USER_DISABLED);
		assertThat(result.userId()).isEqualTo(existing.getId());
		assertThat(federatedIdentityMapper.findByUserId(existing.getId())).isEmpty();
	}
}
