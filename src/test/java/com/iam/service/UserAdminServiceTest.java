package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.App;
import com.iam.domain.Role;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.dto.AssignAppRequest;
import com.iam.dto.AssignRoleRequest;
import com.iam.dto.UserCreateRequest;
import com.iam.dto.UserOrgUnitResponse;
import com.iam.dto.UserUpdateRequest;
import com.iam.mapper.CredentialMapper;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserAdminServiceTest {

	private static final UUID APP_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

	@Mock
	private UserMapper userMapper;
	@Mock
	private RoleMapper roleMapper;
	@Mock
	private UserRoleMapper userRoleMapper;
	@Mock
	private UserAppAssignmentMapper userAppAssignmentMapper;
	@Mock
	private AppAdminService appAdminService;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private TenantService tenantService;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AuditService auditService;
	@Mock
	private com.iam.security.PrincipalLiveCache principalLiveCache;
	@Mock
	private CredentialMapper credentialMapper;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private AdminAuditService adminAuditService;
	@Mock
	private OrgUnitMemberService orgUnitMemberService;
	@Mock
	private FederatedIdentityMapper federatedIdentityMapper;
	@Mock
	private PrivilegedAccountGuard privilegedAccountGuard;

	@Mock
	private AppDefaultRoles appDefaultRoles;

	@InjectMocks
	private UserAdminService userAdminService;

	@Test
	void list_withTenantId_requiresTenantAccess() {
		when(userMapper.findAll(TestFixtures.TENANT_ID)).thenReturn(List.of(TestFixtures.activeUser()));
		when(roleMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID)).thenReturn(List.of());

		assertThat(userAdminService.list(TestFixtures.TENANT_ID)).hasSize(1);
		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
	}

	@Test
	void list_withoutTenantId_requiresPlatformAdmin() {
		when(userMapper.findAll(null)).thenReturn(List.of());

		userAdminService.list(null);

		verify(authorization).requirePlatformAdmin();
	}

	@Test
	void create_rejectsDuplicateEmail() {
		UserCreateRequest request = new UserCreateRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setDisplayName("Test User");
		when(userMapper.findAllByEmailIgnoreCase(TestFixtures.EMAIL)).thenReturn(List.of(new User()));

		assertThatThrownBy(() -> userAdminService.create(request))
				.hasMessage("Email already exists");
	}

	@Test
	void create_withTenantMembershipAndRoles() {
		UserCreateRequest request = new UserCreateRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setEmail(TestFixtures.EMAIL);
		request.setDisplayName("Test User");
		request.setRoleCodes(List.of("tenant.admin"));
		User created = TestFixtures.activeUser();
		Role role = TestFixtures.tenantAdminRole();
		when(userMapper.findAllByEmailIgnoreCase(TestFixtures.EMAIL)).thenReturn(List.of());
		when(userMapper.findById(any())).thenReturn(created);
		when(roleMapper.findByUserId(any())).thenReturn(List.of(role));
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "tenant.admin")).thenReturn(role);
		when(tenantMembershipMapper.findByTenantIdAndUserId(eq(TestFixtures.TENANT_ID), any()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));

		assertThat(userAdminService.create(request).getEmail()).isEqualTo(TestFixtures.EMAIL);

		verify(userMapper).insert(argThat(user -> TestFixtures.EMAIL.equals(user.getUsername())));
		verify(tenantMembershipMapper).insert(any(TenantMembership.class));
		verify(userRoleMapper).insert(any());
		verify(adminAuditService).record(eq("users"), any(UUID.class), eq(AdminAuditService.CREATE), eq(null), any());
	}

	@Test
	void assignRole_throwsWhenRoleMissing() {
		AssignRoleRequest request = new AssignRoleRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setRoleCode("missing");
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "missing")).thenReturn(null);

		assertThatThrownBy(() -> userAdminService.assignRole(TestFixtures.USER_ID, request))
				.hasMessage("Role not found: missing");
	}

	@Test
	void get_throwsWhenUserMissing() {
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(null);

		assertThatThrownBy(() -> userAdminService.get(TestFixtures.USER_ID))
				.hasMessage("User not found");
	}

	@Test
	void create_withoutTenant_requiresPlatformAdmin() {
		UserCreateRequest request = new UserCreateRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setDisplayName("Platform User");
		User created = TestFixtures.activeUser();
		when(userMapper.findAllByEmailIgnoreCase(TestFixtures.EMAIL)).thenReturn(List.of());
		when(userMapper.findById(any())).thenReturn(created);
		when(roleMapper.findByUserId(any())).thenReturn(List.of());

		userAdminService.create(request);

		verify(authorization).requirePlatformAdmin();
		verify(tenantMembershipMapper, never()).insert(any(TenantMembership.class));
	}

	@Test
	void create_rejectsDuplicateUsername() {
		UserCreateRequest request = new UserCreateRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setUsername("taken");
		request.setDisplayName("Test User");
		when(userMapper.findAllByEmailIgnoreCase(TestFixtures.EMAIL)).thenReturn(List.of());
		when(userMapper.findByUsername("taken")).thenReturn(new User());

		assertThatThrownBy(() -> userAdminService.create(request))
				.hasMessage("Username already exists");
	}

	@Test
	void update_updatesDisplayName() {
		User user = TestFixtures.activeUser();
		UserUpdateRequest request = new UserUpdateRequest();
		request.setDisplayName("New Name");
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		assertThat(userAdminService.update(TestFixtures.USER_ID, request).getDisplayName()).isEqualTo("New Name");
		verify(userMapper).update(user);
	}

	@Test
	void create_normalizesMixedCaseEmail_forDuplicateCheckUsernameAndInsert() {
		UserCreateRequest request = new UserCreateRequest();
		request.setEmail("  New.User@Example.COM ");
		request.setDisplayName("New User");
		when(userMapper.findAllByEmailIgnoreCase("new.user@example.com")).thenReturn(List.of());
		when(userMapper.findById(any())).thenReturn(TestFixtures.activeUser());
		when(roleMapper.findByUserId(any())).thenReturn(List.of());

		userAdminService.create(request);

		verify(userMapper).findByUsername("new.user@example.com");
		verify(userMapper).insert(argThat(user -> "new.user@example.com".equals(user.getEmail())
				&& "new.user@example.com".equals(user.getUsername())));
	}

	@Test
	void create_rejectsWhenLegacyMixedCaseUserExists() {
		UserCreateRequest request = new UserCreateRequest();
		request.setEmail("legacy@example.com");
		request.setDisplayName("Dup");
		User legacy = TestFixtures.activeUser();
		legacy.setEmail("Legacy@Example.com");
		when(userMapper.findAllByEmailIgnoreCase("legacy@example.com")).thenReturn(List.of(legacy));

		assertThatThrownBy(() -> userAdminService.create(request)).hasMessage("Email already exists");
		verify(userMapper, never()).insert(any());
	}

	@Test
	void update_changesEmail_storesLowercase() {
		User user = TestFixtures.activeUser();
		UserUpdateRequest request = new UserUpdateRequest();
		request.setEmail(" Renamed.User@Example.COM ");
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(userMapper.findAllByEmailIgnoreCase("renamed.user@example.com")).thenReturn(List.of(user));
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		userAdminService.update(TestFixtures.USER_ID, request);

		verify(authorization).requirePlatformAdmin();
		verify(userMapper).update(argThat(u -> "renamed.user@example.com".equals(u.getEmail())));
	}

	@Test
	void update_rejectsEmailUsedByAnotherUserInDifferentCase() {
		User user = TestFixtures.activeUser();
		User other = new User();
		other.setId(UUID.randomUUID());
		other.setEmail("Taken@Example.com");
		UserUpdateRequest request = new UserUpdateRequest();
		request.setEmail("taken@example.com");
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(userMapper.findAllByEmailIgnoreCase("taken@example.com")).thenReturn(List.of(other));

		assertThatThrownBy(() -> userAdminService.update(TestFixtures.USER_ID, request))
				.hasMessage("Email already exists");
		verify(userMapper, never()).update(any());
	}

	@Test
	void update_sameEmailDifferentCaseOrWhitespace_isNotAChange() {
		User user = TestFixtures.activeUser();
		UserUpdateRequest request = new UserUpdateRequest();
		request.setEmail("  USER@example.com ");
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		userAdminService.update(TestFixtures.USER_ID, request);

		verify(authorization, never()).requirePlatformAdmin();
		verify(userMapper, never()).findAllByEmailIgnoreCase(anyString());
		verify(userMapper).update(argThat(u -> TestFixtures.EMAIL.equals(u.getEmail())));
	}

	@Test
	void updateStatus_disablesUser() {
		User user = TestFixtures.activeUser();
		user.setStatus("DISABLED");
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		assertThat(userAdminService.updateStatus(TestFixtures.USER_ID, "DISABLED").getStatus()).isEqualTo("DISABLED");
		verify(userMapper).updateStatus(TestFixtures.USER_ID, "DISABLED");
	}

	@Test
	void get_throwsWhenWriteAccessDenied() {
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(false);
		when(tenantMembershipMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		assertThatThrownBy(() -> userAdminService.get(TestFixtures.USER_ID))
				.hasMessage("Not allowed to operate on this user");
	}

	@Test
	void assignRole_assignsWhenRoleExists() {
		AssignRoleRequest request = new AssignRoleRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setRoleCode("tenant.admin");
		Role role = TestFixtures.tenantAdminRole();
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "tenant.admin")).thenReturn(role);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(TestFixtures.TENANT_ID, TestFixtures.USER_ID, role.getId()))
				.thenReturn(null);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of(role));

		assertThat(userAdminService.assignRole(TestFixtures.USER_ID, request).getRoles())
				.containsExactly("tenant.admin");
		verify(userRoleMapper).insert(any());
		verify(authorization).assertCanAssignReservedRole(TestFixtures.TENANT_ID, role);
	}

	@Test
	void assignRole_rejectsSpoofedPlatformAdmin() {
		AssignRoleRequest request = new AssignRoleRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setRoleCode("platform.admin");
		Role spoof = TestFixtures.tenantAdminRole();
		spoof.setCode("platform.admin");
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "platform.admin")).thenReturn(spoof);
		doThrow(BusinessException.forbidden("platform.admin can only be assigned in the platform tenant"))
				.when(authorization)
				.assertCanAssignReservedRole(TestFixtures.TENANT_ID, spoof);

		assertThatThrownBy(() -> userAdminService.assignRole(TestFixtures.USER_ID, request))
				.hasMessage("platform.admin can only be assigned in the platform tenant");
		verify(userRoleMapper, never()).insert(any());
	}

	@Test
	void removeRole_deletesUserRole() {
		Role role = TestFixtures.tenantAdminRole();
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "tenant.admin")).thenReturn(role);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		userAdminService.removeRole(TestFixtures.USER_ID, TestFixtures.TENANT_ID, "tenant.admin", null);

		verify(userRoleMapper).delete(TestFixtures.TENANT_ID, TestFixtures.USER_ID, role.getId());
	}

	@Test
	void assignApp_rejectsImplicitMembershipForTenantAdmin() {
		AssignAppRequest request = new AssignAppRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setAppCode("desk");
		App app = sampleApp();
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID)).thenReturn(null);
		when(authorization.isPlatformAdmin()).thenReturn(false);

		assertThatThrownBy(() -> userAdminService.assignApp(TestFixtures.USER_ID, request))
				.hasMessage("User is not a member of this tenant");
		verify(userAppAssignmentMapper, never()).insert(any());
	}

	@Test
	void assignApp_platformAdminCanAddMembership() {
		AssignAppRequest request = new AssignAppRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setAppCode("desk");
		App app = sampleApp();
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID)).thenReturn(null);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID))
				.thenReturn(null);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		userAdminService.assignApp(TestFixtures.USER_ID, request);

		verify(tenantMembershipMapper).insert(any(TenantMembership.class));
		verify(userAppAssignmentMapper).insert(any(UserAppAssignment.class));
	}

	@Test
	void update_rejectsEmailChangeForTenantAdmin() {
		User user = TestFixtures.activeUser();
		UserUpdateRequest request = new UserUpdateRequest();
		request.setEmail("other@example.com");
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(false);
		when(tenantMembershipMapper.findByUserId(TestFixtures.USER_ID))
				.thenReturn(List.of(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID)));
		when(authorization.hasTenantAccess(TestFixtures.TENANT_ID)).thenReturn(true);
		doThrow(BusinessException.forbidden("Platform admin required"))
				.when(authorization).requirePlatformAdmin();

		assertThatThrownBy(() -> userAdminService.update(TestFixtures.USER_ID, request))
				.hasMessage("Platform admin required");
		verify(userMapper, never()).update(any(User.class));
	}

	@Test
	void assignApp_isIdempotentWhenAlreadyAssigned() {
		AssignAppRequest request = new AssignAppRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setAppCode("desk");
		App app = sampleApp();
		User user = TestFixtures.activeUser();
		UserAppAssignment existing = new UserAppAssignment();
		existing.setTenantId(TestFixtures.TENANT_ID);
		existing.setUserId(TestFixtures.USER_ID);
		existing.setAppId(APP_ID);
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID))
				.thenReturn(existing);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		userAdminService.assignApp(TestFixtures.USER_ID, request);

		verify(userAppAssignmentMapper, never()).insert(any());
	}

	@Test
	void removeApp_deletesAssignment() {
		App app = sampleApp();
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		userAdminService.removeApp(TestFixtures.USER_ID, TestFixtures.TENANT_ID, "desk");

		verify(userAppAssignmentMapper).delete(TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID);
		verify(principalLiveCache).invalidateProductAccess(TestFixtures.TENANT_ID, TestFixtures.USER_ID, "desk");
	}

	@Test
	void assignRole_withAppCode_resolvesAppScopedRole() {
		AssignRoleRequest request = new AssignRoleRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setRoleCode("admin");
		request.setAppCode("desk");
		App app = sampleApp();
		Role role = TestFixtures.tenantAdminRole();
		role.setCode("admin");
		role.setAppId(APP_ID);
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TestFixtures.TENANT_ID, APP_ID, "admin")).thenReturn(role);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(TestFixtures.TENANT_ID, TestFixtures.USER_ID, role.getId()))
				.thenReturn(null);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of(role));

		assertThat(userAdminService.assignRole(TestFixtures.USER_ID, request).getRoles()).containsExactly("admin");
		verify(roleMapper).findByTenantIdAndAppIdAndCode(TestFixtures.TENANT_ID, APP_ID, "admin");
	}

	@Test
	void removeRole_withAppCode_resolvesAppScopedRole() {
		App app = sampleApp();
		Role role = TestFixtures.tenantAdminRole();
		role.setCode("admin");
		role.setAppId(APP_ID);
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TestFixtures.TENANT_ID, APP_ID, "admin")).thenReturn(role);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		userAdminService.removeRole(TestFixtures.USER_ID, TestFixtures.TENANT_ID, "admin", "desk");

		verify(userRoleMapper).delete(TestFixtures.TENANT_ID, TestFixtures.USER_ID, role.getId());
	}

	@Test
	void assignApp_grantsBaseUserRoleWhenPresent() {
		AssignAppRequest request = new AssignAppRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setAppCode("desk");
		App app = sampleApp();
		Role userRole = TestFixtures.tenantAdminRole();
		userRole.setCode("user");
		userRole.setAppId(APP_ID);
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID))
				.thenReturn(null);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TestFixtures.TENANT_ID, APP_ID, "user")).thenReturn(userRole);
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(TestFixtures.TENANT_ID, TestFixtures.USER_ID, userRole.getId()))
				.thenReturn(null);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of(userRole));

		userAdminService.assignApp(TestFixtures.USER_ID, request);

		verify(userAppAssignmentMapper).insert(any(UserAppAssignment.class));
		verify(userRoleMapper).insert(any());
	}

	@Test
	void assignApp_firstTime_grantsConfiguredDefaultRoles_skippingMissing() {
		AssignAppRequest request = new AssignAppRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setAppCode("desk");
		App app = sampleApp();
		Role userRole = TestFixtures.tenantAdminRole();
		userRole.setCode("user");
		userRole.setAppId(APP_ID);
		Role extra = TestFixtures.tenantAdminRole();
		extra.setId(UUID.randomUUID());
		extra.setCode("supervisor");
		extra.setAppId(APP_ID);
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID))
				.thenReturn(null);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TestFixtures.TENANT_ID, APP_ID, "user")).thenReturn(userRole);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TestFixtures.TENANT_ID, APP_ID, "supervisor")).thenReturn(extra);
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(any(), any(), any())).thenReturn(null);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of(userRole));
		when(appDefaultRoles.configured("desk")).thenReturn(List.of("supervisor", "missing"));

		userAdminService.assignApp(TestFixtures.USER_ID, request);

		verify(userRoleMapper).insert(org.mockito.ArgumentMatchers.argThat(ur -> userRole.getId().equals(ur.getRoleId())));
		verify(userRoleMapper).insert(org.mockito.ArgumentMatchers.argThat(ur -> extra.getId().equals(ur.getRoleId())));
	}

	@Test
	void assignApp_alreadyAssigned_doesNotReapplyDefaultRoles() {
		AssignAppRequest request = new AssignAppRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setAppCode("desk");
		App app = sampleApp();
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		org.mockito.Mockito.lenient().when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		userAdminService.assignApp(TestFixtures.USER_ID, request);

		verify(appDefaultRoles, never()).configured(any());
	}

	@Test
	void removeRole_rejectsRemovingBaseUserWhileOtherAppRolesRemain() {
		App app = sampleApp();
		Role userRole = TestFixtures.tenantAdminRole();
		userRole.setCode("user");
		userRole.setAppId(APP_ID);
		Role adminRole = TestFixtures.tenantAdminRole();
		adminRole.setId(UUID.fromString("44444444-4444-4444-4444-444444444444"));
		adminRole.setCode("admin");
		adminRole.setAppId(APP_ID);
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TestFixtures.TENANT_ID, APP_ID, "user")).thenReturn(userRole);
		when(roleMapper.findByTenantIdAndUserIdForApp(TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID))
				.thenReturn(List.of(userRole, adminRole));

		assertThatThrownBy(() -> userAdminService.removeRole(TestFixtures.USER_ID, TestFixtures.TENANT_ID, "user", "desk"))
				.hasMessage("Cannot remove base user role while other app roles remain");
	}

	@Test
	void getInternal_returnsUserWhenTenantAndAppMatch() {
		App app = sampleApp();
		UserAppAssignment assignment = new UserAppAssignment();
		assignment.setTenantId(TestFixtures.TENANT_ID);
		assignment.setUserId(TestFixtures.USER_ID);
		assignment.setAppId(APP_ID);
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(
				TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID)).thenReturn(assignment);
		when(roleMapper.findByTenantIdAndUserIdForApp(
				TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID)).thenReturn(List.of());

		assertThat(userAdminService.getInternal(TestFixtures.USER_ID, TestFixtures.TENANT_ID, "desk"))
				.satisfies(response -> {
					assertThat(response.getId()).isEqualTo(TestFixtures.USER_ID);
					assertThat(response.getEmail()).isEqualTo(TestFixtures.EMAIL);
					assertThat(response.getTenantId()).isEqualTo(TestFixtures.TENANT_ID);
					assertThat(response.getApp()).isEqualTo("desk");
				});
		verify(authorization, never()).requirePlatformAdmin();
	}

	@Test
	void getInternal_rejectsMissingAppAssignment() {
		App app = sampleApp();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(
				TestFixtures.TENANT_ID, TestFixtures.USER_ID, APP_ID)).thenReturn(null);

		assertThatThrownBy(() -> userAdminService.getInternal(TestFixtures.USER_ID, TestFixtures.TENANT_ID, "desk"))
				.isInstanceOf(BusinessException.class)
				.hasMessage("User has no access to app: desk");
	}

	@Test
	void setPassword_insertsCredential() {
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(credentialMapper.findByUserIdAndType(TestFixtures.USER_ID, "PASSWORD")).thenReturn(null);
		when(passwordEncoder.encode("admin123")).thenReturn("hashed");
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		userAdminService.setPassword(TestFixtures.USER_ID, "admin123");

		verify(authorization).requirePlatformAdmin();
		verify(credentialMapper).insert(any());
	}

	@Test
	void setPassword_rejectsInvalidPasswordsAndAcceptsSimpleSixCharOrSpace() {
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());

		assertThatThrownBy(() -> userAdminService.setPassword(TestFixtures.USER_ID, "12345"))
				.isInstanceOf(BusinessException.class).hasMessageContaining("至少 6 位");
		assertThatThrownBy(() -> userAdminService.setPassword(TestFixtures.USER_ID, "a".repeat(21)))
				.isInstanceOf(BusinessException.class).hasMessageContaining("不能超过 20 位");
		assertThatThrownBy(() -> userAdminService.setPassword(TestFixtures.USER_ID, "abc\n123"))
				.isInstanceOf(BusinessException.class).hasMessageContaining("控制字符");
		verify(credentialMapper, never()).insert(any());

		when(credentialMapper.findByUserIdAndType(TestFixtures.USER_ID, "PASSWORD")).thenReturn(null);
		when(passwordEncoder.encode("abc 12")).thenReturn("hashed");
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());
		userAdminService.setPassword(TestFixtures.USER_ID, "abc 12");
		verify(credentialMapper).insert(any());
	}

	@Test
	void create_rejectsInvalidInitialPasswordBeforeInsert() {
		UserCreateRequest request = new UserCreateRequest();
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setEmail(TestFixtures.EMAIL);
		request.setDisplayName("Test User");
		request.setInitialPassword("12345");
		when(userMapper.findAllByEmailIgnoreCase(TestFixtures.EMAIL)).thenReturn(List.of());

		assertThatThrownBy(() -> userAdminService.create(request))
				.isInstanceOf(BusinessException.class).hasMessageContaining("至少 6 位");
		verify(userMapper, never()).insert(any());
	}

	private static App sampleApp() {
		App app = new App();
		app.setId(APP_ID);
		app.setTenantId(TestFixtures.TENANT_ID);
		app.setCode("desk");
		app.setName("Desk");
		app.setEnabled(true);
		return app;
	}

	@Test
	void listPage_withOrgFilter_passesFilterAndAttachesOrgUnits() {
		UUID orgId = UUID.randomUUID();
		var filter = new OrgUnitMemberService.UserOrgFilter(orgId, "/sales/%");
		UserOrgUnitResponse dept = new UserOrgUnitResponse();
		dept.setOrgUnitId(orgId);
		dept.setName("Sales");
		dept.setPath("/sales");
		when(orgUnitMemberService.resolveFilter(TestFixtures.TENANT_ID, orgId, true)).thenReturn(filter);
		when(userMapper.searchFiltered(TestFixtures.TENANT_ID, null, orgId, "/sales/%", 0, 20))
				.thenReturn(List.of(TestFixtures.activeUser()));
		when(userMapper.countFiltered(TestFixtures.TENANT_ID, null, orgId, "/sales/%")).thenReturn(1L);
		when(orgUnitMemberService.orgUnitsByUser(TestFixtures.TENANT_ID, List.of(TestFixtures.USER_ID)))
				.thenReturn(java.util.Map.of(TestFixtures.USER_ID, List.of(dept)));

		var page = userAdminService.listPage(TestFixtures.TENANT_ID, " ", orgId, true, 1, 20);

		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
		assertThat(page.getTotal()).isEqualTo(1L);
		assertThat(page.getItems()).hasSize(1);
		assertThat(page.getItems().get(0).getOrgUnits()).extracting("path").containsExactly("/sales");
	}

	@Test
	void listPage_legacyOverload_hasNoOrgFilterAndEmptyOrgUnits() {
		when(orgUnitMemberService.resolveFilter(null, null, false)).thenReturn(OrgUnitMemberService.UserOrgFilter.NONE);
		when(userMapper.searchFiltered(null, "bob", null, null, 0, 20)).thenReturn(List.of(TestFixtures.activeUser()));
		when(userMapper.countFiltered(null, "bob", null, null)).thenReturn(1L);

		var page = userAdminService.listPage(null, "bob", 1, 20);

		verify(authorization).requirePlatformAdmin();
		assertThat(page.getItems().get(0).getOrgUnits()).isEmpty();
	}

	// ---- 超管 / 系统账号保护：UserAdminService 在写库前调用 PrivilegedAccountGuard ----

	@Test
	void updateStatus_guardRefusal_preventsWrite() {
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		doThrow(new BusinessException(com.iam.common.ErrorCodes.LAST_PLATFORM_ADMIN, "last"))
				.when(privilegedAccountGuard).checkStatusChange(user, "DISABLED");

		assertThatThrownBy(() -> userAdminService.updateStatus(TestFixtures.USER_ID, "DISABLED"))
				.hasMessage("last");
		verify(userMapper, never()).updateStatus(any(), any());
	}

	@Test
	void removeRole_guardRefusal_preventsDelete() {
		Role role = TestFixtures.tenantAdminRole();
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "tenant.admin")).thenReturn(role);
		doThrow(new BusinessException(com.iam.common.ErrorCodes.SELF_PROTECTION, "self"))
				.when(privilegedAccountGuard).checkRoleRemoval(user, TestFixtures.TENANT_ID, role);

		assertThatThrownBy(() -> userAdminService.removeRole(TestFixtures.USER_ID, TestFixtures.TENANT_ID,
				"tenant.admin", null)).hasMessage("self");
		verify(userRoleMapper, never()).delete(any(), any(), any());
	}

	@Test
	void update_passesUsernameChangeFlagToGuard() {
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		UserUpdateRequest rename = new UserUpdateRequest();
		rename.setUsername("renamed");
		doThrow(new BusinessException(com.iam.common.ErrorCodes.SYSTEM_ACCOUNT_PROTECTED, "system"))
				.when(privilegedAccountGuard).checkProfileUpdate(user, true);

		assertThatThrownBy(() -> userAdminService.update(TestFixtures.USER_ID, rename)).hasMessage("system");
		verify(userMapper, never()).update(any(User.class));
	}

	@Test
	void update_sameUsername_isNotReportedAsChange() {
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());
		UserUpdateRequest same = new UserUpdateRequest();
		same.setUsername(" testuser ");

		userAdminService.update(TestFixtures.USER_ID, same);

		verify(privilegedAccountGuard).checkProfileUpdate(user, false);
	}

	@Test
	void setPassword_guardRefusal_preventsCredentialWrite() {
		User user = TestFixtures.activeUser();
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		doThrow(BusinessException.forbidden("no"))
				.when(privilegedAccountGuard).checkPasswordReset(user);

		assertThatThrownBy(() -> userAdminService.setPassword(TestFixtures.USER_ID, "Fake-Test-Pass-0000"))
				.hasMessage("no");
		verify(credentialMapper, never()).insert(any());
		verify(credentialMapper, never()).updateSecretHash(any());
	}

	@Test
	void get_exposesUserType() {
		User user = TestFixtures.activeUser();
		user.setUserType(com.iam.domain.UserTypes.SYSTEM);
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(user);
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		assertThat(userAdminService.get(TestFixtures.USER_ID).getUserType()).isEqualTo("SYSTEM");
	}
}
