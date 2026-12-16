package com.iam.service;

import com.iam.domain.Permission;
import com.iam.domain.PermissionGroup;
import com.iam.dto.PermissionGroupCreateRequest;
import com.iam.dto.PermissionGroupUpdateRequest;
import com.iam.mapper.PermissionGroupMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RolePermissionGroupMapper;
import com.iam.security.PlatformAdminAuthorization;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PermissionGroupAdminServiceTest {

	@Mock
	private PermissionGroupMapper permissionGroupMapper;
	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private RolePermissionGroupMapper rolePermissionGroupMapper;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AdminAuditService adminAuditService;

	@InjectMocks
	private PermissionGroupAdminService permissionGroupAdminService;

	@Test
	void create_rejectsDuplicateCode() {
		PermissionGroupCreateRequest request = new PermissionGroupCreateRequest();
		request.setCode("desk.basic");
		request.setName("Basic");
		when(permissionGroupMapper.findByCode("desk.basic")).thenReturn(new PermissionGroup());

		assertThatThrownBy(() -> permissionGroupAdminService.create(request))
				.hasMessage("Permission group code already exists");
	}

	@Test
	void create_insertsGroupAndItems() {
		PermissionGroupCreateRequest request = new PermissionGroupCreateRequest();
		request.setCode("desk.basic");
		request.setName("Basic");
		request.setPermissionCodes(List.of("desk.hotel.menu"));
		PermissionGroup created = new PermissionGroup();
		created.setId(UUID.randomUUID());
		created.setCode("desk.basic");
		Permission permission = new Permission();
		permission.setId(UUID.randomUUID());
		permission.setCode("desk.hotel.menu");
		permission.setKind("MENU");
		when(permissionGroupMapper.findByCode("desk.basic")).thenReturn(null);
		when(permissionGroupMapper.findById(any())).thenReturn(created);
		when(permissionMapper.findByCode("desk.hotel.menu")).thenReturn(permission);
		when(permissionGroupMapper.findPermissionsByGroupId(any())).thenReturn(List.of());

		assertThat(permissionGroupAdminService.create(request).getCode()).isEqualTo("desk.basic");
		verify(permissionGroupMapper).insert(any(PermissionGroup.class));
		verify(permissionGroupMapper).insertItem(any(), eq(permission.getId()));
	}

	@Test
	void create_rejectsPrivilegedScope() {
		PermissionGroupCreateRequest request = new PermissionGroupCreateRequest();
		request.setCode("ai.ops");
		request.setName("Ops");
		request.setPermissionCodes(List.of("ai.workflow.invoke"));
		Permission permission = new Permission();
		permission.setId(UUID.randomUUID());
		permission.setCode("ai.workflow.invoke");
		when(permissionGroupMapper.findByCode("ai.ops")).thenReturn(null);
		when(permissionGroupMapper.findPermissionsByGroupId(any())).thenReturn(List.of());
		when(permissionMapper.findByCode("ai.workflow.invoke")).thenReturn(permission);

		assertThatThrownBy(() -> permissionGroupAdminService.create(request))
				.hasMessageContaining("cannot be added to a permission group");
		verify(permissionGroupMapper, never()).insertItem(any(), any());
	}

	@Test
	void create_rejectsNewApiCodes() {
		PermissionGroupCreateRequest request = new PermissionGroupCreateRequest();
		request.setCode("notes.pack");
		request.setName("Pack");
		request.setPermissionCodes(List.of("notes.app.access"));
		Permission permission = new Permission();
		permission.setId(UUID.randomUUID());
		permission.setCode("notes.app.access");
		permission.setKind("API");
		when(permissionGroupMapper.findByCode("notes.pack")).thenReturn(null);
		when(permissionMapper.findByCode("notes.app.access")).thenReturn(permission);
		when(permissionGroupMapper.findPermissionsByGroupId(any())).thenReturn(List.of());

		assertThatThrownBy(() -> permissionGroupAdminService.create(request))
				.hasMessageContaining("不能新加");
		verify(permissionGroupMapper, never()).insertItem(any(), any());
	}

	@Test
	void update_preservesExistingApiCodes() {
		UUID id = UUID.randomUUID();
		PermissionGroup group = new PermissionGroup();
		group.setId(id);
		group.setCode("desk.basic");
		group.setName("Basic");
		Permission api = new Permission();
		api.setId(UUID.randomUUID());
		api.setCode("desk.app.access");
		api.setKind("API");
		PermissionGroupUpdateRequest request = new PermissionGroupUpdateRequest();
		request.setPermissionCodes(List.of("desk.app.access"));
		when(permissionGroupMapper.findById(id)).thenReturn(group);
		when(permissionGroupMapper.findPermissionsByGroupId(id))
				.thenReturn(List.of(api))
				.thenReturn(List.of(api));
		when(permissionMapper.findByCode("desk.app.access")).thenReturn(api);

		permissionGroupAdminService.update(id, request);

		verify(permissionGroupMapper).insertItem(id, api.getId());
	}

	@Test
	void update_preservesApiEvenWhenRequestOmitsThem() {
		UUID id = UUID.randomUUID();
		PermissionGroup group = new PermissionGroup();
		group.setId(id);
		group.setCode("desk.basic");
		group.setName("Basic");
		Permission api = new Permission();
		api.setId(UUID.randomUUID());
		api.setCode("desk.app.access");
		api.setKind("API");
		Permission menu = new Permission();
		menu.setId(UUID.randomUUID());
		menu.setCode("notes.home.menu");
		menu.setKind("MENU");
		PermissionGroupUpdateRequest request = new PermissionGroupUpdateRequest();
		// 模拟控制台只提交 MENU/BUTTON
		request.setPermissionCodes(List.of("notes.home.menu"));
		when(permissionGroupMapper.findById(id)).thenReturn(group);
		when(permissionGroupMapper.findPermissionsByGroupId(id))
				.thenReturn(List.of(api))
				.thenReturn(List.of(api, menu));
		when(permissionMapper.findByCode("notes.home.menu")).thenReturn(menu);

		permissionGroupAdminService.update(id, request);

		verify(permissionGroupMapper).insertItem(id, menu.getId());
		verify(permissionGroupMapper).insertItem(id, api.getId());
	}

	@Test
	void delete_unbindsRolesThenRemovesGroup() {
		UUID id = UUID.randomUUID();
		PermissionGroup group = new PermissionGroup();
		group.setId(id);
		group.setCode("notes.basic");
		group.setName("Basic");
		when(permissionGroupMapper.findById(id)).thenReturn(group);
		when(permissionGroupMapper.findPermissionsByGroupId(id)).thenReturn(List.of());
		when(rolePermissionGroupMapper.findRoleCodesByGroupId(id)).thenReturn(List.of("member", "leader"));
		when(rolePermissionGroupMapper.deleteByGroupId(id)).thenReturn(2);

		permissionGroupAdminService.delete(id);

		verify(authorization).requirePlatformAdmin();
		verify(rolePermissionGroupMapper).deleteByGroupId(id);
		verify(permissionGroupMapper).deleteById(id);
		verify(adminAuditService).record(eq("permission_groups"), eq(id), eq(AdminAuditService.DELETE), any(), any());
	}

	@Test
	void delete_missingGroup_throwsNotFound() {
		UUID id = UUID.randomUUID();
		when(permissionGroupMapper.findById(id)).thenReturn(null);

		assertThatThrownBy(() -> permissionGroupAdminService.delete(id))
				.hasMessage("Permission group not found");
		verify(permissionGroupMapper, never()).deleteById(any());
	}

	@Test
	void create_allowsNonPrivilegedScopeAndRejectsMachineOnlyScope() {
		PermissionGroupCreateRequest req = new PermissionGroupCreateRequest();
		req.setCode("ai.chat.basic");
		req.setName("AI 对话包");
		req.setPermissionCodes(List.of("ai.chat"));

		Permission chatScope = new Permission();
		chatScope.setId(UUID.randomUUID());
		chatScope.setCode("ai.chat");
		chatScope.setKind("SCOPE");
		chatScope.setPrivilegedMachineOnly(false);

		PermissionGroup created = new PermissionGroup();
		created.setId(UUID.randomUUID());
		created.setCode("ai.chat.basic");
		when(permissionGroupMapper.findByCode("ai.chat.basic")).thenReturn(null);
		when(permissionMapper.findByCode("ai.chat")).thenReturn(chatScope);
		when(permissionGroupMapper.findPermissionsByGroupId(any()))
				.thenReturn(List.of())
				.thenReturn(List.of(chatScope));
		when(permissionGroupMapper.findById(any())).thenReturn(created);

		assertThat(permissionGroupAdminService.create(req).getPermissionCodes()).containsExactly("ai.chat");

		Permission customPriv = new Permission();
		customPriv.setId(UUID.randomUUID());
		customPriv.setCode("mcp.admin.exec");
		customPriv.setKind("SCOPE");
		customPriv.setPrivilegedMachineOnly(true);

		PermissionGroupCreateRequest privReq = new PermissionGroupCreateRequest();
		privReq.setCode("ai.priv");
		privReq.setName("Priv");
		privReq.setPermissionCodes(List.of("mcp.admin.exec"));
		when(permissionGroupMapper.findByCode("ai.priv")).thenReturn(null);
		when(permissionMapper.findByCode("mcp.admin.exec")).thenReturn(customPriv);

		assertThatThrownBy(() -> permissionGroupAdminService.create(privReq))
				.hasMessageContaining("cannot be added to a permission group");
	}
}
