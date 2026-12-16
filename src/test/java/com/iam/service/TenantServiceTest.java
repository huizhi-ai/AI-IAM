package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.dto.TenantCreateRequest;
import com.iam.dto.TenantUpdateRequest;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.security.PlatformAdminAuthorization;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantServiceTest {

	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private RoleMapper roleMapper;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private com.iam.security.PrincipalLiveCache principalLiveCache;
	@Mock
	private AdminAuditService adminAuditService;

	@InjectMocks
	private TenantService tenantService;

	@AfterEach
	void tearDown() {
		AuthContextTestSupport.clear();
	}

	@Test
	void list_requiresPlatformAdmin() {
		Tenant tenant = TestFixtures.tenant();
		when(tenantMapper.findAll()).thenReturn(List.of(tenant));

		assertThat(tenantService.list()).hasSize(1);
		verify(authorization).requirePlatformAdmin();
	}

	@Test
	void listAccessible_platformAdminSeesAll() {
		Tenant tenant = TestFixtures.tenant();
		when(authorization.isPlatformAdmin()).thenReturn(true);
		when(tenantMapper.findAll()).thenReturn(List.of(tenant));

		assertThat(tenantService.listAccessible()).hasSize(1);
	}

	@Test
	void listAccessible_tenantAdminSeesOnlyManagedTenants() {
		when(authorization.isPlatformAdmin()).thenReturn(false);
		AuthContextTestSupport.bindUser(TestFixtures.USER_ID, List.of("tenant.admin"), TestFixtures.TENANT_ID);
		Role tenantAdmin = TestFixtures.tenantAdminRole();
		Role appRole = TestFixtures.tenantAdminRole();
		appRole.setId(UUID.randomUUID());
		appRole.setAppId(UUID.randomUUID());
		appRole.setCode("leader");
		Tenant tenant = TestFixtures.tenant();
		when(roleMapper.findByUserId(TestFixtures.USER_ID)).thenReturn(List.of(tenantAdmin, appRole));
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(tenant);

		assertThat(tenantService.listAccessible())
				.extracting(t -> t.getId())
				.containsExactly(TestFixtures.TENANT_ID);
	}

	@Test
	void create_rejectsDuplicateCode() {
		TenantCreateRequest request = new TenantCreateRequest();
		request.setCode("acme");
		request.setName("Acme");
		when(tenantMapper.findByCode("acme")).thenReturn(new Tenant());

		assertThatThrownBy(() -> tenantService.create(request))
				.hasMessage("Tenant code already exists");
	}

	@Test
	void create_insertsTenant() {
		TenantCreateRequest request = new TenantCreateRequest();
		request.setCode("acme");
		request.setName("Acme");
		Tenant created = TestFixtures.tenant();
		when(tenantMapper.findByCode("acme")).thenReturn(null);
		when(tenantMapper.findById(any())).thenReturn(created);
		when(roleMapper.findByTenantIdAndCode(any(), eq(PlatformAdminAuthorization.ROLE_TENANT_ADMIN))).thenReturn(null);

		assertThat(tenantService.create(request).getCode()).isEqualTo("acme");
		verify(tenantMapper).insert(any(Tenant.class));
		verify(roleMapper).insert(any(Role.class));
	}

	@Test
	void get_requiresTenantAccess() {
		Tenant tenant = TestFixtures.tenant();
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(tenant);

		assertThat(tenantService.get(TestFixtures.TENANT_ID).getName()).isEqualTo("Acme");
		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
	}

	@Test
	void updateStatus_rejectsInvalidStatus() {
		assertThatThrownBy(() -> tenantService.updateStatus(TestFixtures.TENANT_ID, "INVALID"))
				.hasMessage("status must be ACTIVE or DISABLED");
	}

	@Test
	void requireTenant_throwsWhenMissing() {
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(null);

		assertThatThrownBy(() -> tenantService.requireTenant(TestFixtures.TENANT_ID))
				.hasMessage("Tenant not found");
	}

	@Test
	void requireActiveTenant_returnsActiveTenant() {
		Tenant tenant = TestFixtures.tenant();
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(tenant);

		assertThat(tenantService.requireActiveTenant(TestFixtures.TENANT_ID)).isSameAs(tenant);
	}

	@Test
	void requireActiveTenant_throwsNotFoundWhenMissing() {
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(null);

		assertThatThrownBy(() -> tenantService.requireActiveTenant(TestFixtures.TENANT_ID))
				.isInstanceOf(BusinessException.class)
				.hasMessage("Tenant not found");
	}

	@Test
	void requireActiveTenant_throwsForbiddenWhenDisabled() {
		Tenant tenant = TestFixtures.tenant();
		tenant.setStatus("DISABLED");
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(tenant);

		assertThatThrownBy(() -> tenantService.requireActiveTenant(TestFixtures.TENANT_ID))
				.isInstanceOfSatisfying(BusinessException.class, ex -> {
					assertThat(ex.getMessage()).isEqualTo("Tenant is disabled");
					assertThat(ex.getCode()).isEqualTo(40300);
				});
	}

	@Test
	void update_rejectsDuplicateCodeOnRename() {
		Tenant tenant = TestFixtures.tenant();
		Tenant other = TestFixtures.tenant();
		other.setId(UUID.randomUUID());
		other.setCode("new-code");
		TenantUpdateRequest request = new TenantUpdateRequest();
		request.setCode("new-code");
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(tenant);
		when(tenantMapper.findByCode("new-code")).thenReturn(other);

		assertThatThrownBy(() -> tenantService.update(TestFixtures.TENANT_ID, request))
				.hasMessage("Tenant code already exists");
	}

	@Test
	void update_updatesName() {
		Tenant tenant = TestFixtures.tenant();
		Tenant updated = TestFixtures.tenant();
		updated.setName("New Acme");
		TenantUpdateRequest request = new TenantUpdateRequest();
		request.setName("New Acme");
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(tenant, updated);

		assertThat(tenantService.update(TestFixtures.TENANT_ID, request).getName()).isEqualTo("New Acme");
		verify(authorization).requirePlatformAdmin();
		verify(tenantMapper).update(tenant);
	}

	@Test
	void updateStatus_updatesToDisabled() {
		Tenant tenant = TestFixtures.tenant();
		tenant.setStatus("DISABLED");
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(tenant);

		assertThat(tenantService.updateStatus(TestFixtures.TENANT_ID, "DISABLED").getStatus()).isEqualTo("DISABLED");
		verify(authorization).requirePlatformAdmin();
		verify(tenantMapper).updateStatus(TestFixtures.TENANT_ID, "DISABLED");
	}

	@Test
	void requireValidStatus_acceptsActiveAndDisabled() {
		TenantService.requireValidStatus("ACTIVE");
		TenantService.requireValidStatus("DISABLED");
	}

	@Test
	void create_requiresPlatformAdmin() {
		TenantCreateRequest request = new TenantCreateRequest();
		request.setCode("acme");
		request.setName("Acme");
		when(tenantMapper.findByCode("acme")).thenReturn(null);
		when(tenantMapper.findById(any())).thenReturn(TestFixtures.tenant());

		tenantService.create(request);

		verify(authorization).requirePlatformAdmin();
	}

	@Test
	void updateStatus_refusesDisablingPlatformTenant() {
		Tenant platform = TestFixtures.tenant();
		platform.setCode("platform");
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(platform);

		assertThatThrownBy(() -> tenantService.updateStatus(TestFixtures.TENANT_ID, "DISABLED"))
				.isInstanceOf(com.iam.common.BusinessException.class)
				.hasMessageContaining("不能停用")
				.satisfies(ex -> assertThat(((com.iam.common.BusinessException) ex).getCode())
						.isEqualTo(com.iam.common.ErrorCodes.LAST_PLATFORM_ADMIN));
		verify(tenantMapper, org.mockito.Mockito.never()).updateStatus(any(), any());
	}
}
