package com.iam.service;

import com.iam.config.FxiaokeProperties;
import com.iam.domain.App;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserRole;
import com.iam.mapper.AppMapper;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.service.FxiaokeAccountProvisioner.LinkOutcome;
import com.iam.service.FxiaokeAccountProvisioner.LinkRejectReason;
import com.iam.service.FxiaokeAccountProvisioner.LinkResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FxiaokeAccountProvisionerTest {

	private static final String OPEN_USER_ID = "FSUID_link_test";
	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final UUID ROLE_ID = UUID.randomUUID();
	private static final UUID APP_ID = UUID.randomUUID();

	@Mock
	private FxiaokeProperties fxiaokeProperties;
	@Mock
	private FederatedIdentityMapper federatedIdentityMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private RoleMapper roleMapper;
	@Mock
	private UserRoleMapper userRoleMapper;
	@Mock
	private AppMapper appMapper;
	@Mock
	private UserAppAssignmentMapper userAppAssignmentMapper;

	@Mock
	private AppDefaultRoles appDefaultRoles;
	@Mock
	private com.iam.security.PrincipalLiveCache principalLiveCache;

	@InjectMocks
	private FxiaokeAccountProvisioner provisioner;

	@BeforeEach
	void stubDefaults() {
		Tenant tenant = new Tenant();
		tenant.setId(TENANT_ID);
		tenant.setCode("demo");
		tenant.setStatus("ACTIVE");
		lenient().when(fxiaokeProperties.getDefaultTenantCode()).thenReturn("demo");
		lenient().when(tenantMapper.findByCode("demo")).thenReturn(tenant);
		lenient().when(fxiaokeProperties.resolveDefaultRoleCodes()).thenReturn(List.of("user"));
		lenient().when(fxiaokeProperties.resolveDefaultAppCodes()).thenReturn(List.of("notes"));
		Role role = new Role();
		role.setId(ROLE_ID);
		lenient().when(roleMapper.findByTenantIdAndCode(TENANT_ID, "user")).thenReturn(role);
		App app = new App();
		app.setId(APP_ID);
		app.setEnabled(true);
		lenient().when(appMapper.findByTenantIdAndCode(TENANT_ID, "notes")).thenReturn(app);
	}

	private static User user(String status) {
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setEmail("alex@example.com");
		user.setStatus(status);
		return user;
	}

	private static FederatedIdentity fxIdentity(UUID userId, String subject) {
		FederatedIdentity identity = new FederatedIdentity();
		identity.setUserId(userId);
		identity.setProvider("FXIAOKE");
		identity.setSubject(subject);
		return identity;
	}

	private static TenantMembership membership(UUID userId, String status) {
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(TENANT_ID);
		membership.setUserId(userId);
		membership.setStatus(status);
		return membership;
	}

	private void assertNoWrites() {
		verify(tenantMembershipMapper, never()).insert(any());
		verify(userRoleMapper, never()).insert(any());
		verify(userAppAssignmentMapper, never()).insert(any());
		verify(federatedIdentityMapper, never()).insert(any());
		verify(userMapper, never()).insert(any());
	}

	@Test
	void linksActiveUser_caseInsensitiveEmail_createsPrimaryMembershipWhenUserHasNone() {
		User existing = user("ACTIVE");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));
		when(federatedIdentityMapper.findByUserId(existing.getId())).thenReturn(List.of());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, existing.getId())).thenReturn(null);
		when(tenantMembershipMapper.countByUserId(existing.getId())).thenReturn(0L);

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "  Alex@example.com ");

		assertEquals(LinkOutcome.LINKED, result.outcome());
		assertEquals(existing.getId(), result.userId());
		assertEquals(TENANT_ID, result.tenantId());
		ArgumentCaptor<FederatedIdentity> identity = ArgumentCaptor.forClass(FederatedIdentity.class);
		verify(federatedIdentityMapper).insert(identity.capture());
		assertEquals(existing.getId(), identity.getValue().getUserId());
		assertEquals("FXIAOKE", identity.getValue().getProvider());
		assertEquals(OPEN_USER_ID, identity.getValue().getSubject());
		assertEquals("alex@example.com", identity.getValue().getEmail());
		ArgumentCaptor<TenantMembership> membership = ArgumentCaptor.forClass(TenantMembership.class);
		verify(tenantMembershipMapper).insert(membership.capture());
		assertEquals(TENANT_ID, membership.getValue().getTenantId());
		assertEquals("ACTIVE", membership.getValue().getStatus());
		assertTrue(membership.getValue().getIsPrimary());
		verify(userRoleMapper).insert(any(UserRole.class));
		verify(userAppAssignmentMapper).insert(any(UserAppAssignment.class));
		verify(userMapper, never()).insert(any());
	}

	@Test
	void linksActiveUser_withOtherTenantMembership_createsNonPrimaryMembership() {
		User existing = user("ACTIVE");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));
		FederatedIdentity dingTalk = fxIdentity(existing.getId(), "dingtalk-subject");
		dingTalk.setProvider("DINGTALK"); // 钉钉身份不算"其他纷享身份"
		when(federatedIdentityMapper.findByUserId(existing.getId())).thenReturn(List.of(dingTalk));
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, existing.getId())).thenReturn(null);
		when(tenantMembershipMapper.countByUserId(existing.getId())).thenReturn(1L);

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "alex@example.com");

		assertEquals(LinkOutcome.LINKED, result.outcome());
		ArgumentCaptor<TenantMembership> membership = ArgumentCaptor.forClass(TenantMembership.class);
		verify(tenantMembershipMapper).insert(membership.capture());
		assertFalse(membership.getValue().getIsPrimary());
	}

	@Test
	void linksActiveUser_existingActiveMembership_andGrants_areNotDuplicated() {
		User existing = user("ACTIVE");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));
		when(federatedIdentityMapper.findByUserId(existing.getId())).thenReturn(List.of());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, existing.getId()))
				.thenReturn(membership(existing.getId(), "ACTIVE"));
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(TENANT_ID, existing.getId(), ROLE_ID))
				.thenReturn(new UserRole());
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, existing.getId(), APP_ID))
				.thenReturn(new UserAppAssignment());

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "alex@example.com");

		assertEquals(LinkOutcome.LINKED, result.outcome());
		verify(tenantMembershipMapper, never()).insert(any());
		verify(userRoleMapper, never()).insert(any());
		verify(userAppAssignmentMapper, never()).insert(any());
		verify(federatedIdentityMapper).insert(any());
	}

	@Test
	void firstLogin_newAppAssignment_grantsConfiguredAppDefaultRoles() {
		User existing = user("ACTIVE");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));
		when(federatedIdentityMapper.findByUserId(existing.getId())).thenReturn(List.of());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, existing.getId()))
				.thenReturn(membership(existing.getId(), "ACTIVE"));
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(TENANT_ID, existing.getId(), ROLE_ID)).thenReturn(new UserRole());
		when(appDefaultRoles.forNewAssignment("notes")).thenReturn(List.of("user", "field_rep", "reviewer", "missing"));
		Role appUser = new Role();
		appUser.setId(UUID.randomUUID());
		Role outreach = new Role();
		outreach.setId(UUID.randomUUID());
		Role inquiry = new Role();
		inquiry.setId(UUID.randomUUID());
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "user")).thenReturn(appUser);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "field_rep")).thenReturn(outreach);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "reviewer")).thenReturn(inquiry);

		provisioner.linkExistingUserByEmail(OPEN_USER_ID, "alex@example.com");

		verify(userAppAssignmentMapper).insert(any(UserAppAssignment.class));
		ArgumentCaptor<UserRole> grants = ArgumentCaptor.forClass(UserRole.class);
		verify(userRoleMapper, org.mockito.Mockito.times(3)).insert(grants.capture());
		assertEquals(List.of(appUser.getId(), outreach.getId(), inquiry.getId()),
				grants.getAllValues().stream().map(UserRole::getRoleId).toList());
	}

	@Test
	void login_appAlreadyAssigned_appDefaultRolesNotReapplied() {
		User existing = user("ACTIVE");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));
		when(federatedIdentityMapper.findByUserId(existing.getId())).thenReturn(List.of());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, existing.getId()))
				.thenReturn(membership(existing.getId(), "ACTIVE"));
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(TENANT_ID, existing.getId(), ROLE_ID)).thenReturn(new UserRole());
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, existing.getId(), APP_ID))
				.thenReturn(new UserAppAssignment());

		provisioner.linkExistingUserByEmail(OPEN_USER_ID, "alex@example.com");

		verify(appDefaultRoles, never()).forNewAssignment(any());
		verify(userRoleMapper, never()).insert(any());
	}

	@Test
	void defaultRoleCodes_appQualifiedEntry_grantsAppRole() {
		when(fxiaokeProperties.resolveDefaultRoleCodes()).thenReturn(List.of("notes:field_rep"));
		Role outreach = new Role();
		outreach.setId(UUID.randomUUID());
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "field_rep")).thenReturn(outreach);
		User existing = user("ACTIVE");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));
		when(federatedIdentityMapper.findByUserId(existing.getId())).thenReturn(List.of());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, existing.getId()))
				.thenReturn(membership(existing.getId(), "ACTIVE"));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, existing.getId(), APP_ID))
				.thenReturn(new UserAppAssignment());

		provisioner.linkExistingUserByEmail(OPEN_USER_ID, "alex@example.com");

		verify(userRoleMapper).insert(org.mockito.ArgumentMatchers.argThat(ur -> outreach.getId().equals(ur.getRoleId())));
		verify(roleMapper, never()).findByTenantIdAndCode(TENANT_ID, "notes:field_rep");
	}

	@Test
	void inactiveUser_isRejected_withoutLinking() {
		User existing = user("DISABLED");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "alex@example.com");

		assertEquals(LinkOutcome.REJECTED, result.outcome());
		assertEquals(LinkRejectReason.USER_DISABLED, result.reason());
		assertEquals(existing.getId(), result.userId());
		assertEquals("账号已停用，请联系管理员", result.message());
		assertNoWrites();
	}

	@Test
	void userBoundToOtherFxiaokeAccount_isRejected() {
		User existing = user("ACTIVE");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));
		when(federatedIdentityMapper.findByUserId(existing.getId()))
				.thenReturn(List.of(fxIdentity(existing.getId(), "FSUID_someone_else")));

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "alex@example.com");

		assertEquals(LinkOutcome.REJECTED, result.outcome());
		assertEquals(LinkRejectReason.OTHER_IDENTITY, result.reason());
		assertTrue(result.message().contains("已绑定其他纷享账号"));
		assertNoWrites();
	}

	@Test
	void disabledMembershipInDefaultTenant_isRejected_notReactivated() {
		User existing = user("ACTIVE");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));
		when(federatedIdentityMapper.findByUserId(existing.getId())).thenReturn(List.of());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, existing.getId()))
				.thenReturn(membership(existing.getId(), "DISABLED"));

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "alex@example.com");

		assertEquals(LinkOutcome.REJECTED, result.outcome());
		assertEquals(LinkRejectReason.MEMBERSHIP_DISABLED, result.reason());
		assertEquals("账号在默认租户已停用，请联系管理员", result.message());
		assertNoWrites();
	}

	@Test
	void ambiguousEmail_isRejected() {
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com"))
				.thenReturn(List.of(user("ACTIVE"), user("ACTIVE")));

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "Alex@example.com");

		assertEquals(LinkOutcome.REJECTED, result.outcome());
		assertEquals(LinkRejectReason.AMBIGUOUS_EMAIL, result.reason());
		assertNull(result.userId());
		assertNoWrites();
	}

	@Test
	void placeholderOrMissingEmail_isNeverLinked() {
		for (String email : new String[] { null, "", "   ", "FSUID_x@fxiaoke.local", "abc@FXIAOKE.LOCAL", "no-at-sign" }) {
			LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, email);
			assertEquals(LinkOutcome.NO_MATCH, result.outcome(), String.valueOf(email));
		}
		verify(userMapper, never()).findAllByEmailIgnoreCase(anyString());
		verifyNoInteractions(tenantMapper, tenantMembershipMapper, federatedIdentityMapper);
	}

	@Test
	void noUserWithEmail_returnsNoMatch() {
		when(userMapper.findAllByEmailIgnoreCase("new.person@example.com")).thenReturn(List.of());

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "new.person@example.com");

		assertEquals(LinkOutcome.NO_MATCH, result.outcome());
		assertNoWrites();
	}

	@Test
	void createForOpenUserId_storesNormalizedEmail_onUserAndIdentity() {
		provisioner.createForOpenUserId(OPEN_USER_ID, "Alex", "  Alex@Example.com ", " 13800000000 ");

		ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
		verify(userMapper).insert(user.capture());
		assertEquals("alex@example.com", user.getValue().getEmail());
		ArgumentCaptor<FederatedIdentity> identity = ArgumentCaptor.forClass(FederatedIdentity.class);
		verify(federatedIdentityMapper).insert(identity.capture());
		assertEquals("alex@example.com", identity.getValue().getEmail());
	}

	@Test
	void createForOpenUserId_storesFxiaokePhoneAsReturned_noNormalization() {
		provisioner.createForOpenUserId(OPEN_USER_ID, "Alex", "alex@example.com", "+86-13800000000");

		ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
		verify(userMapper).insert(user.capture());
		assertEquals("+86-13800000000", user.getValue().getPhone());
	}

	@Test
	void createForOpenUserId_blankPhone_storesNull() {
		provisioner.createForOpenUserId(OPEN_USER_ID, "Alex", "alex@example.com", "   ");

		ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
		verify(userMapper).insert(user.capture());
		assertNull(user.getValue().getPhone());
	}

	@Test
	void createForOpenUserId_phoneLongerThanColumn_isSkipped_userStillCreated() {
		String tooLong = "+86-" + "1".repeat(29);
		provisioner.createForOpenUserId(OPEN_USER_ID, "Alex", "alex@example.com", tooLong);

		ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
		verify(userMapper).insert(user.capture());
		assertNull(user.getValue().getPhone());
		verify(federatedIdentityMapper).insert(any());
	}

	@Test
	void phoneColumnFit_countsCharacters() {
		assertTrue(FxiaokeAccountProvisioner.phoneFitsColumn(null));
		assertTrue(FxiaokeAccountProvisioner.phoneFitsColumn("+86-" + "1".repeat(28)));
		assertFalse(FxiaokeAccountProvisioner.phoneFitsColumn("+86-" + "1".repeat(29)));
		assertEquals("+86-13800000000", FxiaokeAccountProvisioner.phoneForStorage(" +86-13800000000 "));
		assertNull(FxiaokeAccountProvisioner.phoneForStorage("  "));
	}

	@Test
	void createForOpenUserId_blankEmail_usesPlaceholder() {
		provisioner.createForOpenUserId(OPEN_USER_ID, "Alex", "   ", null);

		ArgumentCaptor<User> user = ArgumentCaptor.forClass(User.class);
		verify(userMapper).insert(user.capture());
		assertEquals(OPEN_USER_ID + "@fxiaoke.local", user.getValue().getEmail());
	}

	@Test
	void linkResult_carriesMatchedUserAndTenantForLogging() {
		User existing = user("DISABLED");
		existing.setEmail("Alex@example.com");
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "Alex", "ALEX@example.com", "138");

		assertEquals(LinkRejectReason.USER_DISABLED, result.reason());
		assertEquals("alex@example.com", result.normalizedEmail());
		assertEquals(existing, result.matchedUser());
		assertEquals(List.of(existing), result.matches());
	}

	@Test
	void realEmailDetection() {
		assertTrue(FxiaokeAccountProvisioner.isRealEmail("a@b.com"));
		assertFalse(FxiaokeAccountProvisioner.isRealEmail("a@"));
		assertFalse(FxiaokeAccountProvisioner.isRealEmail("@b.com"));
		assertFalse(FxiaokeAccountProvisioner.isRealEmail("x@fxiaoke.local"));
	}

	@Test
	void systemAccount_isRejected_withoutLinking() {
		User existing = user("ACTIVE");
		existing.setUserType(com.iam.domain.UserTypes.SYSTEM);
		when(userMapper.findAllByEmailIgnoreCase("alex@example.com")).thenReturn(List.of(existing));

		LinkResult result = provisioner.linkExistingUserByEmail(OPEN_USER_ID, "alex@example.com");

		assertEquals(LinkOutcome.REJECTED, result.outcome());
		assertEquals(LinkRejectReason.SYSTEM_ACCOUNT, result.reason());
		assertTrue(result.message().contains("系统账号"));
		assertNoWrites();
	}
}
