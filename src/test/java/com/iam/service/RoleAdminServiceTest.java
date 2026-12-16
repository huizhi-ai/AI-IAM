package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.PermissionGroup;
import com.iam.dto.AssignPermissionGroupsRequest;
import com.iam.dto.AssignPermissionsRequest;
import com.iam.dto.RoleCreateRequest;
import com.iam.dto.RoleUpdateRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.PermissionGroupMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.RolePermissionGroupMapper;
import com.iam.mapper.RolePermissionMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.TestFixtures;
import com.iam.support.AuthContextTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RoleAdminServiceTest {

	private static final UUID APP_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

	@Mock
	private RoleMapper roleMapper;
	@Mock
	private AppMapper appMapper;
	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private RolePermissionMapper rolePermissionMapper;
	@Mock
	private PermissionGroupMapper permissionGroupMapper;
	@Mock
	private RolePermissionGroupMapper rolePermissionGroupMapper;
	@Mock
	private AppAdminService appAdminService;
	@Mock
	private TenantService tenantService;
	@Mock
	private PlatformAdminAuthorization authorization;
	@Mock
	private AdminAuditService adminAuditService;

	@InjectMocks
	private RoleAdminService roleAdminService;

	@BeforeEach
	void actAsPlatformAdmin() {
		// 既有用例以平台超级管理员身份改 tenant.admin（系统内置）；租户管理员的只读保护见 systemRole_* 用例
		lenient().when(authorization.isPlatformAdmin()).thenReturn(true);
	}

	@AfterEach
	void clearAuth() {
		AuthContextTestSupport.clear();
	}

	@Test
	void systemRole_tenantAdminCannotUpdateOrRegrant() {
		when(authorization.isPlatformAdmin()).thenReturn(false);
		Role role = TestFixtures.tenantAdminRole();
		role.setSource(RoleSources.SYSTEM);
		when(roleMapper.findById(role.getId())).thenReturn(role);
		RoleUpdateRequest update = new RoleUpdateRequest();
		update.setName("x");
		AssignPermissionsRequest perms = new AssignPermissionsRequest();
		perms.setPermissionCodes(List.of());
		AssignPermissionGroupsRequest groups = new AssignPermissionGroupsRequest();
		groups.setGroupCodes(List.of());

		for (org.assertj.core.api.ThrowableAssert.ThrowingCallable call : List.<org.assertj.core.api.ThrowableAssert.ThrowingCallable>of(
				() -> roleAdminService.update(TestFixtures.TENANT_ID, role.getId(), update),
				() -> roleAdminService.assignPermissions(TestFixtures.TENANT_ID, role.getId(), perms),
				() -> roleAdminService.assignPermissionGroups(TestFixtures.TENANT_ID, role.getId(), groups))) {
			assertThatThrownBy(call)
					.isInstanceOf(BusinessException.class)
					.extracting(ex -> ((BusinessException) ex).getCode())
					.isEqualTo(ErrorCodes.SYSTEM_ROLE_PROTECTED);
		}
		verify(roleMapper, never()).update(any());
		verify(rolePermissionMapper, never()).deleteByRoleId(any());
	}

	@Test
	void adminSourceRole_tenantAdminCanUpdate() {
		lenient().when(authorization.isPlatformAdmin()).thenReturn(false);
		Role role = TestFixtures.tenantAdminRole();
		role.setCode("viewer");
		role.setSource(RoleSources.ADMIN);
		RoleUpdateRequest request = new RoleUpdateRequest();
		request.setName("Viewer 2");
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionMapper.findByRoleId(role.getId())).thenReturn(List.of());

		assertThat(roleAdminService.update(TestFixtures.TENANT_ID, role.getId(), request).getName()).isEqualTo("Viewer 2");
	}

	@Test
	void create_setsSourceAdmin_andCreatedBy() {
		UUID adminId = UUID.randomUUID();
		AuthContextTestSupport.bindUser(adminId, List.of(), null);
		RoleCreateRequest request = new RoleCreateRequest();
		request.setCode("viewer");
		request.setName("Viewer");
		Role created = TestFixtures.tenantAdminRole();
		created.setCode("viewer");
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "viewer")).thenReturn(null);
		when(roleMapper.findById(any())).thenReturn(created);
		when(permissionMapper.findByRoleId(created.getId())).thenReturn(List.of());

		roleAdminService.create(TestFixtures.TENANT_ID, request);

		ArgumentCaptor<Role> captor = ArgumentCaptor.forClass(Role.class);
		verify(roleMapper).insert(captor.capture());
		assertThat(captor.getValue().getSource()).isEqualTo(RoleSources.ADMIN);
		assertThat(captor.getValue().getCreatedBy()).isEqualTo(adminId);
	}

	@Test
	void list_returnsRolesForTenant() {
		Role role = TestFixtures.tenantAdminRole();
		when(roleMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of(role));
		when(permissionMapper.findByRoleId(role.getId())).thenReturn(List.of());

		assertThat(roleAdminService.list(TestFixtures.TENANT_ID)).hasSize(1);
		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
		verify(tenantService).requireTenant(TestFixtures.TENANT_ID);
	}

	@Test
	void create_rejectsDuplicateCode() {
		RoleCreateRequest request = new RoleCreateRequest();
		request.setCode("tenant.admin");
		request.setName("Tenant Admin");
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "tenant.admin")).thenReturn(new Role());

		assertThatThrownBy(() -> roleAdminService.create(TestFixtures.TENANT_ID, request))
				.hasMessage("Role code already exists");
	}

	@Test
	void create_insertsRoleWithDefaultDataScope() {
		RoleCreateRequest request = new RoleCreateRequest();
		request.setCode("viewer");
		request.setName("Viewer");
		Role created = TestFixtures.tenantAdminRole();
		created.setCode("viewer");
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "viewer")).thenReturn(null);
		when(roleMapper.findById(any())).thenReturn(created);
		when(permissionMapper.findByRoleId(created.getId())).thenReturn(List.of());

		assertThat(roleAdminService.create(TestFixtures.TENANT_ID, request).getCode()).isEqualTo("viewer");
		verify(roleMapper).insert(any(Role.class));
		verify(authorization).assertCanManageReservedRole(TestFixtures.TENANT_ID, "viewer", null);
	}

	@Test
	void create_rejectsSpoofedPlatformAdminRole() {
		RoleCreateRequest request = new RoleCreateRequest();
		request.setCode("platform.admin");
		request.setName("Platform Admin");
		doThrow(BusinessException.forbidden("Platform admin required"))
				.when(authorization)
				.assertCanManageReservedRole(eq(TestFixtures.TENANT_ID), eq("platform.admin"), isNull());

		assertThatThrownBy(() -> roleAdminService.create(TestFixtures.TENANT_ID, request))
				.hasMessage("Platform admin required");
		verify(roleMapper, never()).insert(any(Role.class));
	}

	@Test
	void assignPermissions_replacesRolePermissions() {
		Role role = TestFixtures.tenantAdminRole();
		Permission permission = TestFixtures.permission("notes.tasks.task.menu");
		permission.setKind("MENU");
		AssignPermissionsRequest request = new AssignPermissionsRequest();
		request.setPermissionCodes(List.of("notes.tasks.task.menu"));
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionMapper.findByCode("notes.tasks.task.menu")).thenReturn(permission);
		when(permissionMapper.findByRoleId(role.getId())).thenReturn(List.of(permission));

		roleAdminService.assignPermissions(TestFixtures.TENANT_ID, role.getId(), request);

		verify(rolePermissionMapper).deleteByRoleId(role.getId());
		verify(rolePermissionMapper).insert(any());
	}

	@Test
	void assignPermissions_rejectsNewApiAsDirectGrant() {
		Role role = TestFixtures.tenantAdminRole();
		Permission permission = TestFixtures.permission("notes.app.access");
		permission.setKind("API");
		AssignPermissionsRequest request = new AssignPermissionsRequest();
		request.setPermissionCodes(List.of("notes.app.access"));
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionMapper.findByRoleId(role.getId())).thenReturn(List.of());
		when(permissionMapper.findByCode("notes.app.access")).thenReturn(permission);

		assertThatThrownBy(() -> roleAdminService.assignPermissions(TestFixtures.TENANT_ID, role.getId(), request))
				.hasMessageContaining("不能新加");
		verify(rolePermissionMapper, never()).insert(any());
	}

	@Test
	void assignPermissions_preservesExistingApiDirectGrant() {
		Role role = TestFixtures.tenantAdminRole();
		Permission permission = TestFixtures.permission("desk.app.access");
		permission.setKind("API");
		permission.setAppCode(null);
		AssignPermissionsRequest request = new AssignPermissionsRequest();
		request.setPermissionCodes(List.of("desk.app.access"));
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionMapper.findByRoleId(role.getId())).thenReturn(List.of(permission));
		when(permissionMapper.findByCode("desk.app.access")).thenReturn(permission);

		roleAdminService.assignPermissions(TestFixtures.TENANT_ID, role.getId(), request);

		verify(rolePermissionMapper).insert(any());
	}

	@Test
	void assignPermissions_keepsLegacyApiWhenRequestOnlyHasMenu() {
		Role role = TestFixtures.tenantAdminRole();
		Permission api = TestFixtures.permission("desk.app.access");
		api.setKind("API");
		api.setAppCode(null);
		Permission menu = TestFixtures.permission("notes.home.menu");
		menu.setKind("MENU");
		menu.setAppCode(null);
		AssignPermissionsRequest request = new AssignPermissionsRequest();
		request.setPermissionCodes(List.of("notes.home.menu"));
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionMapper.findByRoleId(role.getId())).thenReturn(List.of(api));
		when(permissionMapper.findByCode("notes.home.menu")).thenReturn(menu);

		roleAdminService.assignPermissions(TestFixtures.TENANT_ID, role.getId(), request);

		verify(rolePermissionMapper, org.mockito.Mockito.times(2)).insert(any());
	}

	@Test
	void assignPermissions_rejectsPrivilegedScope() {
		Role role = TestFixtures.tenantAdminRole();
		Permission permission = TestFixtures.permission("ai.workflow.invoke");
		permission.setKind("SCOPE");
		AssignPermissionsRequest request = new AssignPermissionsRequest();
		request.setPermissionCodes(List.of("ai.workflow.invoke"));
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionMapper.findByCode("ai.workflow.invoke")).thenReturn(permission);

		assertThatThrownBy(() -> roleAdminService.assignPermissions(TestFixtures.TENANT_ID, role.getId(), request))
				.hasMessageContaining("cannot be bound to a tenant role");
		verify(rolePermissionMapper, never()).insert(any());
	}

	@Test
	void assignPermissionGroups_rejectsPrivilegedScopeInGroup() {
		Role role = TestFixtures.tenantAdminRole();
		PermissionGroup group = new PermissionGroup();
		group.setId(UUID.randomUUID());
		group.setCode("ai.privileged");
		Permission privileged = TestFixtures.permission("ai.workflow.invoke");
		AssignPermissionGroupsRequest request = new AssignPermissionGroupsRequest();
		request.setGroupCodes(List.of("ai.privileged"));
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionGroupMapper.findByRoleId(role.getId())).thenReturn(List.of());
		when(permissionGroupMapper.findByCode("ai.privileged")).thenReturn(group);
		when(permissionGroupMapper.findPermissionsByGroupId(group.getId())).thenReturn(List.of(privileged));

		assertThatThrownBy(() -> roleAdminService.assignPermissionGroups(TestFixtures.TENANT_ID, role.getId(), request))
				.hasMessageContaining("cannot be bound to a tenant role");
		verify(rolePermissionGroupMapper, never()).insert(any());
	}

	@Test
	void create_rejectsIncludeReservedRole() {
		Role included = TestFixtures.tenantAdminRole();
		included.setCode("platform.admin");
		RoleCreateRequest request = new RoleCreateRequest();
		request.setCode("viewer");
		request.setName("Viewer");
		request.setIncludesRoleId(included.getId());
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "viewer")).thenReturn(null);
		when(roleMapper.findById(included.getId())).thenReturn(included);
		lenient().doThrow(BusinessException.forbidden("Platform admin required"))
				.when(authorization)
				.assertCanManageReservedRole(any(), eq("platform.admin"), any());

		assertThatThrownBy(() -> roleAdminService.create(TestFixtures.TENANT_ID, request))
				.hasMessage("Platform admin required");
		verify(roleMapper, never()).insert(any(Role.class));
	}

	@Test
	void assignPermissions_throwsWhenPermissionMissing() {
		Role role = TestFixtures.tenantAdminRole();
		AssignPermissionsRequest request = new AssignPermissionsRequest();
		request.setPermissionCodes(List.of("missing.permission"));
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionMapper.findByCode("missing.permission")).thenReturn(null);

		assertThatThrownBy(() -> roleAdminService.assignPermissions(TestFixtures.TENANT_ID, role.getId(), request))
				.hasMessage("Permission not found: missing.permission");
		verify(rolePermissionMapper, never()).deleteByRoleId(any());
	}

	@Test
	void update_updatesRoleName() {
		Role role = TestFixtures.tenantAdminRole();
		RoleUpdateRequest request = new RoleUpdateRequest();
		request.setName("Updated Admin");
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionMapper.findByRoleId(role.getId())).thenReturn(List.of());

		assertThat(roleAdminService.update(TestFixtures.TENANT_ID, role.getId(), request).getName())
				.isEqualTo("Updated Admin");
		verify(roleMapper).update(role);
	}

	@Test
	void update_rejectsDuplicateCodeOnRename() {
		Role role = TestFixtures.tenantAdminRole();
		role.setCode("editor");
		Role other = TestFixtures.tenantAdminRole();
		other.setId(UUID.randomUUID());
		other.setCode("viewer");
		RoleUpdateRequest request = new RoleUpdateRequest();
		request.setCode("viewer");
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(roleMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "viewer")).thenReturn(other);

		assertThatThrownBy(() -> roleAdminService.update(TestFixtures.TENANT_ID, role.getId(), request))
				.hasMessage("Role code already exists");
	}

	@Test
	void update_rejectsRenamingReservedRoleCode() {
		Role role = TestFixtures.tenantAdminRole();
		RoleUpdateRequest request = new RoleUpdateRequest();
		request.setCode("viewer");
		when(roleMapper.findById(role.getId())).thenReturn(role);

		assertThatThrownBy(() -> roleAdminService.update(TestFixtures.TENANT_ID, role.getId(), request))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("系统保留角色")
				.extracting(ex -> ((BusinessException) ex).getCode())
				.isEqualTo(com.iam.common.ErrorCodes.BUILTIN_PROTECTED);
		verify(roleMapper, never()).update(any(Role.class));
	}

	@Test
	void update_rejectsRenameToPlatformAdmin() {
		Role role = TestFixtures.tenantAdminRole();
		role.setCode("viewer");
		RoleUpdateRequest request = new RoleUpdateRequest();
		request.setCode("platform.admin");
		when(roleMapper.findById(role.getId())).thenReturn(role);
		doThrow(BusinessException.forbidden("Platform admin required"))
				.when(authorization)
				.assertCanManageReservedRole(eq(TestFixtures.TENANT_ID), eq("platform.admin"), isNull());

		assertThatThrownBy(() -> roleAdminService.update(TestFixtures.TENANT_ID, role.getId(), request))
				.hasMessage("Platform admin required");
		verify(roleMapper, never()).update(any(Role.class));
	}

	@Test
	void update_throwsWhenRoleNotInTenant() {
		Role role = TestFixtures.tenantAdminRole();
		role.setTenantId(UUID.randomUUID());
		when(roleMapper.findById(role.getId())).thenReturn(role);

		assertThatThrownBy(() -> roleAdminService.update(TestFixtures.TENANT_ID, role.getId(), new RoleUpdateRequest()))
				.hasMessage("Role not found");
	}

	@Test
	void create_insertsAppScopedRole() {
		RoleCreateRequest request = new RoleCreateRequest();
		request.setCode("admin");
		request.setName("App Admin");
		request.setAppId(APP_ID);
		Role created = TestFixtures.tenantAdminRole();
		created.setCode("admin");
		created.setAppId(APP_ID);
		App app = sampleApp();
		when(appAdminService.requireAppInTenant(APP_ID, TestFixtures.TENANT_ID)).thenReturn(app);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TestFixtures.TENANT_ID, APP_ID, "admin")).thenReturn(null);
		when(roleMapper.findById(any())).thenReturn(created);
		when(permissionMapper.findByRoleId(created.getId())).thenReturn(List.of());

		assertThat(roleAdminService.create(TestFixtures.TENANT_ID, request).getAppId()).isEqualTo(APP_ID);
		verify(roleMapper).insert(any(Role.class));
	}

	@Test
	void create_rejectsDuplicateAppScopedCode() {
		RoleCreateRequest request = new RoleCreateRequest();
		request.setCode("admin");
		request.setName("App Admin");
		request.setAppId(APP_ID);
		when(appAdminService.requireAppInTenant(APP_ID, TestFixtures.TENANT_ID)).thenReturn(sampleApp());
		when(roleMapper.findByTenantIdAndAppIdAndCode(TestFixtures.TENANT_ID, APP_ID, "admin")).thenReturn(new Role());

		assertThatThrownBy(() -> roleAdminService.create(TestFixtures.TENANT_ID, request))
				.hasMessage("Role code already exists");
	}

	@Test
	void toResponse_includesAppCode() {
		Role role = TestFixtures.tenantAdminRole();
		role.setAppId(APP_ID);
		App app = sampleApp();
		when(roleMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of(role));
		when(appMapper.findById(APP_ID)).thenReturn(app);
		when(permissionMapper.findByRoleId(role.getId())).thenReturn(List.of());

		assertThat(roleAdminService.list(TestFixtures.TENANT_ID).get(0).getAppCode()).isEqualTo("desk");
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

	// ---- delete ----

	private static final UUID CUSTOM_ROLE_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");

	private static Role customRole(UUID appId, String code, String name) {
		Role role = new Role();
		role.setId(CUSTOM_ROLE_ID);
		role.setTenantId(TestFixtures.TENANT_ID);
		role.setAppId(appId);
		role.setCode(code);
		role.setName(name);
		role.setDataScope("SELF");
		return role;
	}

	private static App app(String code) {
		App app = new App();
		app.setId(APP_ID);
		app.setTenantId(TestFixtures.TENANT_ID);
		app.setCode(code);
		return app;
	}

	@Test
	@SuppressWarnings("unchecked")
	void delete_removesUnusedCustomRole_andAuditsFullSnapshot() {
		Role role = customRole(APP_ID, "auditor", "审计员");
		when(roleMapper.findByIdForUpdate(CUSTOM_ROLE_ID)).thenReturn(role);
		when(appMapper.findById(APP_ID)).thenReturn(app("notes"));
		when(roleMapper.countAssignedUsers(CUSTOM_ROLE_ID)).thenReturn(0L);
		when(roleMapper.findByIncludesRoleId(CUSTOM_ROLE_ID)).thenReturn(List.of());
		when(permissionMapper.findByRoleId(CUSTOM_ROLE_ID)).thenReturn(List.of(
				TestFixtures.permission("notes.tasks.read"), TestFixtures.permission("notes.menu.home")));
		PermissionGroup group = new PermissionGroup();
		group.setCode("notes.basic");
		when(permissionGroupMapper.findByRoleId(CUSTOM_ROLE_ID)).thenReturn(List.of(group));

		roleAdminService.delete(TestFixtures.TENANT_ID, CUSTOM_ROLE_ID);

		verify(authorization).requireTenantAccess(TestFixtures.TENANT_ID);
		verify(roleMapper).deleteById(CUSTOM_ROLE_ID);
		ArgumentCaptor<Map<String, Object>> before = ArgumentCaptor.forClass(Map.class);
		verify(adminAuditService).record(eq("roles"), eq(CUSTOM_ROLE_ID), eq(AdminAuditService.DELETE),
				before.capture(), isNull());
		assertThat(before.getValue())
				.containsEntry("code", "auditor")
				.containsEntry("appCode", "notes")
				.containsEntry("permissionCodes", List.of("notes.menu.home", "notes.tasks.read"))
				.containsEntry("permissionGroupCodes", List.of("notes.basic"));
	}

	@Test
	void delete_refusesReservedTenantRole() {
		Role role = TestFixtures.tenantAdminRole();
		when(roleMapper.findByIdForUpdate(role.getId())).thenReturn(role);

		assertThatThrownBy(() -> roleAdminService.delete(TestFixtures.TENANT_ID, role.getId()))
				.isInstanceOf(BusinessException.class)
				.hasMessage("角色「Tenant Admin」(tenant.admin) 是系统内置角色，不能删除")
				.extracting("code").isEqualTo(ErrorCodes.BUILTIN_PROTECTED);
		verify(roleMapper, never()).deleteById(any());
		verify(adminAuditService, never()).record(any(String.class), any(UUID.class), any(), any(), any());
	}


	@Test
	void delete_allowsOrdinaryAppRole() {
		Role role = customRole(APP_ID, "leader", "负责人");
		when(roleMapper.findByIdForUpdate(CUSTOM_ROLE_ID)).thenReturn(role);
		when(appMapper.findById(APP_ID)).thenReturn(app("notes"));
		when(roleMapper.countAssignedUsers(CUSTOM_ROLE_ID)).thenReturn(0L);
		when(roleMapper.findByIncludesRoleId(CUSTOM_ROLE_ID)).thenReturn(List.of());
		when(permissionMapper.findByRoleId(CUSTOM_ROLE_ID)).thenReturn(List.of());
		when(permissionGroupMapper.findByRoleId(CUSTOM_ROLE_ID)).thenReturn(List.of());

		roleAdminService.delete(TestFixtures.TENANT_ID, CUSTOM_ROLE_ID);

		verify(roleMapper).deleteById(CUSTOM_ROLE_ID);
	}

	@Test
	void delete_refusesRoleStillAssigned_withCountAndSampleNames() {
		Role role = customRole(null, "viewer", "只读");
		when(roleMapper.findByIdForUpdate(CUSTOM_ROLE_ID)).thenReturn(role);
		when(roleMapper.countAssignedUsers(CUSTOM_ROLE_ID)).thenReturn(7L);
		when(roleMapper.findAssignedUserNames(CUSTOM_ROLE_ID, 5))
				.thenReturn(List.of("张三", "李四", "王五", "赵六", "钱七"));

		assertThatThrownBy(() -> roleAdminService.delete(TestFixtures.TENANT_ID, CUSTOM_ROLE_ID))
				.isInstanceOf(BusinessException.class)
				.hasMessage("角色「只读」(viewer) 仍分配给 7 个用户（张三、李四、王五、赵六、钱七 等），"
						+ "请先在用户管理中移除这些用户的该角色后再删除")
				.extracting("code").isEqualTo(ErrorCodes.RESOURCE_IN_USE);
		verify(roleMapper, never()).deleteById(any());
	}

	@Test
	void delete_refusesRoleStillAssigned_listsAllNamesWhenFew() {
		Role role = customRole(null, "viewer", "只读");
		when(roleMapper.findByIdForUpdate(CUSTOM_ROLE_ID)).thenReturn(role);
		when(roleMapper.countAssignedUsers(CUSTOM_ROLE_ID)).thenReturn(1L);
		when(roleMapper.findAssignedUserNames(CUSTOM_ROLE_ID, 5)).thenReturn(List.of("张三"));

		assertThatThrownBy(() -> roleAdminService.delete(TestFixtures.TENANT_ID, CUSTOM_ROLE_ID))
				.hasMessage("角色「只读」(viewer) 仍分配给 1 个用户（张三），请先在用户管理中移除这些用户的该角色后再删除");
	}

	@Test
	void delete_refusesRoleIncludedByAnotherRole() {
		Role role = customRole(null, "viewer", "只读");
		Role includer = customRole(null, "editor", "编辑");
		includer.setId(UUID.randomUUID());
		includer.setIncludesRoleId(CUSTOM_ROLE_ID);
		when(roleMapper.findByIdForUpdate(CUSTOM_ROLE_ID)).thenReturn(role);
		when(roleMapper.countAssignedUsers(CUSTOM_ROLE_ID)).thenReturn(0L);
		when(roleMapper.findByIncludesRoleId(CUSTOM_ROLE_ID)).thenReturn(List.of(includer));

		assertThatThrownBy(() -> roleAdminService.delete(TestFixtures.TENANT_ID, CUSTOM_ROLE_ID))
				.hasMessage("角色「只读」(viewer) 被 1 个角色继承（角色「编辑」(editor)），请先取消这些角色的继承后再删除")
				.extracting("code").isEqualTo(ErrorCodes.RESOURCE_IN_USE);
		verify(roleMapper, never()).deleteById(any());
	}

	@Test
	void delete_roleOfAnotherTenant_isNotFound() {
		Role role = customRole(null, "viewer", "只读");
		role.setTenantId(UUID.randomUUID());
		when(roleMapper.findByIdForUpdate(CUSTOM_ROLE_ID)).thenReturn(role);

		assertThatThrownBy(() -> roleAdminService.delete(TestFixtures.TENANT_ID, CUSTOM_ROLE_ID))
				.hasMessage("Role not found");
		verify(roleMapper, never()).countAssignedUsers(any());
		verify(roleMapper, never()).deleteById(any());
	}

	@Test
	void delete_tenantAccessDenied_touchesNothing() {
		doThrow(BusinessException.forbidden("Access denied"))
				.when(authorization).requireTenantAccess(TestFixtures.TENANT_ID);

		assertThatThrownBy(() -> roleAdminService.delete(TestFixtures.TENANT_ID, CUSTOM_ROLE_ID))
				.hasMessage("Access denied");
		verify(roleMapper, never()).findByIdForUpdate(any());
	}



	@Test
	void list_marksReservedTenantRolesOnly() {
		Role reserved = customRole(null, "tenant.admin", "租户管理员");
		Role custom = customRole(APP_ID, "auditor", "审计员");
		custom.setId(UUID.randomUUID());
		when(roleMapper.findByTenantId(TestFixtures.TENANT_ID)).thenReturn(List.of(reserved, custom));
		when(appMapper.findById(APP_ID)).thenReturn(app("notes"));

		List<com.iam.dto.RoleResponse> roles = roleAdminService.list(TestFixtures.TENANT_ID);

		assertThat(roles).extracting(com.iam.dto.RoleResponse::isBuiltin).containsExactly(true, false);
	}

	@Test
	void assignPermissions_allowsNonPrivilegedScopeAndRejectsMachineOnlyScope() {
		Role role = TestFixtures.tenantAdminRole();
		Permission aiChat = TestFixtures.permission("ai.chat");
		aiChat.setKind("SCOPE");
		aiChat.setAppCode(null);
		aiChat.setPrivilegedMachineOnly(false);

		AssignPermissionsRequest req = new AssignPermissionsRequest();
		req.setPermissionCodes(List.of("ai.chat"));
		when(roleMapper.findById(role.getId())).thenReturn(role);
		when(permissionMapper.findByRoleId(role.getId())).thenReturn(List.of());
		when(permissionMapper.findByCode("ai.chat")).thenReturn(aiChat);

		roleAdminService.assignPermissions(TestFixtures.TENANT_ID, role.getId(), req);
		verify(rolePermissionMapper).insert(any());

		Permission machineOnly = TestFixtures.permission("mcp.secret.write");
		machineOnly.setKind("SCOPE");
		machineOnly.setPrivilegedMachineOnly(true);
		AssignPermissionsRequest badReq = new AssignPermissionsRequest();
		badReq.setPermissionCodes(List.of("mcp.secret.write"));
		when(permissionMapper.findByCode("mcp.secret.write")).thenReturn(machineOnly);

		assertThatThrownBy(() -> roleAdminService.assignPermissions(TestFixtures.TENANT_ID, role.getId(), badReq))
				.hasMessageContaining("cannot be bound to a tenant role");
	}
}
