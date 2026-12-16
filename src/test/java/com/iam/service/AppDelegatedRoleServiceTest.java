package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.RolePermission;
import com.iam.domain.User;
import com.iam.dto.DelegatedRoleCreateRequest;
import com.iam.dto.DelegatedRoleDetail;
import com.iam.dto.DelegatedRoleUpdateRequest;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.RolePermissionMapper;
import com.iam.service.AppDelegatedAdminService.Access;
import com.iam.service.AppDelegatedAdminService.OperatorContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DuplicateKeyException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AppDelegatedRoleServiceTest {

	private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID OTHER_TENANT_ID = UUID.fromString("11111111-0000-0000-0000-000000000000");
	private static final UUID APP_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID OTHER_APP_ID = UUID.fromString("22222222-0000-0000-0000-000000000000");
	private static final UUID OPERATOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

	@Mock private AppDelegatedAdminService delegatedAdminService;
	@Mock private RoleMapper roleMapper;
	@Mock private PermissionMapper permissionMapper;
	@Mock private RolePermissionMapper rolePermissionMapper;
	@Mock private AdminAuditService adminAuditService;

	@InjectMocks
	private AppDelegatedRoleService service;

	private App app;
	private User operatorUser;
	private final Map<String, Permission> catalog = new HashMap<>();
	private final List<Role> tenantRoles = new ArrayList<>();
	private final Map<UUID, List<Permission>> direct = new HashMap<>();

	private Role memberRole;
	private Role leaderRole;
	private Role adminRole;
	private Role userRole;
	private Role customRole;
	private Role wideRole;
	private Role exceedRole;
	private Role tenantAdminRole;
	private Role otherAppRole;

	private Set<String> operatorCodes;
	private String operatorScope;
	private boolean canManageRoles;
	private List<Role> operatorRoles;

	@BeforeEach
	void setUp() {
		app = new App();
		app.setId(APP_ID);
		app.setCode("notes");
		operatorUser = new User();
		operatorUser.setId(OPERATOR_ID);
		operatorUser.setEmail("leader@example.com");

		for (Permission p : List.of(
				permission("notes.notes.task.menu", "MENU"),
				permission("notes.notes.task.edit", "BUTTON"),
				permission("notes.records.menu", "MENU"),
				permission("notes.home.global.view", "MENU"),
				permission("notes.sys.role.menu", "MENU"),
				permission("notes.sys.role.manage", "BUTTON"),
				permission("notes.sys.member.manage", "BUTTON"),
				permission("notes.sys.settings.menu", "MENU"),
				permission("notes.app.access", "SCOPE"),
				permission("notes.api.dm.task", "API"),
				permission("desk.menu", "MENU"))) {
			catalog.put(p.getCode(), p);
		}
		when(permissionMapper.findAll()).thenAnswer(inv -> new ArrayList<>(catalog.values()));

		memberRole = role("member", DataScopes.SELF, null, APP_ID);
		leaderRole = role("leader", DataScopes.DEPT_AND_CHILDREN, memberRole.getId(), APP_ID);
		userRole = role("user", DataScopes.SELF, null, APP_ID);
		adminRole = role("admin", DataScopes.SELF, userRole.getId(), APP_ID);
		memberRole.setSource(RoleSources.SYSTEM);
		leaderRole.setSource(RoleSources.SYSTEM);
		userRole.setSource(RoleSources.SYSTEM);
		adminRole.setSource(RoleSources.SYSTEM);
		customRole = role("notes_custom_aaaa", DataScopes.SELF, null, APP_ID);
		wideRole = role("notes_custom_wide", DataScopes.TENANT, null, APP_ID);
		exceedRole = role("notes_custom_exceed", DataScopes.SELF, null, APP_ID);
		tenantAdminRole = role("tenant.admin", DataScopes.TENANT, null, null);
		otherAppRole = role("supervisor", DataScopes.SELF, null, OTHER_APP_ID);

		grant(memberRole, "notes.records.menu", "notes.app.access");
		grant(leaderRole, "notes.sys.member.manage", "notes.sys.role.menu", "notes.sys.role.manage", "notes.notes.task.menu", "notes.notes.task.edit");
		grant(userRole, "notes.app.access");
		grant(adminRole, "notes.home.global.view");
		grant(customRole, "notes.notes.task.menu");
		grant(exceedRole, "notes.home.global.view");

		when(roleMapper.findByTenantId(TENANT_ID)).thenReturn(tenantRoles);
		when(roleMapper.findById(any())).thenAnswer(inv -> findRole(inv.getArgument(0)));
		when(roleMapper.findByIdForUpdate(any())).thenAnswer(inv -> findRole(inv.getArgument(0)));
		when(permissionMapper.findByRoleId(any())).thenAnswer(inv -> direct.getOrDefault(inv.<UUID>getArgument(0), List.of()));
		when(permissionMapper.findEffectiveByRoleId(any()))
				.thenAnswer(inv -> direct.getOrDefault(inv.<UUID>getArgument(0), List.of()));
		when(roleMapper.findByIncludesRoleId(any())).thenAnswer(inv -> tenantRoles.stream()
				.filter(r -> inv.getArgument(0).equals(r.getIncludesRoleId())).toList());

		operatorCodes = new LinkedHashSet<>(List.of("notes.records.menu", "notes.app.access", "notes.sys.member.manage",
				"notes.sys.role.menu", "notes.sys.role.manage", "notes.notes.task.menu", "notes.notes.task.edit"));
		operatorScope = DataScopes.DEPT_AND_CHILDREN;
		canManageRoles = true;
		operatorRoles = List.of(leaderRole);
		when(delegatedAdminService.requireOperator(eq(TENANT_ID), eq("notes"), eq(OPERATOR_ID), anyString(), any()))
				.thenAnswer(inv -> {
					Access access = inv.getArgument(4);
					boolean roleWrite = access == Access.ROLE_MANAGE || access == Access.ROLE_CREATE
							|| access == Access.ROLE_EDIT || access == Access.ROLE_DELETE;
					if (roleWrite && !canManageRoles) {
						throw BusinessException.withReason(ErrorCodes.FORBIDDEN, "操作人没有角色管理权限",
								"NO_ROLE_MANAGE_PERMISSION");
					}
					return new OperatorContext(TENANT_ID, app, operatorUser, operatorScope, operatorCodes, true,
							canManageRoles, operatorRoles);
				});
	}

	// ---- 列表 ----

	@Test
	void listManageable_hidesAdminUserTenantLevelOtherAppAndOutOfRange() {
		List<DelegatedRoleDetail> roles = service.listManageableRoles(TENANT_ID, "notes", OPERATOR_ID);

		assertThat(roles).extracting(DelegatedRoleDetail::getCode)
				.containsExactly("leader", "member", "notes_custom_aaaa");
		verify(delegatedAdminService).requireOperator(TENANT_ID, "notes", OPERATOR_ID, "listManageableRoles", Access.VIEW);
	}

	@Test
	void listManageable_builtinsReadOnly_customEditable() {
		List<DelegatedRoleDetail> roles = service.listManageableRoles(TENANT_ID, "notes", OPERATOR_ID);

		DelegatedRoleDetail member = byCode(roles, "member");
		assertThat(member.isBuiltin()).isTrue();
		assertThat(member.isEditable()).isFalse();
		assertThat(member.getUneditableReason()).isEqualTo("BUILTIN_ROLE_LOCKED");
		assertThat(member.getUndeletableReason()).isEqualTo("BUILTIN_ROLE_LOCKED");
		assertThat(byCode(roles, "leader").getUneditableReason()).isEqualTo("BUILTIN_ROLE_LOCKED");
		DelegatedRoleDetail custom = byCode(roles, "notes_custom_aaaa");
		assertThat(custom.isBuiltin()).isFalse();
		assertThat(custom.isEditable()).isTrue();
		assertThat(custom.isDeletable()).isTrue();
	}

	@Test
	void listManageable_viewOnlyOperator_seesRolesButCannotEdit() {
		canManageRoles = false;
		operatorCodes.remove("notes.sys.role.manage");
		grant(leaderRole, "notes.sys.member.manage", "notes.sys.role.menu", "notes.notes.task.menu", "notes.notes.task.edit");

		List<DelegatedRoleDetail> roles = service.listManageableRoles(TENANT_ID, "notes", OPERATOR_ID);

		DelegatedRoleDetail custom = byCode(roles, "notes_custom_aaaa");
		assertThat(custom.isEditable()).isFalse();
		assertThat(custom.getUneditableReason()).isEqualTo("NO_ROLE_MANAGE_PERMISSION");
		assertThat(custom.getUndeletableReason()).isEqualTo("NO_ROLE_MANAGE_PERMISSION");
	}

	@Test
	void systemSourceRole_andNewModuleBuiltins_areReadOnly() {
		customRole.setSource(RoleSources.SYSTEM);
		Role outreachNotes = role("field_rep", DataScopes.SELF, null, APP_ID);
		outreachNotes.setSource(RoleSources.SYSTEM);

		List<DelegatedRoleDetail> roles = service.listManageableRoles(TENANT_ID, "notes", OPERATOR_ID);

		assertThat(byCode(roles, "notes_custom_aaaa").getUneditableReason()).isEqualTo("BUILTIN_ROLE_LOCKED");
		assertThat(byCode(roles, "notes_custom_aaaa").getSource()).isEqualTo(RoleSources.SYSTEM);
		assertThat(byCode(roles, "field_rep").isBuiltin()).isTrue();
		assertThat(byCode(roles, "field_rep").getUndeletableReason()).isEqualTo("BUILTIN_ROLE_LOCKED");
		assertReason(() -> service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, outreachNotes.getId()), "BUILTIN_ROLE_LOCKED");
	}

	@Test
	void emptyCustomRole_canBeEditedAndDeleted() {
		Role empty = role("notes_custom_empty", DataScopes.SELF, null, APP_ID);
		empty.setSource(RoleSources.USER);

		DelegatedRoleDetail detail = byCode(service.listManageableRoles(TENANT_ID, "notes", OPERATOR_ID), "notes_custom_empty");
		assertThat(detail.isEditable()).isTrue();
		assertThat(detail.isDeletable()).isTrue();
		service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, empty.getId());
		verify(roleMapper).deleteById(empty.getId());
	}

	// ---- 详情 ----

	@Test
	void getRole_hiddenOrForeignRoles_are404() {
		Role foreignTenant = role("notes_custom_foreign", DataScopes.SELF, null, APP_ID);
		foreignTenant.setTenantId(OTHER_TENANT_ID);
		for (Role hidden : List.of(adminRole, userRole, tenantAdminRole, otherAppRole, foreignTenant)) {
			assertThatThrownBy(() -> service.getRole(TENANT_ID, "notes", OPERATOR_ID, hidden.getId()))
					.isInstanceOf(BusinessException.class)
					.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.NOT_FOUND));
		}
		assertThatThrownBy(() -> service.getRole(TENANT_ID, "notes", OPERATOR_ID, UUID.randomUUID()))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.NOT_FOUND));
	}

	@Test
	void getRole_outOfRange_is403WithReason() {
		assertReason(() -> service.getRole(TENANT_ID, "notes", OPERATOR_ID, exceedRole.getId()),
				"ROLE_EXCEEDS_OPERATOR_PERMISSIONS");
		assertReason(() -> service.getRole(TENANT_ID, "notes", OPERATOR_ID, wideRole.getId()),
				"ROLE_EXCEEDS_OPERATOR_SCOPE");
	}

	@Test
	void getRole_returnsDirectInheritedEffectiveAndCounts() {
		Role child = role("notes_custom_child", DataScopes.SELF, memberRole.getId(), APP_ID);
		grant(child, "notes.notes.task.menu", "notes.records.menu");
		when(roleMapper.countAssignedUsers(child.getId())).thenReturn(3L);

		DelegatedRoleDetail detail = service.getRole(TENANT_ID, "notes", OPERATOR_ID, child.getId());

		assertThat(detail.getId()).isEqualTo(child.getId());
		assertThat(detail.getCode()).isEqualTo("notes_custom_child");
		assertThat(detail.getDataScope()).isEqualTo("SELF");
		assertThat(detail.getIncludesRoleId()).isEqualTo(memberRole.getId());
		assertThat(detail.getIncludesRoleCode()).isEqualTo("member");
		assertThat(detail.getDirectPermissionCodes()).containsExactly("notes.notes.task.menu", "notes.records.menu");
		// 继承来的码去掉已直接授予的；SCOPE 码不出现在矩阵字段里
		assertThat(detail.getInheritedPermissionCodes()).isEmpty();
		assertThat(detail.getEffectivePermissionCodes()).containsExactly("notes.notes.task.menu", "notes.records.menu");
		assertThat(detail.getAssignedUserCount()).isEqualTo(3L);
		assertThat(detail.isEditable()).isTrue();
		assertThat(detail.isDeletable()).isFalse();
		assertThat(detail.getUndeletableReason()).isEqualTo("ROLE_HAS_MEMBERS");
	}

	@Test
	void getRole_inheritedCodesListedSeparately() {
		Role child = role("notes_custom_child", DataScopes.SELF, memberRole.getId(), APP_ID);
		grant(child, "notes.notes.task.menu");

		DelegatedRoleDetail detail = service.getRole(TENANT_ID, "notes", OPERATOR_ID, child.getId());

		assertThat(detail.getDirectPermissionCodes()).containsExactly("notes.notes.task.menu");
		assertThat(detail.getInheritedPermissionCodes()).containsExactly("notes.records.menu");
		assertThat(detail.getEffectivePermissionCodes()).containsExactly("notes.notes.task.menu", "notes.records.menu");
	}

	@Test
	void getRole_operatorHoldsRoleDirectly_orViaInheritance() {
		operatorRoles = List.of(leaderRole, customRole);
		assertThat(service.getRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId()).getUneditableReason())
				.isEqualTo("OPERATOR_HOLDS_ROLE");

		Role includer = role("notes_custom_includer", DataScopes.SELF, customRole.getId(), APP_ID);
		operatorRoles = List.of(leaderRole, includer);
		DelegatedRoleDetail detail = service.getRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId());
		assertThat(detail.isEditable()).isFalse();
		assertThat(detail.getUneditableReason()).isEqualTo("OPERATOR_HOLDS_ROLE");
		assertThat(detail.getUndeletableReason()).isEqualTo("OPERATOR_HOLDS_ROLE");
	}

	@Test
	void getRole_inheritedByOthers_notDeletable() {
		role("notes_custom_includer", DataScopes.SELF, customRole.getId(), APP_ID);

		DelegatedRoleDetail detail = service.getRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId());

		assertThat(detail.isEditable()).isTrue();
		assertThat(detail.isDeletable()).isFalse();
		assertThat(detail.getUndeletableReason()).isEqualTo("ROLE_INHERITED_BY_OTHERS");
	}

	@Test
	void getRole_includerExceedingOperator_makesRoleOutOfRange() {
		Role includer = role("notes_custom_includer", DataScopes.SELF, customRole.getId(), APP_ID);
		grant(includer, "notes.home.global.view");
		assertReason(() -> service.getRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId()),
				"ROLE_EXCEEDS_OPERATOR_PERMISSIONS");

		grant(includer);
		includer.setDataScope(DataScopes.TENANT);
		assertReason(() -> service.getRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId()),
				"ROLE_EXCEEDS_OPERATOR_SCOPE");
	}

	// ---- 新建 ----

	@Test
	void createRole_insertsAppRoleWithGeneratedCode_permissionsAndAudit() {
		DelegatedRoleCreateRequest request = createRequest(" 示例专员 ", "dm", "SELF", "notes.notes.task.menu", "notes.notes.task.edit");

		DelegatedRoleDetail detail = service.createRole(TENANT_ID, "notes", OPERATOR_ID, request);

		ArgumentCaptor<Role> inserted = ArgumentCaptor.forClass(Role.class);
		verify(roleMapper).insert(inserted.capture());
		Role role = inserted.getValue();
		assertThat(role.getCode()).matches("notes_custom_[0-9a-f]{12}");
		assertThat(role.getTenantId()).isEqualTo(TENANT_ID);
		assertThat(role.getAppId()).isEqualTo(APP_ID);
		assertThat(role.getName()).isEqualTo("示例专员");
		assertThat(role.getDataScope()).isEqualTo("SELF");
		assertThat(role.getIncludesRoleId()).isNull();
		ArgumentCaptor<RolePermission> bindings = ArgumentCaptor.forClass(RolePermission.class);
		verify(rolePermissionMapper, times(2)).insert(bindings.capture());
		assertThat(bindings.getAllValues()).extracting(RolePermission::getPermissionId)
				.containsExactlyInAnyOrder(catalog.get("notes.notes.task.menu").getId(), catalog.get("notes.notes.task.edit").getId());
		verify(adminAuditService).record(eq("roles"), eq(role.getId()), eq(AdminAuditService.CREATE), isNull(),
				argThat(after -> "app-delegated".equals(after.get("source")) && OPERATOR_ID.equals(after.get("operatorUserId"))
						&& TENANT_ID.equals(after.get("tenantId")) && "notes".equals(after.get("appCode"))
						&& "SELF".equals(after.get("dataScope"))
						&& List.of("notes.notes.task.edit", "notes.notes.task.menu").equals(after.get("permissionCodes"))));
		verify(adminAuditService).record(eq("role_permissions"), eq(role.getId()), eq(AdminAuditService.CREATE), isNull(), any());
		verify(delegatedAdminService).requireOperator(TENANT_ID, "notes", OPERATOR_ID, "createRole", Access.ROLE_CREATE);
		assertThat(role.getSource()).isEqualTo(RoleSources.USER);
		assertThat(role.getCreatedBy()).isEqualTo(OPERATOR_ID);
		assertThat(detail.getSource()).isEqualTo(RoleSources.USER);
		assertThat(detail.getCreatedBy()).isEqualTo(OPERATOR_ID);
		assertThat(detail.getCode()).isEqualTo(role.getCode());
		assertThat(detail.isEditable()).isTrue();
	}

	@Test
	void createRole_defaultsScopeToSelf_andAllowsNoPermissions() {
		service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("空角色", null, null));

		verify(roleMapper).insert(argThat(r -> DataScopes.SELF.equals(r.getDataScope())));
		verify(rolePermissionMapper, never()).insert(any());
	}

	@Test
	void createRole_withoutRoleManage_isRejected() {
		canManageRoles = false;

		assertReason(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", null, "SELF")),
				"NO_ROLE_MANAGE_PERMISSION");
		verify(roleMapper, never()).insert(any());
	}

	@Test
	void createRole_rejectsNonDelegableSysCodes() {
		catalog.put("notes.sys.admin-email.manage", permission("notes.sys.admin-email.manage", "BUTTON"));
		for (String sys : List.of("notes.sys.role.manage", "notes.sys.admin-email.manage")) {
			operatorCodes.add(sys);
			assertReason(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", null, "SELF", sys)),
					"PERMISSION_CODE_INVALID");
		}
		verify(roleMapper, never()).insert(any());
	}

	@Test
	void createRole_allowsDelegableSysCodesOperatorHolds() {
		service.createRole(TENANT_ID, "notes", OPERATOR_ID,
				createRequest("子负责人", null, "SELF", "notes.sys.member.manage", "notes.sys.role.menu"));

		verify(rolePermissionMapper, times(2)).insert(any());
	}

	@Test
	void createRole_needsOnlyCreateCode_notEditOrDelete() {
		operatorCodes.remove("notes.sys.role.manage");
		operatorCodes.add("notes.sys.role.create");

		DelegatedRoleDetail detail = service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", null, "SELF"));

		assertThat(detail.isEditable()).isFalse();
		assertThat(detail.getUneditableReason()).isEqualTo("NO_ROLE_MANAGE_PERMISSION");
		assertThat(detail.isDeletable()).isFalse();
	}

	@Test
	void createRole_rejectsUnknownNonMenuButtonAndOtherAppCodes() {
		operatorCodes.add("notes.api.dm.task");
		operatorCodes.add("desk.menu");
		for (String bad : List.of("notes.nope", "notes.app.access", "notes.api.dm.task", "desk.menu")) {
			assertReason(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", null, "SELF", bad)),
					"PERMISSION_CODE_INVALID");
		}
		verify(roleMapper, never()).insert(any());
	}

	@Test
	void createRole_rejectsCodesOperatorDoesNotHold() {
		assertReason(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID,
				createRequest("x", null, "SELF", "notes.home.global.view")), "ROLE_EXCEEDS_OPERATOR_PERMISSIONS");
		verify(roleMapper, never()).insert(any());
	}

	@Test
	void createRole_rejectsWiderScope() {
		assertReason(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", null, "TENANT")),
				"ROLE_EXCEEDS_OPERATOR_SCOPE");
		verify(roleMapper, never()).insert(any());
	}

	@Test
	void createRole_validationErrorsAre400() {
		assertValidation(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("  ", null, "SELF")));
		assertValidation(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", null, "EVERYONE")));
		assertValidation(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x".repeat(257), null, "SELF")));
		assertValidation(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", "d".repeat(513), "SELF")));
		assertValidation(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, null));
		verify(roleMapper, never()).insert(any());
	}

	@Test
	void createRole_copyFrom_copiesEffectiveMenuButtonCodes_skippingSysCodes_andScope() {
		DelegatedRoleCreateRequest request = createRequest("复制负责人", null, null);
		request.setCopyFromRoleId(leaderRole.getId());

		service.createRole(TENANT_ID, "notes", OPERATOR_ID, request);

		verify(roleMapper).insert(argThat(r -> DataScopes.DEPT_AND_CHILDREN.equals(r.getDataScope())
				&& r.getIncludesRoleId() == null));
		ArgumentCaptor<RolePermission> bindings = ArgumentCaptor.forClass(RolePermission.class);
		verify(rolePermissionMapper, times(5)).insert(bindings.capture());
		// leader 自己的 dm 码、可委托的 sys 码 + 继承自 member 的 inquiry 码；旧码 role.manage 和 SCOPE 码不复制
		assertThat(bindings.getAllValues()).extracting(RolePermission::getPermissionId).containsExactlyInAnyOrder(
				catalog.get("notes.notes.task.menu").getId(), catalog.get("notes.notes.task.edit").getId(),
				catalog.get("notes.records.menu").getId(), catalog.get("notes.sys.member.manage").getId(),
				catalog.get("notes.sys.role.menu").getId());
	}

	@Test
	void createRole_copyFrom_hiddenRole_is404_andOutOfRange_is403() {
		DelegatedRoleCreateRequest request = createRequest("x", null, "SELF");
		request.setCopyFromRoleId(adminRole.getId());
		assertThatThrownBy(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.NOT_FOUND));

		request.setCopyFromRoleId(exceedRole.getId());
		assertReason(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, request), "ROLE_EXCEEDS_OPERATOR_PERMISSIONS");
		verify(roleMapper, never()).insert(any());
	}

	@Test
	void createRole_duplicateKey_isRoleCodeConflict409() {
		doThrow(new DuplicateKeyException("dup")).when(roleMapper).insert(any());

		assertThatThrownBy(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", null, "SELF")))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> {
					BusinessException be = (BusinessException) ex;
					assertThat(be.getCode()).isEqualTo(ErrorCodes.CONFLICT);
					assertThat(be.getData()).isEqualTo(Map.of("reasonCode", "ROLE_CODE_CONFLICT"));
				});
	}

	@Test
	void createRole_retriesGeneratedCodeOnCollision_thenGivesUp() {
		when(roleMapper.findByTenantIdAndAppIdAndCode(eq(TENANT_ID), eq(APP_ID), anyString()))
				.thenReturn(customRole, (Role) null);
		service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", null, "SELF"));
		verify(roleMapper, times(2)).findByTenantIdAndAppIdAndCode(eq(TENANT_ID), eq(APP_ID), anyString());

		when(roleMapper.findByTenantIdAndAppIdAndCode(eq(TENANT_ID), eq(APP_ID), anyString())).thenReturn(customRole);
		assertThatThrownBy(() -> service.createRole(TENANT_ID, "notes", OPERATOR_ID, createRequest("x", null, "SELF")))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.CONFLICT));
	}

	// ---- 修改 ----

	@Test
	void updateRole_replacesEditableDirectCodes_preservesApiScopeAndSysBindings_andAudits() {
		Permission sys = catalog.get("notes.sys.settings.menu");
		Permission scope = catalog.get("notes.app.access");
		Permission api = catalog.get("notes.api.dm.task");
		direct.put(customRole.getId(), List.of(catalog.get("notes.notes.task.menu"), sys, scope, api));
		operatorCodes.addAll(List.of("notes.sys.settings.menu", "notes.api.dm.task"));

		DelegatedRoleUpdateRequest request = updateRequest("新名字", "新描述", "SELF",
				"notes.notes.task.edit", "notes.records.menu", "notes.sys.settings.menu");
		service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(), request);

		verify(roleMapper).findByIdForUpdate(customRole.getId());
		verify(roleMapper).update(argThat(r -> "新名字".equals(r.getName()) && "新描述".equals(r.getDescription())
				&& APP_ID.equals(r.getAppId()) && "notes_custom_aaaa".equals(r.getCode())));
		verify(rolePermissionMapper).delete(customRole.getId(), catalog.get("notes.notes.task.menu").getId());
		verify(rolePermissionMapper, never()).delete(customRole.getId(), sys.getId());
		verify(rolePermissionMapper, never()).delete(customRole.getId(), scope.getId());
		verify(rolePermissionMapper, never()).delete(customRole.getId(), api.getId());
		ArgumentCaptor<RolePermission> inserted = ArgumentCaptor.forClass(RolePermission.class);
		verify(rolePermissionMapper, times(2)).insert(inserted.capture());
		assertThat(inserted.getAllValues()).extracting(RolePermission::getPermissionId).containsExactlyInAnyOrder(
				catalog.get("notes.notes.task.edit").getId(), catalog.get("notes.records.menu").getId());
		verify(adminAuditService).record(eq("roles"), eq(customRole.getId()), eq(AdminAuditService.UPDATE),
				argThat(before -> List.of("notes.notes.task.menu", "notes.sys.settings.menu").equals(before.get("permissionCodes"))),
				argThat(after -> "新名字".equals(after.get("name"))
						&& List.of("notes.notes.task.edit", "notes.records.menu", "notes.sys.settings.menu").equals(after.get("permissionCodes"))));
		verify(adminAuditService).record(eq("role_permissions"), eq(customRole.getId()), eq(AdminAuditService.UPDATE), any(), any());
	}

	@Test
	void updateRole_nullPermissionCodesAndScope_keepExisting() {
		service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(), updateRequest("改名", null, null));

		verify(roleMapper).update(argThat(r -> "改名".equals(r.getName()) && DataScopes.SELF.equals(r.getDataScope())
				&& r.getDescription() == null));
		verify(rolePermissionMapper, never()).delete(any(), any());
		verify(rolePermissionMapper, never()).insert(any());
	}

	@Test
	void updateRole_emptyPermissionCodes_clearsEditableLayer() {
		DelegatedRoleUpdateRequest request = updateRequest("x", null, "SELF");
		request.setPermissionCodes(List.of());

		service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(), request);

		verify(rolePermissionMapper).delete(customRole.getId(), catalog.get("notes.notes.task.menu").getId());
	}

	@Test
	void updateRole_builtinLocked_hiddenIs404() {
		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, memberRole.getId(), updateRequest("x", null, "SELF")),
				"BUILTIN_ROLE_LOCKED");
		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, leaderRole.getId(), updateRequest("x", null, "SELF")),
				"BUILTIN_ROLE_LOCKED");
		for (Role hidden : List.of(adminRole, userRole, tenantAdminRole, otherAppRole)) {
			assertThatThrownBy(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, hidden.getId(), updateRequest("x", null, "SELF")))
					.isInstanceOf(BusinessException.class)
					.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.NOT_FOUND));
		}
		verify(roleMapper, never()).update(any());
	}

	@Test
	void updateRole_operatorHoldsRole_rejected() {
		operatorRoles = List.of(leaderRole, customRole);

		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(), updateRequest("x", null, "SELF")),
				"OPERATOR_HOLDS_ROLE");
		verify(roleMapper, never()).update(any());
	}

	@Test
	void updateRole_existingRoleOutOfRange_rejected() {
		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, exceedRole.getId(), updateRequest("x", null, "SELF")),
				"ROLE_EXCEEDS_OPERATOR_PERMISSIONS");
		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, wideRole.getId(), updateRequest("x", null, "SELF")),
				"ROLE_EXCEEDS_OPERATOR_SCOPE");
		verify(roleMapper, never()).update(any());
	}

	@Test
	void updateRole_rejectsNewSysCode_codesOperatorLacks_andWiderScope() {
		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(),
				updateRequest("x", null, "SELF", "notes.sys.role.manage")), "PERMISSION_CODE_INVALID");
		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(),
				updateRequest("x", null, "SELF", "notes.home.global.view")), "ROLE_EXCEEDS_OPERATOR_PERMISSIONS");
		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(),
				updateRequest("x", null, "TENANT")), "ROLE_EXCEEDS_OPERATOR_SCOPE");
		assertValidation(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(),
				updateRequest("", null, "SELF")));
		assertValidation(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(),
				updateRequest("x", null, "ALL")));
		verify(roleMapper, never()).update(any());
	}

	@Test
	void updateRole_includerOutOfRange_rejected() {
		Role includer = role("notes_custom_includer", DataScopes.SELF, customRole.getId(), APP_ID);
		grant(includer, "notes.home.global.view");

		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(),
				updateRequest("x", null, "SELF", "notes.notes.task.menu")), "ROLE_EXCEEDS_OPERATOR_PERMISSIONS");

		grant(includer);
		includer.setDataScope(DataScopes.TENANT);
		assertReason(() -> service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(),
				updateRequest("x", null, "SELF", "notes.notes.task.menu")), "ROLE_EXCEEDS_OPERATOR_SCOPE");
		verify(roleMapper, never()).update(any());
	}

	@Test
	void updateRole_includerWithinRange_allowed() {
		role("notes_custom_includer", DataScopes.SELF, customRole.getId(), APP_ID);

		service.updateRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId(), updateRequest("x", null, "SELF", "notes.notes.task.edit"));

		verify(roleMapper).update(any());
	}

	// ---- 删除 ----

	@Test
	void deleteRole_removesRoleAndPermissions_withAudit() {
		service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId());

		verify(roleMapper).findByIdForUpdate(customRole.getId());
		verify(rolePermissionMapper).deleteByRoleId(customRole.getId());
		verify(roleMapper).deleteById(customRole.getId());
		verify(adminAuditService).record(eq("roles"), eq(customRole.getId()), eq(AdminAuditService.DELETE),
				argThat(before -> "app-delegated".equals(before.get("source"))
						&& List.of("notes.notes.task.menu").equals(before.get("permissionCodes"))), isNull());
		verify(adminAuditService).record(eq("role_permissions"), eq(customRole.getId()), eq(AdminAuditService.DELETE), any(), isNull());
	}

	@Test
	void deleteRole_withMembers_orInherited_rejected() {
		when(roleMapper.countAssignedUsers(customRole.getId())).thenReturn(2L);
		assertThatThrownBy(() -> service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId()))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getData())
						.isEqualTo(Map.of("reasonCode", "ROLE_HAS_MEMBERS", "memberCount", 2L)));

		when(roleMapper.countAssignedUsers(customRole.getId())).thenReturn(0L);
		role("notes_custom_includer", DataScopes.SELF, customRole.getId(), APP_ID);
		assertReason(() -> service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId()), "ROLE_INHERITED_BY_OTHERS");
		verify(roleMapper, never()).deleteById(any());
	}

	@Test
	void deleteRole_builtin_held_outOfRange_noPermission_rejected() {
		assertReason(() -> service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, memberRole.getId()), "BUILTIN_ROLE_LOCKED");
		assertReason(() -> service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, exceedRole.getId()), "ROLE_EXCEEDS_OPERATOR_PERMISSIONS");
		operatorRoles = List.of(leaderRole, customRole);
		assertReason(() -> service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId()), "OPERATOR_HOLDS_ROLE");
		canManageRoles = false;
		assertReason(() -> service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, customRole.getId()), "NO_ROLE_MANAGE_PERMISSION");
		assertThatThrownBy(() -> service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, adminRole.getId()))
				.isInstanceOf(BusinessException.class);
		verify(roleMapper, never()).deleteById(any());
	}

	@Test
	void deleteRole_hiddenRole_is404() {
		assertThatThrownBy(() -> service.deleteRole(TENANT_ID, "notes", OPERATOR_ID, tenantAdminRole.getId()))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.NOT_FOUND));
		verify(roleMapper, never()).deleteById(any());
	}

	// ---- helpers ----

	private Role findRole(UUID id) {
		return tenantRoles.stream().filter(r -> r.getId().equals(id)).findFirst().orElse(null);
	}

	private Role role(String code, String scope, UUID includesRoleId, UUID appId) {
		Role role = new Role();
		role.setId(UUID.randomUUID());
		role.setTenantId(TENANT_ID);
		role.setAppId(appId);
		role.setCode(code);
		role.setName(code);
		role.setDataScope(scope);
		role.setIncludesRoleId(includesRoleId);
		tenantRoles.add(role);
		return role;
	}

	private void grant(Role role, String... codes) {
		List<Permission> permissions = new ArrayList<>();
		for (String code : codes) {
			permissions.add(catalog.get(code));
		}
		direct.put(role.getId(), permissions);
	}

	private static Permission permission(String code, String kind) {
		Permission permission = new Permission();
		permission.setId(UUID.randomUUID());
		permission.setCode(code);
		permission.setName(code);
		permission.setKind(kind);
		permission.setAppCode(code.substring(0, code.indexOf('.')));
		return permission;
	}

	private static DelegatedRoleCreateRequest createRequest(String name, String description, String scope, String... codes) {
		DelegatedRoleCreateRequest request = new DelegatedRoleCreateRequest();
		request.setName(name);
		request.setDescription(description);
		request.setDataScope(scope);
		request.setPermissionCodes(List.of(codes));
		return request;
	}

	private static DelegatedRoleUpdateRequest updateRequest(String name, String description, String scope, String... codes) {
		DelegatedRoleUpdateRequest request = new DelegatedRoleUpdateRequest();
		request.setName(name);
		request.setDescription(description);
		request.setDataScope(scope);
		request.setPermissionCodes(codes.length == 0 ? null : List.of(codes));
		return request;
	}

	private static DelegatedRoleDetail byCode(List<DelegatedRoleDetail> roles, String code) {
		return roles.stream().filter(r -> code.equals(r.getCode())).findFirst().orElseThrow();
	}

	private static void assertReason(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String reasonCode) {
		assertThatThrownBy(call)
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> {
					BusinessException be = (BusinessException) ex;
					assertThat(be.getCode()).isEqualTo(ErrorCodes.FORBIDDEN);
					assertThat(be.getData()).isEqualTo(Map.of("reasonCode", reasonCode));
				});
	}

	private static void assertValidation(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call)
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.VALIDATION_FAILED));
	}
}
