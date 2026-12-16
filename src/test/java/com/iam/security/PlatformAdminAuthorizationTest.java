package com.iam.security;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.support.AuthContextTestSupport;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PlatformAdminAuthorizationTest {

	private static final UUID PLATFORM_TENANT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

	@Mock
	private RoleMapper roleMapper;
	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;

	@InjectMocks
	private PlatformAdminAuthorization authorization;

	@AfterEach
	void tearDown() {
		AuthContextTestSupport.clear();
	}

	@Test
	void isPlatformAdmin_readsBindingInPlatformTenant() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		stubPlatformAdminBinding();

		assertThat(authorization.isPlatformAdmin()).isTrue();
	}

	@Test
	void isPlatformAdmin_ignoresJwtRoleWithoutPlatformBinding() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID,
				List.of(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN), TestFixtures.TENANT_ID);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(platformTenant());
		when(tenantMembershipMapper.findByTenantIdAndUserId(PLATFORM_TENANT_ID, TestFixtures.USER_ID)).thenReturn(null);

		assertThat(authorization.isPlatformAdmin()).isFalse();
	}

	@Test
	void isPlatformAdmin_rejectsSameCodeInBusinessTenant() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID,
				List.of(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN), TestFixtures.TENANT_ID);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(platformTenant());
		when(tenantMembershipMapper.findByTenantIdAndUserId(PLATFORM_TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(PLATFORM_TENANT_ID, TestFixtures.USER_ID));
		when(roleMapper.findByTenantIdAndUserId(PLATFORM_TENANT_ID, TestFixtures.USER_ID)).thenReturn(List.of());

		assertThat(authorization.isPlatformAdmin()).isFalse();
	}

	@Test
	void isPlatformAdmin_rejectsAppScopedPlatformAdmin() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		Role spoof = platformAdminRole();
		spoof.setAppId(UUID.randomUUID());
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(platformTenant());
		when(tenantMembershipMapper.findByTenantIdAndUserId(PLATFORM_TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(PLATFORM_TENANT_ID, TestFixtures.USER_ID));
		when(roleMapper.findByTenantIdAndUserId(PLATFORM_TENANT_ID, TestFixtures.USER_ID)).thenReturn(List.of(spoof));

		assertThat(authorization.isPlatformAdmin()).isFalse();
	}

	@Test
	void isPlatformAdmin_rejectsDisabledMembership() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		TenantMembership membership = TestFixtures.membership(PLATFORM_TENANT_ID, TestFixtures.USER_ID);
		membership.setStatus("DISABLED");
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(platformTenant());
		when(tenantMembershipMapper.findByTenantIdAndUserId(PLATFORM_TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(membership);

		assertThat(authorization.isPlatformAdmin()).isFalse();
	}

	@Test
	void requirePlatformAdmin_throwsWhenMissingRole() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of("tenant.admin"), null);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(platformTenant());
		when(tenantMembershipMapper.findByTenantIdAndUserId(PLATFORM_TENANT_ID, TestFixtures.USER_ID)).thenReturn(null);

		assertThatThrownBy(authorization::requirePlatformAdmin)
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.FORBIDDEN));
	}

	@Test
	void hasTenantAccess_allowsPlatformAdminForAnyTenant() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		stubPlatformAdminBinding();

		assertThat(authorization.hasTenantAccess(UUID.randomUUID())).isTrue();
	}

	@Test
	void hasTenantAccess_allowsTenantAdminFromDatabase() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);
		stubActiveBusinessTenantAndMembership(TestFixtures.TENANT_ID, TestFixtures.USER_ID);
		Role role = TestFixtures.tenantAdminRole();
		when(roleMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID)).thenReturn(List.of(role));

		assertThat(authorization.hasTenantAccess(TestFixtures.TENANT_ID)).isTrue();
	}

	@Test
	void hasTenantAccess_rejectsDisabledMembershipOrDisabledTenant() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);

		Tenant disabledTenant = TestFixtures.tenant();
		disabledTenant.setStatus("DISABLED");
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(disabledTenant);
		assertThat(authorization.hasTenantAccess(TestFixtures.TENANT_ID)).isFalse();

		Tenant activeTenant = TestFixtures.tenant();
		activeTenant.setStatus("ACTIVE");
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(activeTenant);
		TenantMembership disabledMembership = TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID);
		disabledMembership.setStatus("DISABLED");
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(disabledMembership);
		assertThat(authorization.hasTenantAccess(TestFixtures.TENANT_ID)).isFalse();
	}

	@Test
	void requireTenantAccess_throwsWhenTenantIdMissing() {
		assertThatThrownBy(() -> authorization.requireTenantAccess(null))
				.hasMessage("tenantId is required");
	}

	@Test
	void requireTenantAccess_throwsUnauthorizedWhenNotLoggedIn() {
		assertThatThrownBy(() -> authorization.requireTenantAccess(TestFixtures.TENANT_ID))
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED));
	}

	@Test
	void requireTenantAccess_throwsForbiddenWhenAccessDenied() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);
		stubActiveBusinessTenantAndMembership(TestFixtures.TENANT_ID, TestFixtures.USER_ID);
		when(roleMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID)).thenReturn(List.of());

		assertThatThrownBy(() -> authorization.requireTenantAccess(TestFixtures.TENANT_ID))
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.FORBIDDEN));
	}

	@Test
	void requirePlatformAdmin_succeedsWhenBindingPresent() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		stubPlatformAdminBinding();

		authorization.requirePlatformAdmin();
	}

	@Test
	void hasTenantAccess_returnsFalseWhenNotLoggedIn() {
		assertThat(authorization.hasTenantAccess(TestFixtures.TENANT_ID)).isFalse();
	}

	@Test
	void assertCanManageReservedRole_allowsCustomCode() {
		authorization.assertCanManageReservedRole(TestFixtures.TENANT_ID, "viewer", null);
	}

	@Test
	void assertCanManageReservedRole_rejectsTenantAdminCaller() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of("tenant.admin"), TestFixtures.TENANT_ID);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);

		assertThatThrownBy(() -> authorization.assertCanManageReservedRole(
				TestFixtures.TENANT_ID, PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN, null))
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.FORBIDDEN));
	}

	@Test
	void assertCanManageReservedRole_rejectsPlatformAdminOutsidePlatformTenant() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		stubPlatformAdminBinding();

		assertThatThrownBy(() -> authorization.assertCanManageReservedRole(
				TestFixtures.TENANT_ID, PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN, null))
				.hasMessage("platform.admin is limited to the platform tenant");
	}

	@Test
	void assertCanManageReservedRole_rejectsAppScopedReservedCode() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		stubPlatformAdminBinding();

		assertThatThrownBy(() -> authorization.assertCanManageReservedRole(
				PLATFORM_TENANT_ID, PlatformAdminAuthorization.ROLE_TENANT_ADMIN, UUID.randomUUID()))
				.hasMessage("Reserved role codes cannot be app-scoped");
	}

	@Test
	void assertCanAssignReservedRole_rejectsPlatformAdminInBusinessTenant() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), null);
		stubPlatformAdminBinding();
		Role spoof = platformAdminRole();
		spoof.setTenantId(TestFixtures.TENANT_ID);

		assertThatThrownBy(() -> authorization.assertCanAssignReservedRole(TestFixtures.TENANT_ID, spoof))
				.hasMessage("platform.admin can only be assigned in the platform tenant");
	}


	@Test
	void isUserConsoleAdmin_trueForPlatformAdmin() {
		stubPlatformAdminBinding();

		assertThat(authorization.isUserConsoleAdmin(TestFixtures.USER_ID)).isTrue();
	}

	@Test
	void isUserConsoleAdmin_trueForTenantAdminInAnyTenant() {
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);
		stubActiveBusinessTenantAndMembership(TestFixtures.TENANT_ID, TestFixtures.USER_ID);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of(TestFixtures.tenantAdminRole()));

		assertThat(authorization.isUserConsoleAdmin(TestFixtures.USER_ID)).isTrue();
	}

	@Test
	void isUserConsoleAdmin_falseWhenTenantMembershipDisabled() {
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);
		Tenant activeTenant = TestFixtures.tenant();
		activeTenant.setStatus("ACTIVE");
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(activeTenant);
		TenantMembership disabled = TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID);
		disabled.setStatus("DISABLED");
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(disabled);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of(TestFixtures.tenantAdminRole()));

		assertThat(authorization.isUserConsoleAdmin(TestFixtures.USER_ID)).isFalse();
	}

	@Test
	void isUserConsoleAdmin_falseForAppRolesOnly() {
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);
		Role appRole = TestFixtures.tenantAdminRole();
		appRole.setAppId(UUID.randomUUID());
		Role notesRole = TestFixtures.tenantAdminRole();
		notesRole.setCode("field_rep");
		notesRole.setAppId(UUID.randomUUID());
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of(appRole, notesRole));

		assertThat(authorization.isUserConsoleAdmin(TestFixtures.USER_ID)).isFalse();
		assertThat(authorization.isUserConsoleAdmin(null)).isFalse();
	}

	@Test
	void requireConsoleAdmin_401WhenAnonymous_403WhenPlainUser() {
		assertThatThrownBy(authorization::requireConsoleAdmin)
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED));

		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), TestFixtures.TENANT_ID);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of());

		assertThatThrownBy(authorization::requireConsoleAdmin)
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.FORBIDDEN));
	}

	@Test
	void requireConsoleAdmin_passesForTenantAdmin() {
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of(), TestFixtures.TENANT_ID);
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(null);
		stubActiveBusinessTenantAndMembership(TestFixtures.TENANT_ID, TestFixtures.USER_ID);
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of(TestFixtures.tenantAdminRole()));

		authorization.requireConsoleAdmin();
	}

	private void stubActiveBusinessTenantAndMembership(UUID tenantId, UUID userId) {
		Tenant tenant = TestFixtures.tenant();
		tenant.setId(tenantId);
		tenant.setStatus("ACTIVE");
		when(tenantMapper.findById(tenantId)).thenReturn(tenant);
		when(tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId))
				.thenReturn(TestFixtures.membership(tenantId, userId));
	}

	private void stubPlatformAdminBinding() {
		when(tenantMapper.findByCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE)).thenReturn(platformTenant());
		when(tenantMembershipMapper.findByTenantIdAndUserId(PLATFORM_TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(PLATFORM_TENANT_ID, TestFixtures.USER_ID));
		when(roleMapper.findByTenantIdAndUserId(PLATFORM_TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(List.of(platformAdminRole()));
	}

	private static Tenant platformTenant() {
		Tenant tenant = new Tenant();
		tenant.setId(PLATFORM_TENANT_ID);
		tenant.setCode(PlatformAdminAuthorization.PLATFORM_TENANT_CODE);
		tenant.setName("Platform");
		tenant.setStatus("ACTIVE");
		return tenant;
	}

	private static Role platformAdminRole() {
		Role role = new Role();
		role.setId(UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"));
		role.setTenantId(PLATFORM_TENANT_ID);
		role.setCode(PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN);
		role.setName("Platform Admin");
		role.setDataScope("TENANT");
		return role;
	}

	@Test
	void isUserPlatformAdmin_checksGivenUserNotCurrentOperator() {
		AuthContextTestSupport.bindUser(UUID.randomUUID(), List.of(), null);
		stubPlatformAdminBinding();

		assertThat(authorization.isUserPlatformAdmin(TestFixtures.USER_ID)).isTrue();
		assertThat(authorization.isUserPlatformAdmin(null)).isFalse();
	}
}
