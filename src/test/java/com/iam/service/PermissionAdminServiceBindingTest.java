package com.iam.service;

import com.iam.domain.Permission;
import com.iam.dto.AssignApiBindingsRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.FeatureApiBindingMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PermissionAdminServiceBindingTest {

	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private FeatureApiBindingMapper featureApiBindingMapper;
	@Mock
	private AppMapper appMapper;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AdminAuditService adminAuditService;

	@InjectMocks
	private PermissionAdminService permissionAdminService;

	@Test
	void replaceApiBindings_bindsApisToMenu() {
		Permission menu = TestFixtures.permission("notes.tasks.task.menu");
		menu.setKind("MENU");
		menu.setAppCode("notes");
		Permission api = TestFixtures.permission("notes.app.access");
		api.setKind("API");
		api.setAppCode("notes");
		AssignApiBindingsRequest request = new AssignApiBindingsRequest();
		request.setApiPermissionCodes(List.of("notes.app.access"));
		when(permissionMapper.findById(menu.getId())).thenReturn(menu);
		when(featureApiBindingMapper.findApisBySourceId(menu.getId())).thenReturn(List.of());
		when(permissionMapper.findByCode("notes.app.access")).thenReturn(api);

		assertThat(permissionAdminService.replaceApiBindings(menu.getId(), request).getApiBindingCodes())
				.containsExactly("notes.app.access");
		verify(featureApiBindingMapper).deleteBySourceId(menu.getId());
		verify(featureApiBindingMapper).insert(menu.getId(), api.getId());
		verify(authorization).requirePlatformAdmin();
	}

	@Test
	void replaceApiBindings_allowsGlobalApi() {
		Permission menu = TestFixtures.permission("notes.tasks.task.menu");
		menu.setKind("MENU");
		menu.setAppCode("notes");
		Permission api = TestFixtures.permission("shared.ping");
		api.setKind("API");
		api.setAppCode(null);
		AssignApiBindingsRequest request = new AssignApiBindingsRequest();
		request.setApiPermissionCodes(List.of("shared.ping"));
		when(permissionMapper.findById(menu.getId())).thenReturn(menu);
		when(featureApiBindingMapper.findApisBySourceId(menu.getId())).thenReturn(List.of());
		when(permissionMapper.findByCode("shared.ping")).thenReturn(api);

		assertThat(permissionAdminService.replaceApiBindings(menu.getId(), request).getApiBindingCodes())
				.containsExactly("shared.ping");
	}

	@Test
	void replaceApiBindings_rejectsCrossAppApi() {
		Permission menu = TestFixtures.permission("notes.tasks.task.menu");
		menu.setKind("MENU");
		menu.setAppCode("notes");
		Permission api = TestFixtures.permission("desk.app.access");
		api.setKind("API");
		api.setAppCode("desk");
		AssignApiBindingsRequest request = new AssignApiBindingsRequest();
		request.setApiPermissionCodes(List.of("desk.app.access"));
		when(permissionMapper.findById(menu.getId())).thenReturn(menu);
		when(featureApiBindingMapper.findApisBySourceId(menu.getId())).thenReturn(List.of());
		when(permissionMapper.findByCode("desk.app.access")).thenReturn(api);

		assertThatThrownBy(() -> permissionAdminService.replaceApiBindings(menu.getId(), request))
				.hasMessageContaining("只能绑定同应用或全局 API");
		verify(featureApiBindingMapper, never()).insert(any(), any());
	}

	@Test
	void replaceApiBindings_rejectsApiSource() {
		Permission api = TestFixtures.permission("notes.app.access");
		api.setKind("API");
		when(permissionMapper.findById(api.getId())).thenReturn(api);

		assertThatThrownBy(() -> permissionAdminService.replaceApiBindings(api.getId(), new AssignApiBindingsRequest()))
				.hasMessageContaining("只有 MENU/BUTTON");
		verify(featureApiBindingMapper, never()).insert(any(), any());
	}
}
