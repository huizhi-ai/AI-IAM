package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.Permission;
import com.iam.domain.PermissionGroup;
import com.iam.dto.PermissionCatalogLink;
import com.iam.dto.PermissionCreateRequest;
import com.iam.dto.PermissionRoleBinding;
import com.iam.dto.PermissionUpdateRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.FeatureApiBindingMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PermissionAdminServiceTest {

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
	void list_requiresPlatformAdmin() {
		when(permissionMapper.findAll()).thenReturn(List.of());
		when(featureApiBindingMapper.findAllSourceApiCodes()).thenReturn(List.of());

		assertThat(permissionAdminService.list()).isEmpty();
		verify(authorization).requirePlatformAdmin();
	}

	@Test
	void catalog_groupsPermissionsByTenant() {
		Permission permission = TestFixtures.permission("desk.room.read");
		PermissionCatalogLink tenant = new PermissionCatalogLink();
		tenant.setPermissionId(permission.getId());
		tenant.setTenantId(TestFixtures.TENANT_ID);
		tenant.setTenantCode("demo");
		tenant.setTenantName("Demo");
		PermissionCatalogLink group = new PermissionCatalogLink();
		group.setPermissionId(permission.getId());
		group.setCode("desk.mapping");
		PermissionCatalogLink role = new PermissionCatalogLink();
		role.setPermissionId(permission.getId());
		role.setTenantId(TestFixtures.TENANT_ID);
		role.setCode("user");
		PermissionCatalogLink user = new PermissionCatalogLink();
		user.setPermissionId(permission.getId());
		user.setTenantId(TestFixtures.TENANT_ID);
		user.setCode("张三");
		when(permissionMapper.findAll()).thenReturn(List.of(permission));
		when(permissionMapper.findCatalogTenants()).thenReturn(List.of(tenant));
		when(permissionMapper.findCatalogGroups()).thenReturn(List.of(group));
		when(permissionMapper.findCatalogRoles()).thenReturn(List.of(role));
		when(permissionMapper.findCatalogUsers()).thenReturn(List.of(user));

		var catalog = permissionAdminService.catalog();

		assertThat(catalog).hasSize(1);
		assertThat(catalog.get(0).getTenantCode()).isEqualTo("demo");
		assertThat(catalog.get(0).getPermissions()).hasSize(1);
		assertThat(catalog.get(0).getPermissions().get(0).getGroupCodes()).containsExactly("desk.mapping");
		assertThat(catalog.get(0).getPermissions().get(0).getRoleCodes()).containsExactly("user");
		assertThat(catalog.get(0).getPermissions().get(0).getUserNames()).containsExactly("张三");
		verify(authorization).requirePlatformAdmin();
	}

	@Test
	void get_returnsGroupsRolesAndUsers() {
		Permission permission = TestFixtures.permission("desk.room.read");
		when(permissionMapper.findById(permission.getId())).thenReturn(permission);
		when(permissionMapper.findGroupsByPermissionId(permission.getId())).thenReturn(List.of());
		when(permissionMapper.findBoundRolesByPermissionId(permission.getId())).thenReturn(List.of());
		when(permissionMapper.findUsersByPermissionId(permission.getId())).thenReturn(List.of());

		assertThat(permissionAdminService.get(permission.getId()).getCode()).isEqualTo("desk.room.read");
		verify(authorization).requirePlatformAdmin();
	}

	@Test
	void create_rejectsInvalidKind() {
		PermissionCreateRequest request = new PermissionCreateRequest();
		request.setCode("iam.test");
		request.setName("Test");
		request.setKind("INVALID");

		assertThatThrownBy(() -> permissionAdminService.create(request))
				.hasMessage("kind must be SCOPE, API, MENU, or BUTTON");
	}

	@Test
	void create_rejectsDuplicateCode() {
		PermissionCreateRequest request = new PermissionCreateRequest();
		request.setCode("iam.test");
		request.setName("Test");
		request.setKind("API");
		when(permissionMapper.findByCode("iam.test")).thenReturn(new Permission());

		assertThatThrownBy(() -> permissionAdminService.create(request))
				.hasMessage("Permission code already exists");
	}

	@Test
	void create_insertsPermission() {
		PermissionCreateRequest request = new PermissionCreateRequest();
		request.setCode("iam.test");
		request.setName("Test");
		request.setKind("API");
		Permission created = new Permission();
		created.setCode("iam.test");
		when(permissionMapper.findByCode("iam.test")).thenReturn(null);
		when(permissionMapper.findById(any())).thenReturn(created);

		assertThat(permissionAdminService.create(request).getCode()).isEqualTo("iam.test");
		verify(permissionMapper).insert(any(Permission.class));
	}
	// ---- update ----

	private static Permission menu(String code, String name) {
		Permission permission = TestFixtures.permission(code);
		permission.setName(name);
		permission.setKind("MENU");
		permission.setDescription("旧说明");
		return permission;
	}

	@Test
	@SuppressWarnings("unchecked")
	void update_changesNameKindDescription_andAudits() {
		Permission permission = menu("notes.home.workbench.menu", "工作台概览");
		Permission updated = menu("notes.home.workbench.menu", "工作台");
		updated.setId(permission.getId());
		updated.setKind("BUTTON");
		updated.setDescription(null);
		when(permissionMapper.findById(permission.getId())).thenReturn(permission, updated);
		lenient().when(featureApiBindingMapper.findApisBySourceId(permission.getId())).thenReturn(List.of());
		PermissionUpdateRequest request = new PermissionUpdateRequest();
		request.setCode("notes.home.workbench.menu");   // 前端整表单提交相同 code，兼容
		request.setName("  工作台 ");
		request.setKind("BUTTON");
		request.setDescription("  ");                // 空白 = 清空说明

		assertThat(permissionAdminService.update(permission.getId(), request).getName()).isEqualTo("工作台");

		verify(authorization).requirePlatformAdmin();
		ArgumentCaptor<Permission> saved = ArgumentCaptor.forClass(Permission.class);
		verify(permissionMapper).update(saved.capture());
		assertThat(saved.getValue().getCode()).isEqualTo("notes.home.workbench.menu");
		assertThat(saved.getValue().getName()).isEqualTo("工作台");
		assertThat(saved.getValue().getKind()).isEqualTo("BUTTON");
		assertThat(saved.getValue().getDescription()).isNull();
		ArgumentCaptor<Map<String, Object>> before = ArgumentCaptor.forClass(Map.class);
		ArgumentCaptor<Map<String, Object>> after = ArgumentCaptor.forClass(Map.class);
		verify(adminAuditService).record(eq("permissions"), eq(permission.getId()), eq(AdminAuditService.UPDATE),
				before.capture(), after.capture());
		assertThat(before.getValue()).containsEntry("name", "工作台概览").containsEntry("kind", "MENU");
		assertThat(after.getValue()).containsEntry("name", "工作台").containsEntry("kind", "BUTTON");
	}

	@Test
	void update_rejectsCodeChange() {
		Permission permission = menu("notes.home.workbench.menu", "工作台概览");
		when(permissionMapper.findById(permission.getId())).thenReturn(permission);
		PermissionUpdateRequest request = new PermissionUpdateRequest();
		request.setCode("notes.home.workbench2.menu");

		assertThatThrownBy(() -> permissionAdminService.update(permission.getId(), request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("权限码「工作台概览」(notes.home.workbench.menu) 的 code 创建后不可修改（应用和已签发的令牌按 code 判断权限）；"
						+ "如需更换，请新建权限码，再把角色 / 权限组改绑过去")
				.extracting("code").isEqualTo(ErrorCodes.BAD_REQUEST);
		verify(permissionMapper, never()).update(any());
	}

	@Test
	void update_rejectsBlankNameAndUnknownKind() {
		Permission permission = menu("notes.home.workbench.menu", "工作台概览");
		when(permissionMapper.findById(permission.getId())).thenReturn(permission);
		PermissionUpdateRequest blankName = new PermissionUpdateRequest();
		blankName.setName(" ");
		PermissionUpdateRequest badKind = new PermissionUpdateRequest();
		badKind.setKind("PAGE");

		assertThatThrownBy(() -> permissionAdminService.update(permission.getId(), blankName))
				.hasMessage("权限名称不能为空");
		assertThatThrownBy(() -> permissionAdminService.update(permission.getId(), badKind))
				.hasMessage("权限类型只能是 SCOPE、API、MENU 或 BUTTON");
		verify(permissionMapper, never()).update(any());
	}

	@Test
	void update_rejectsKindOutsideScopeApi_whileUsedAsClientScope() {
		Permission permission = TestFixtures.permission("agent.notes.read");
		permission.setKind("SCOPE");
		when(permissionMapper.findById(permission.getId())).thenReturn(permission);
		when(permissionMapper.findClientIdsByPermissionId(permission.getId())).thenReturn(List.of("notes-agent"));
		PermissionUpdateRequest request = new PermissionUpdateRequest();
		request.setKind("MENU");

		assertThatThrownBy(() -> permissionAdminService.update(permission.getId(), request))
				.hasMessage("权限码「agent.notes.read」(agent.notes.read) 正被 1 个 OAuth 客户端作为 scope 使用（notes-agent），"
						+ "类型只能是 SCOPE 或 API；请先从这些客户端移除后再改类型")
				.extracting("code").isEqualTo(ErrorCodes.RESOURCE_IN_USE);
		verify(permissionMapper, never()).update(any());
	}

	@Test
	void update_missingPermission_isNotFound() {
		UUID id = UUID.randomUUID();
		when(permissionMapper.findById(id)).thenReturn(null);

		assertThatThrownBy(() -> permissionAdminService.update(id, new PermissionUpdateRequest()))
				.hasMessage("Permission not found");
	}

	// ---- delete ----

	private static PermissionRoleBinding role(String tenant, String app, String code, String name) {
		PermissionRoleBinding role = new PermissionRoleBinding();
		role.setId(UUID.randomUUID());
		role.setTenantCode(tenant);
		role.setAppCode(app);
		role.setCode(code);
		role.setName(name);
		return role;
	}

	private static PermissionGroup group(String code, String name) {
		PermissionGroup group = new PermissionGroup();
		group.setId(UUID.randomUUID());
		group.setCode(code);
		group.setName(name);
		return group;
	}

	@Test
	void delete_removesUnreferencedPermission_andAuditsSnapshot() {
		Permission permission = menu("notes.tmp.menu", "临时菜单");
		UUID id = permission.getId();
		when(permissionMapper.findByIdForUpdate(id)).thenReturn(permission);
		when(permissionMapper.findDirectRolesByPermissionId(id)).thenReturn(List.of());
		when(permissionMapper.findGroupsByPermissionId(id)).thenReturn(List.of());
		when(permissionMapper.findClientIdsByPermissionId(id)).thenReturn(List.of());
		when(permissionMapper.findActiveAgentKeyLabelsByScope("notes.tmp.menu")).thenReturn(List.of());
		when(featureApiBindingMapper.findSourcesByApiId(id)).thenReturn(List.of());

		permissionAdminService.delete(id);

		verify(authorization).requirePlatformAdmin();
		verify(permissionMapper).deleteById(id);
		Map<String, Object> expected = new HashMap<>();
		expected.put("id", id);
		expected.put("code", "notes.tmp.menu");
		expected.put("name", "临时菜单");
		expected.put("kind", "MENU");
		expected.put("appCode", null);
		expected.put("description", "旧说明");
		verify(adminAuditService).record(eq("permissions"), eq(id), eq(AdminAuditService.DELETE),
				eq(expected),
				isNull());
	}

	@Test
	void delete_refusesWhileReferenced_listsCountsAndSampleNames() {
		Permission permission = menu("notes.home.workbench.menu", "工作台概览");
		UUID id = permission.getId();
		List<PermissionRoleBinding> roles = IntStream.rangeClosed(1, 6)
				.mapToObj(i -> role("demo", "notes", "r" + i, "角色" + i)).toList();
		when(permissionMapper.findByIdForUpdate(id)).thenReturn(permission);
		when(permissionMapper.findDirectRolesByPermissionId(id)).thenReturn(roles);
		when(permissionMapper.findGroupsByPermissionId(id)).thenReturn(List.of(group("notes.basic", "示例应用入场")));
		when(permissionMapper.findClientIdsByPermissionId(id)).thenReturn(List.of());
		when(permissionMapper.findActiveAgentKeyLabelsByScope("notes.home.workbench.menu")).thenReturn(List.of());
		when(featureApiBindingMapper.findSourcesByApiId(id)).thenReturn(List.of());

		assertThatThrownBy(() -> permissionAdminService.delete(id))
				.isInstanceOf(BusinessException.class)
				.hasMessage("权限码「工作台概览」(notes.home.workbench.menu) 仍被引用，不能删除："
						+ "6 个角色直接绑定（「角色1」(demo/notes:r1)、「角色2」(demo/notes:r2)、「角色3」(demo/notes:r3)、"
						+ "「角色4」(demo/notes:r4)、「角色5」(demo/notes:r5) 等）；"
						+ "1 个权限组包含（「示例应用入场」(notes.basic)）。请先解除这些引用后再删除")
				.extracting("code").isEqualTo(ErrorCodes.RESOURCE_IN_USE);
		verify(permissionMapper, never()).deleteById(any());
		verify(adminAuditService, never()).record(any(String.class), any(UUID.class), any(), any(), any());
	}

	@Test
	void delete_refusesWhileUsedByClientOrAgentKey() {
		Permission permission = TestFixtures.permission("agent.notes.read");
		permission.setName("Agent read unmanned Notes");
		UUID id = permission.getId();
		when(permissionMapper.findByIdForUpdate(id)).thenReturn(permission);
		when(permissionMapper.findDirectRolesByPermissionId(id)).thenReturn(List.of(role("demo", null, "ops", "运维")));
		when(permissionMapper.findGroupsByPermissionId(id)).thenReturn(List.of());
		when(permissionMapper.findClientIdsByPermissionId(id)).thenReturn(List.of("notes-agent"));
		when(permissionMapper.findActiveAgentKeyLabelsByScope("agent.notes.read")).thenReturn(List.of("dify (sk_live_ab12)"));
		when(featureApiBindingMapper.findSourcesByApiId(id)).thenReturn(List.of());

		assertThatThrownBy(() -> permissionAdminService.delete(id))
				.hasMessage("权限码「Agent read unmanned Notes」(agent.notes.read) 仍被引用，不能删除："
						+ "1 个角色直接绑定（「运维」(demo/ops)）；"
						+ "1 个 OAuth 客户端的 scope 包含（notes-agent）；"
						+ "1 个未吊销的 Agent API Key 的 scope 包含（dify (sk_live_ab12)）。请先解除这些引用后再删除");
		verify(permissionMapper, never()).deleteById(any());
	}

	@Test
	void delete_refusesWhileBoundAsApiToMenus() {
		Permission api = TestFixtures.permission("notes.app.access");
		api.setKind("API");
		api.setName("进应用");
		UUID id = api.getId();
		Permission menu = menu("notes.home.workbench.menu", "工作台概览");
		when(permissionMapper.findByIdForUpdate(id)).thenReturn(api);
		when(permissionMapper.findDirectRolesByPermissionId(id)).thenReturn(List.of());
		when(permissionMapper.findGroupsByPermissionId(id)).thenReturn(List.of());
		when(permissionMapper.findClientIdsByPermissionId(id)).thenReturn(List.of());
		when(permissionMapper.findActiveAgentKeyLabelsByScope("notes.app.access")).thenReturn(List.of());
		when(featureApiBindingMapper.findSourcesByApiId(id)).thenReturn(List.of(menu));

		assertThatThrownBy(() -> permissionAdminService.delete(id))
				.hasMessageContaining("个菜单/按钮绑定了该接口")
				.extracting("code").isEqualTo(ErrorCodes.RESOURCE_IN_USE);
		verify(permissionMapper, never()).deleteById(any());
	}

	@Test
	void delete_missingPermission_isNotFound() {
		UUID id = UUID.randomUUID();
		when(permissionMapper.findByIdForUpdate(id)).thenReturn(null);

		assertThatThrownBy(() -> permissionAdminService.delete(id)).hasMessage("Permission not found");
		verify(permissionMapper, never()).deleteById(any());
	}

	@Test
	void delete_requiresPlatformAdmin_beforeTouchingDb() {
		UUID id = UUID.randomUUID();
		org.mockito.Mockito.doThrow(BusinessException.forbidden("Platform admin required"))
				.when(authorization).requirePlatformAdmin();

		assertThatThrownBy(() -> permissionAdminService.delete(id)).hasMessage("Platform admin required");
		verify(permissionMapper, never()).findByIdForUpdate(any());
	}

	@Test
	void createAndUpdate_scopeMetadataPersistedAndInvalidatesCache() {
		com.iam.security.PrincipalLiveCache cache = org.mockito.Mockito.mock(com.iam.security.PrincipalLiveCache.class);
		org.springframework.test.util.ReflectionTestUtils.setField(permissionAdminService, "principalLiveCache", cache);

		PermissionCreateRequest createReq = new PermissionCreateRequest();
		createReq.setCode("ai.custom.tool");
		createReq.setName("Custom AI Tool");
		createReq.setKind("SCOPE");
		createReq.setGatewayAudience("mcp");
		createReq.setAutoGrantOnAppAccess(false);
		createReq.setPrivilegedMachineOnly(false);
		createReq.setRiskLevel("PROPOSE");

		when(permissionMapper.findByCode("ai.custom.tool")).thenReturn(null);
		java.util.concurrent.atomic.AtomicReference<Permission> storedRef = new java.util.concurrent.atomic.AtomicReference<>();
		when(permissionMapper.insert(any(Permission.class))).thenAnswer(inv -> {
			storedRef.set(inv.getArgument(0));
			return 1;
		});
		when(permissionMapper.findById(any())).thenAnswer(inv -> storedRef.get());

		var created = permissionAdminService.create(createReq);
		assertThat(created.getGatewayAudience()).isEqualTo("mcp");
		assertThat(created.getAutoGrantOnAppAccess()).isFalse();
		assertThat(created.getRiskLevel()).isEqualTo("PROPOSE");
		verify(cache).invalidateGatewayScopes();

		Permission stored = storedRef.get();
		when(permissionMapper.findById(stored.getId())).thenReturn(stored);
		when(featureApiBindingMapper.findApisBySourceId(stored.getId())).thenReturn(List.of());

		PermissionUpdateRequest validUpdate = new PermissionUpdateRequest();
		validUpdate.setGatewayAudience("ai");
		validUpdate.setAutoGrantOnAppAccess(true);
		validUpdate.setRiskLevel("READ");
		var updated = permissionAdminService.update(stored.getId(), validUpdate);
		assertThat(updated.getGatewayAudience()).isEqualTo("ai");
		assertThat(updated.getAutoGrantOnAppAccess()).isTrue();
		assertThat(updated.getRiskLevel()).isEqualTo("READ");
		verify(cache, org.mockito.Mockito.times(2)).invalidateGatewayScopes();

		PermissionUpdateRequest badUpdate = new PermissionUpdateRequest();
		badUpdate.setPrivilegedMachineOnly(true);
		badUpdate.setAutoGrantOnAppAccess(true);
		assertThatThrownBy(() -> permissionAdminService.update(stored.getId(), badUpdate))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("仅限机器凭证");
	}
}
