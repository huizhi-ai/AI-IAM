package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.OrgUnit;
import com.iam.domain.UserExternalId;
import com.iam.domain.UserOrgUnitView;
import com.iam.support.TestFixtures;
import com.iam.dto.AppUserAccessResponse;
import com.iam.dto.AppUsersByPermissionResponse;
import com.iam.dto.AppVisibleUsersResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.mapper.AppAccessQueryMapper;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AppAccessQueryServiceTest {

	@Mock private AppAdminService appAdminService;
	@Mock private UserMapper userMapper;
	@Mock private TenantMembershipMapper tenantMembershipMapper;
	@Mock private UserAppAssignmentMapper userAppAssignmentMapper;
	@Mock private RoleMapper roleMapper;
	@Mock private PermissionMapper permissionMapper;
	@Mock private UserOrgMembershipMapper userOrgMembershipMapper;
	@Mock private OrgUnitMapper orgUnitMapper;
	@Mock private AppAccessQueryMapper appAccessQueryMapper;
	@Mock private UserExternalIdMapper userExternalIdMapper;

	@Mock private ModuleDataScopeService moduleDataScopeService;

	@InjectMocks
	private AppAccessQueryService service;

	private final UUID tenantId = UUID.randomUUID();
	private final UUID userId = UUID.randomUUID();
	private final UUID appId = UUID.randomUUID();

	@BeforeEach
	void setUp() {
		User user = new User();
		user.setId(userId);
		user.setEmail("lead@example.com");
		user.setStatus("ACTIVE");
		when(userMapper.findById(userId)).thenReturn(user);
		TenantMembership membership = new TenantMembership();
		membership.setStatus("ACTIVE");
		when(tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId)).thenReturn(membership);
		App app = new App();
		app.setId(appId);
		app.setCode("notes");
		when(appAdminService.requireEnabledAppByCode(tenantId, "notes")).thenReturn(app);
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, appId))
				.thenReturn(new UserAppAssignment());
		when(userOrgMembershipMapper.findByTenantIdAndUserId(tenantId, userId)).thenReturn(List.of());
		when(orgUnitMapper.findByTenantId(tenantId)).thenReturn(List.of());
		when(userOrgMembershipMapper.findOrgUnitViewsByUserIds(eq(tenantId), any())).thenReturn(List.of());
	}

	@Test
	void access_onlyReturnsAppBoundCodes_andWidestScope() {
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId))
				.thenReturn(List.of(role("user", "SELF"), role("lead", "DEPT")));
		// Mapper 已按 app_code=notes 过滤，这里只 mock 本应用权限
		when(permissionMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId))
				.thenReturn(List.of(perm("notes.tasks.task.menu")));

		AppUserAccessResponse r = service.getAccess(tenantId, "notes", userId);

		assertThat(r.getPermissions()).containsExactly("notes.tasks.task.menu");
		assertThat(r.getDataScope()).isEqualTo("DEPT");
		assertThat(r.getRoles()).containsExactly("lead", "user");
	}

	@Test
	void access_includesPerModuleDataScopes_legacyDataScopeUnchanged() {
		List<Role> roles = List.of(role("team_lead", "DEPT_AND_CHILDREN"), role("reviewer", "SELF"));
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId)).thenReturn(roles);
		Map<String, String> scopes = new java.util.LinkedHashMap<>();
		scopes.put("outreach", "DEPT_AND_CHILDREN");
		scopes.put("inquiry", "SELF");
		scopes.put("dm", null);
		when(moduleDataScopeService.compute("notes", roles)).thenReturn(scopes);

		AppUserAccessResponse r = service.getAccess(tenantId, "notes", userId);

		assertThat(r.getDataScope()).isEqualTo("DEPT_AND_CHILDREN");
		assertThat(r.getDataScopes()).containsEntry("outreach", "DEPT_AND_CHILDREN")
				.containsEntry("inquiry", "SELF").containsEntry("dm", null);
	}

	@Test
	void visibleUsers_byModule_rejectsUnregisteredModule() {
		List<Role> roles = List.of(role("member", "DEPT_AND_CHILDREN"), role("reviewer", "SELF"));
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId)).thenReturn(roles);

		assertThatThrownBy(() -> service.getVisibleUsers(tenantId, "notes", userId, "Inquiry"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("未知模块");
	}

	@Test
	void visibleUsers_unknownModule_is400() {
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId)).thenReturn(List.of(role("user", "SELF")));

		assertThatThrownBy(() -> service.getVisibleUsers(tenantId, "notes", userId, "crm"))
				.isInstanceOf(com.iam.common.BusinessException.class)
				.hasMessageContaining("未知模块");
	}

	@Test
	void visibleUsers_tenantScope_returnsAllFlag() {
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId)).thenReturn(List.of(role("admin", "TENANT")));

		AppVisibleUsersResponse r = service.getVisibleUsers(tenantId, "notes", userId);

		assertThat(r.isAllUsers()).isTrue();
		assertThat(r.getUserIds()).isEmpty();
		assertThat(r.getExternalUserIds()).isEmpty();
		assertThat(r.getOrgUnitIds()).isEmpty();
		verify(userExternalIdMapper, never()).findByTenantIdAndSystemAndUserIds(any(), any(), any());
		verify(userOrgMembershipMapper, never()).findOrgUnitViewsByUserIds(any(), any());
		verify(orgUnitMapper, never()).findByTenantId(any());
	}

	@Test
	void listUsersByPermission_defaultsToAppAccess_andReturnsNotesExternalIds() {
		UUID peer = UUID.randomUUID();
		Permission access = new Permission();
		access.setCode("notes.app.access");
		access.setAppCode("notes");
		when(permissionMapper.findByCode("notes.app.access")).thenReturn(access);
		when(permissionMapper.findActiveAssignedUserIdsByPermissionCode(tenantId, appId, "notes.app.access"))
				.thenReturn(List.of(userId, peer));
		UserExternalId mapped = new UserExternalId();
		mapped.setUserId(peer);
		mapped.setExternalId("88");
		when(userExternalIdMapper.findByTenantIdAndSystemAndUserIds(eq(tenantId), eq("notes"), any()))
				.thenReturn(List.of(mapped));

		AppUsersByPermissionResponse r = service.listUsersByPermission(tenantId, "notes", null);

		assertThat(r.getApp()).isEqualTo("notes");
		assertThat(r.getPermissionCode()).isEqualTo("notes.app.access");
		assertThat(r.getUserIds()).containsExactly(userId, peer);
		assertThat(r.getExternalUserIds()).containsExactly("88");
	}

	@Test
	void listUsersByPermission_rejectsForeignAppCode() {
		Permission foreign = new Permission();
		foreign.setCode("crm.app.access");
		foreign.setAppCode("crm");
		when(permissionMapper.findByCode("crm.app.access")).thenReturn(foreign);

		assertThatThrownBy(() -> service.listUsersByPermission(tenantId, "notes", "crm.app.access"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("不属于应用");
	}

	@Test
	void visibleUsers_selfScope_onlySelf_noOrgQuery() {
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId)).thenReturn(List.of(role("user", "SELF")));
		when(userExternalIdMapper.findByTenantIdAndSystemAndUserIds(eq(tenantId), eq("notes"), any()))
				.thenReturn(List.of());

		AppVisibleUsersResponse r = service.getVisibleUsers(tenantId, "notes", userId);

		assertThat(r.getUserIds()).containsExactly(userId);
		assertThat(r.getExternalUserIds()).isEmpty();
		verify(appAccessQueryMapper, never()).findSameOrgUserIds(any(), any(), any());
	}

	@Test
	void visibleUsers_deptAndChildren_includesSelfAndTree() {
		UUID other = UUID.randomUUID();
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId))
				.thenReturn(List.of(role("lead", "DEPT_AND_CHILDREN")));
		when(appAccessQueryMapper.findOrgTreeUserIds(tenantId, userId, appId)).thenReturn(List.of(userId, other));
		when(userExternalIdMapper.findByTenantIdAndSystemAndUserIds(eq(tenantId), eq("notes"), any()))
				.thenReturn(List.of());

		AppVisibleUsersResponse r = service.getVisibleUsers(tenantId, "notes", userId);

		assertThat(r.isAllUsers()).isFalse();
		assertThat(r.getUserIds()).containsExactly(userId, other);
		assertThat(r.getExternalUserIds()).isEmpty();
	}

	@Test
	void visibleUsers_mapsExternalUserIds_andSkipsUnmapped() {
		UUID other = UUID.randomUUID();
		UUID unmapped = UUID.randomUUID();
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId))
				.thenReturn(List.of(role("leader", "DEPT_AND_CHILDREN")));
		when(appAccessQueryMapper.findOrgTreeUserIds(tenantId, userId, appId))
				.thenReturn(List.of(other, unmapped));
		when(userExternalIdMapper.findByTenantIdAndSystemAndUserIds(eq(tenantId), eq("notes"), any()))
				.thenReturn(List.of(external(userId, "101"), external(other, "202")));

		AppVisibleUsersResponse r = service.getVisibleUsers(tenantId, "notes", userId);

		assertThat(r.getUserIds()).containsExactly(userId, other, unmapped);
		assertThat(r.getExternalUserIds()).containsExactly("101", "202");
	}

	@Test
	void visibleUsers_orgUnitIds_dedupesMultiDeptAndSortsByPath() {
		UUID other = UUID.randomUUID();
		UUID salesId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2");
		UUID eastId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa3");
		UUID opsId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa9");
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId))
				.thenReturn(List.of(role("lead", "DEPT_AND_CHILDREN")));
		when(appAccessQueryMapper.findOrgTreeUserIds(tenantId, userId, appId)).thenReturn(List.of(userId, other));
		when(userExternalIdMapper.findByTenantIdAndSystemAndUserIds(eq(tenantId), eq("notes"), any()))
				.thenReturn(List.of());
		when(orgUnitMapper.findByTenantId(tenantId)).thenReturn(List.of(
				TestFixtures.orgUnit(salesId, tenantId, "sales", null, 1, "/root/sales"),
				TestFixtures.orgUnit(opsId, tenantId, "ops", null, 1, "/root/ops"),
				TestFixtures.orgUnit(eastId, tenantId, "east", salesId, 2, "/root/sales/east")));
		when(userOrgMembershipMapper.findOrgUnitViewsByUserIds(eq(tenantId), any())).thenReturn(List.of(
				view(userId, tenantId, salesId, "/root/sales", "ACTIVE"),
				view(userId, tenantId, salesId, "/root/sales", "ACTIVE"),
				view(other, tenantId, salesId, "/root/sales", "ACTIVE"),
				view(other, tenantId, eastId, "/root/sales/east", "ACTIVE"),
				view(other, tenantId, opsId, "/root/ops", "ACTIVE")));

		AppVisibleUsersResponse r = service.getVisibleUsers(tenantId, "notes", userId);

		assertThat(r.getOrgUnitIds()).containsExactly(opsId, salesId, eastId);
	}

	@Test
	void visibleUsers_orgUnitIds_filtersDisabledAndAncestorDisabled() {
		UUID other = UUID.randomUUID();
		UUID salesId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2");
		UUID disabledId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa4");
		UUID hiddenId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa5");
		when(roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, appId))
				.thenReturn(List.of(role("lead", "DEPT_AND_CHILDREN")));
		when(appAccessQueryMapper.findOrgTreeUserIds(tenantId, userId, appId)).thenReturn(List.of(userId, other));
		when(userExternalIdMapper.findByTenantIdAndSystemAndUserIds(eq(tenantId), eq("notes"), any()))
				.thenReturn(List.of());
		OrgUnit sales = TestFixtures.orgUnit(salesId, tenantId, "sales", null, 1, "/root/sales");
		OrgUnit disabled = TestFixtures.orgUnit(disabledId, tenantId, "disabled", null, 1, "/root/disabled");
		disabled.setStatus("DISABLED");
		OrgUnit hidden = TestFixtures.orgUnit(hiddenId, tenantId, "hidden", disabledId, 2, "/root/disabled/hidden");
		when(orgUnitMapper.findByTenantId(tenantId)).thenReturn(List.of(sales, disabled, hidden));
		when(userOrgMembershipMapper.findOrgUnitViewsByUserIds(eq(tenantId), any())).thenReturn(List.of(
				view(userId, tenantId, salesId, "/root/sales", "ACTIVE"),
				view(other, tenantId, hiddenId, "/root/disabled/hidden", "ACTIVE"),
				view(other, tenantId, disabledId, "/root/disabled", "DISABLED")));

		AppVisibleUsersResponse r = service.getVisibleUsers(tenantId, "notes", userId);

		assertThat(r.getOrgUnitIds()).containsExactly(salesId);
	}

	@Test
	void resolveVisibleOrgUnitIds_emptyUserIds_doesNotQuery() {
		assertThat(service.resolveVisibleOrgUnitIds(tenantId, List.of())).isEmpty();
		assertThat(service.resolveVisibleOrgUnitIds(tenantId, null)).isEmpty();
		verify(userOrgMembershipMapper, never()).findOrgUnitViewsByUserIds(any(), any());
		verify(orgUnitMapper, never()).findByTenantId(any());
	}

	@Test
	void visibleUsersResponse_serializesOrgUnitIdsAsEmptyArray() throws Exception {
		ObjectMapper mapper = new ObjectMapper();
		AppVisibleUsersResponse unset = new AppVisibleUsersResponse();
		assertThat(mapper.writeValueAsString(unset)).contains("\"orgUnitIds\":[]");
		assertThat(mapper.writeValueAsString(unset)).doesNotContain("\"orgUnitIds\":null");

		AppVisibleUsersResponse empty = new AppVisibleUsersResponse();
		empty.setOrgUnitIds(List.of());
		assertThat(mapper.writeValueAsString(empty)).contains("\"orgUnitIds\":[]");
	}

	@Test
	void rejects_whenAppNotAssigned() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, appId)).thenReturn(null);

		assertThatThrownBy(() -> service.getAccess(tenantId, "notes", userId))
				.isInstanceOf(BusinessException.class);
	}

	private static Role role(String code, String scope) {
		Role role = new Role();
		role.setCode(code);
		role.setDataScope(scope);
		return role;
	}

	private static Permission perm(String code) {
		Permission p = new Permission();
		p.setCode(code);
		return p;
	}

	private static UserOrgUnitView view(UUID userId, UUID tenantId, UUID orgUnitId, String path, String status) {
		UserOrgUnitView view = new UserOrgUnitView();
		view.setUserId(userId);
		view.setTenantId(tenantId);
		view.setOrgUnitId(orgUnitId);
		view.setPath(path);
		view.setStatus(status);
		return view;
	}

	private static UserExternalId external(UUID userId, String externalId) {
		UserExternalId row = new UserExternalId();
		row.setUserId(userId);
		row.setSystem("notes");
		row.setExternalId(externalId);
		return row;
	}
}
