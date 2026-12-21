package com.iam.service;

import com.iam.domain.App;
import com.iam.dto.AppCreateRequest;
import com.iam.dto.AppUpdateRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AppAdminServiceTest {

	private static final UUID APP_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

	@Mock
	private AppMapper appMapper;
	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private TenantService tenantService;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AdminAuditService adminAuditService;
	@Mock
	private com.iam.security.PrincipalLiveCache principalLiveCache;

	@InjectMocks
	private AppAdminService appAdminService;

	@Test
	void list_returnsAppsForTenant() {
		App app = sampleApp();
		when(appMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of(app));

		assertThat(appAdminService.list(TestFixtures.TENANT_ID)).hasSize(1);
		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
		verify(tenantService).requireTenant(TestFixtures.TENANT_ID);
	}

	@Test
	void create_rejectsDuplicateCode() {
		AppCreateRequest request = baseCreateRequest();
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "desk")).thenReturn(new App());

		assertThatThrownBy(() -> appAdminService.create(TestFixtures.TENANT_ID, request))
				.hasMessage("App code already exists");
		verify(appMapper, never()).insert(any());
	}

	@Test
	void create_insertsAppWithDefaults() {
		AppCreateRequest request = baseCreateRequest();
		App created = sampleApp();
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "desk")).thenReturn(null);
		when(appMapper.findById(any())).thenReturn(created);

		assertThat(appAdminService.create(TestFixtures.TENANT_ID, request).getCode()).isEqualTo("desk");

		ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
		verify(appMapper).insert(captor.capture());
		assertThat(captor.getValue().getSortOrder()).isZero();
		assertThat(captor.getValue().getEnabled()).isTrue();
		verify(authorization).requirePlatformAdmin();
		verify(tenantService).requireTenant(TestFixtures.TENANT_ID);
	}

	@Test
	void update_throwsWhenAppNotFound() {
		when(appMapper.findById(APP_ID)).thenReturn(null);

		assertThatThrownBy(() -> appAdminService.update(
				TestFixtures.TENANT_ID, APP_ID, new AppUpdateRequest()))
				.hasMessage("App not found");
	}

	@Test
	void update_updatesAppFields() {
		App existing = sampleApp();
		AppUpdateRequest request = new AppUpdateRequest();
		request.setName("Updated App");
		request.setEnabled(false);
		when(appMapper.findById(APP_ID)).thenReturn(existing);

		appAdminService.update(TestFixtures.TENANT_ID, APP_ID, request);

		ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
		verify(appMapper).update(captor.capture());
		assertThat(captor.getValue().getName()).isEqualTo("Updated App");
		assertThat(captor.getValue().getEnabled()).isFalse();
		verify(principalLiveCache).invalidateProductAccess(TestFixtures.TENANT_ID, null, "desk");
	}

	@Test
	void requireAppInTenant_throwsWhenMissing() {
		when(appMapper.findById(APP_ID)).thenReturn(null);

		assertThatThrownBy(() -> appAdminService.requireAppInTenant(APP_ID, TestFixtures.TENANT_ID))
				.hasMessage("App not found");
	}

	@Test
	void requireEnabledAppByCode_throwsWhenDisabled() {
		App app = sampleApp();
		app.setEnabled(false);
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);

		assertThatThrownBy(() -> appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "desk"))
				.hasMessage("当前租户未开通该应用");
	}

	@Test
	void requireAppInTenantByCode_returnsApp() {
		App app = sampleApp();
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);

		assertThat(appAdminService.requireAppInTenantByCode(TestFixtures.TENANT_ID, "desk").getCode())
				.isEqualTo("desk");
	}

	@Test
	void update_rejectsDuplicateCodeOnRename() {
		App existing = sampleApp();
		App other = sampleApp();
		other.setId(UUID.randomUUID());
		other.setCode("notes");
		AppUpdateRequest request = new AppUpdateRequest();
		request.setCode("notes");
		when(appMapper.findById(APP_ID)).thenReturn(existing);
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "notes")).thenReturn(other);

		assertThatThrownBy(() -> appAdminService.update(TestFixtures.TENANT_ID, APP_ID, request))
				.hasMessage("App code already exists");
	}

	@Test
	void update_rejectsRenameWhenPermissionsOwned() {
		App existing = sampleApp();
		AppUpdateRequest request = new AppUpdateRequest();
		request.setCode("desk2");
		when(appMapper.findById(APP_ID)).thenReturn(existing);
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "desk2")).thenReturn(null);
		when(permissionMapper.countByAppCode("desk")).thenReturn(3L);

		assertThatThrownBy(() -> appAdminService.update(TestFixtures.TENANT_ID, APP_ID, request))
				.hasMessageContaining("已有 3 个权限码归属");
		verify(appMapper, never()).update(any());
	}

	private static AppCreateRequest baseCreateRequest() {
		AppCreateRequest request = new AppCreateRequest();
		request.setCode("desk");
		request.setName("Desk");
		return request;
	}

	private static App sampleApp() {
		App app = new App();
		app.setId(APP_ID);
		app.setTenantId(TestFixtures.TENANT_ID);
		app.setCode("desk");
		app.setName("Desk");
		app.setSortOrder(0);
		app.setEnabled(true);
		return app;
	}
}
