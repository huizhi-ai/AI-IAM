package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserExternalId;
import com.iam.domain.UserOrgUnitView;
import com.iam.domain.UserRoleGrantView;
import com.iam.dto.DelegatedAddMemberRequest;
import com.iam.dto.DelegatedMemberItem;
import com.iam.dto.DelegatedMemberLookupResponse;
import com.iam.dto.DelegatedPermissionItem;
import com.iam.dto.DelegatedReplaceRolesRequest;
import com.iam.dto.DelegatedRoleItem;
import com.iam.mapper.AppAccessQueryMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.mapper.UserRoleMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AppDelegatedAdminServiceTest {

	private static final UUID TENANT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
	private static final UUID APP_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
	private static final UUID OPERATOR_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
	private static final UUID MEMBER_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
	private static final UUID LEADER_ROLE_ID = UUID.fromString("55555555-5555-5555-5555-555555555555");
	private static final UUID MEMBER_ROLE_ID = UUID.fromString("66666666-6666-6666-6666-666666666666");
	private static final UUID USER_ROLE_ID = UUID.fromString("77777777-7777-7777-7777-777777777777");
	private static final UUID ADMIN_ROLE_ID = UUID.fromString("88888888-8888-8888-8888-888888888888");
	private static final UUID PEER_LEAD_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa1");
	private static final UUID DIRECTOR_OP_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa2");
	private static final UUID DIRECTOR_TARGET_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa3");
	private static final UUID OUTREACH_LEAD_ROLE_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa4");
	private static final UUID DIRECTOR_ROLE_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa5");
	private static final UUID ADMIN_OP_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa6");
	private static final UUID ADMIN_TARGET_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa7");
	private static final String MEMBER_EMAIL = "member@example.com";

	@Mock private AppAdminService appAdminService;
	@Mock private UserMapper userMapper;
	@Mock private TenantMembershipMapper tenantMembershipMapper;
	@Mock private UserAppAssignmentMapper userAppAssignmentMapper;
	@Mock private RoleMapper roleMapper;
	@Mock private PermissionMapper permissionMapper;
	@Mock private UserRoleMapper userRoleMapper;
	@Mock private AppAccessQueryMapper appAccessQueryMapper;
	@Mock private UserExternalIdMapper userExternalIdMapper;
	@Mock private AdminAuditService adminAuditService;
	@Mock private UserOrgMembershipMapper userOrgMembershipMapper;

	@Mock private AppDefaultRoles appDefaultRoles;
	@Mock private com.iam.security.PrincipalLiveCache principalLiveCache;

	@InjectMocks
	private AppDelegatedAdminService service;

	private App app;
	private User operator;
	private User member;
	private Role memberRole;
	private Role userRole;
	private Role leaderRole;
	private Role adminRole;

	@BeforeEach
	void setUp() {
		app = new App();
		app.setId(APP_ID);
		app.setCode("notes");
		app.setEnabled(true);
		when(appAdminService.requireEnabledAppByCode(TENANT_ID, "notes")).thenReturn(app);

		operator = user(OPERATOR_ID, "leader@example.com", "负责人");
		member = user(MEMBER_ID, MEMBER_EMAIL, "成员");
		when(userMapper.findById(OPERATOR_ID)).thenReturn(operator);
		when(userMapper.findById(MEMBER_ID)).thenReturn(member);
		when(userMapper.findAllByEmailIgnoreCase(MEMBER_EMAIL)).thenReturn(List.of(member));

		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, OPERATOR_ID)).thenReturn(activeMembership(OPERATOR_ID));
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, MEMBER_ID)).thenReturn(activeMembership(MEMBER_ID));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(new UserAppAssignment());

		memberRole = role(MEMBER_ROLE_ID, "member", "普通成员", DataScopes.SELF, null);
		userRole = role(USER_ROLE_ID, "user", "示例应用员工", DataScopes.SELF, null);
		leaderRole = role(LEADER_ROLE_ID, "leader", "示例应用负责人", DataScopes.DEPT_AND_CHILDREN, MEMBER_ROLE_ID);
		adminRole = role(ADMIN_ROLE_ID, "admin", "管理员", DataScopes.SELF, USER_ROLE_ID);

		when(roleMapper.findById(MEMBER_ROLE_ID)).thenReturn(memberRole);
		when(roleMapper.findById(USER_ROLE_ID)).thenReturn(userRole);
		when(roleMapper.findById(LEADER_ROLE_ID)).thenReturn(leaderRole);
		when(roleMapper.findById(ADMIN_ROLE_ID)).thenReturn(adminRole);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "member")).thenReturn(memberRole);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "user")).thenReturn(userRole);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "leader")).thenReturn(leaderRole);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "admin")).thenReturn(adminRole);
		when(roleMapper.findByTenantId(TENANT_ID)).thenReturn(List.of(memberRole, userRole, leaderRole, adminRole));
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(leaderRole, memberRole, userRole));

		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(
						permission("notes.sys.member.manage", "成员管理", "BUTTON"),
						permission("notes.sys.settings.menu", "系统设置", "MENU"),
						permission("notes.records.menu", "记录", "MENU"),
						permission("notes.records.task.edit", "编辑自己的任务", "BUTTON")));
		when(permissionMapper.findEffectiveByRoleId(MEMBER_ROLE_ID))
				.thenReturn(List.of(
						permission("notes.records.menu", "记录", "MENU"),
						permission("notes.records.task.edit", "编辑自己的任务", "BUTTON")));
		when(permissionMapper.findEffectiveByRoleId(LEADER_ROLE_ID))
				.thenReturn(List.of(
						permission("notes.sys.member.manage", "成员管理", "BUTTON"),
						permission("notes.sys.settings.menu", "系统设置", "MENU")));
		when(permissionMapper.findEffectiveByRoleId(USER_ROLE_ID)).thenReturn(List.of(permission("notes.app.access", "开通应用", "SCOPE")));
		when(permissionMapper.findEffectiveByRoleId(ADMIN_ROLE_ID)).thenReturn(List.of(permission("notes.admin.access", "后台", "SCOPE")));
		when(permissionMapper.findAll()).thenReturn(List.of(
				permission("notes.sys.member.manage", "成员管理", "BUTTON"),
				permission("notes.records.menu", "记录", "MENU"),
				permission("notes.app.access", "开通应用", "SCOPE"),
				permission("desk.menu", "示例应用菜单", "MENU")));

		when(appAccessQueryMapper.findOrgTreePeopleIds(TENANT_ID, OPERATOR_ID)).thenReturn(List.of(OPERATOR_ID, MEMBER_ID));
		when(userRoleMapper.findByTenantIdAndUserIdAndRoleId(any(), any(), any())).thenReturn(null);
		when(userExternalIdMapper.findByTenantIdAndSystemAndUserIds(eq(TENANT_ID), eq("notes"), any()))
				.thenReturn(List.of());
	}

	@Test
	void rejects_whenOperatorLacksMemberManage() {
		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(permission("notes.records.menu", "记录", "MENU")));

		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);
		assertThatThrownBy(() -> service.addMember(TENANT_ID, "notes", OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("操作人没有成员管理权限");
	}

	@Test
	void viewOnlyOperator_canListRolesAndMembers_butCannotWrite() {
		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(permission("notes.sys.role.menu", "角色权限", "MENU")));
		when(userAppAssignmentMapper.findAssignedUserIds(TENANT_ID, APP_ID)).thenReturn(List.of(OPERATOR_ID, MEMBER_ID));
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(memberRole));

		List<DelegatedRoleItem> roles = service.listRoles(TENANT_ID, "notes", OPERATOR_ID);
		List<DelegatedMemberItem> members = service.listMembers(TENANT_ID, "notes", OPERATOR_ID, null);

		assertThat(roles).isNotEmpty().noneMatch(DelegatedRoleItem::isAssignable);
		assertThat(itemByCode(roles, "member").getUnassignableReason()).isEqualTo("操作人没有成员管理权限");
		assertThat(members).extracting(DelegatedMemberItem::getUserId).contains(MEMBER_ID);
		assertThat(members).noneMatch(DelegatedMemberItem::isManageable);
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);
		assertThatThrownBy(() -> service.addMember(TENANT_ID, "notes", OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("操作人没有成员管理权限");
	}

	@Test
	void rejectsList_whenOperatorHasNeitherRoleMenuNorMemberManage() {
		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(permission("notes.records.menu", "记录", "MENU")));

		assertThatThrownBy(() -> service.listRoles(TENANT_ID, "notes", OPERATOR_ID))
				.isInstanceOf(BusinessException.class)
				.hasMessage("操作人没有角色权限页的查看权限");
	}

	@Test
	void manager_seesSubordinateAsManageable_butNotSelf() {
		when(userAppAssignmentMapper.findAssignedUserIds(TENANT_ID, APP_ID)).thenReturn(List.of(OPERATOR_ID, MEMBER_ID));
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(memberRole));

		List<DelegatedMemberItem> members = service.listMembers(TENANT_ID, "notes", OPERATOR_ID, null);

		assertThat(members).filteredOn(m -> MEMBER_ID.equals(m.getUserId())).allMatch(DelegatedMemberItem::isManageable);
		assertThat(members).filteredOn(m -> OPERATOR_ID.equals(m.getUserId())).noneMatch(DelegatedMemberItem::isManageable);
	}

	@Test
	void listPermissions_onlyAppMenuAndButton_withGrantedFlag() {
		List<DelegatedPermissionItem> items = service.listPermissions(TENANT_ID, "notes", OPERATOR_ID);

		assertThat(items).extracting(DelegatedPermissionItem::getCode)
				.containsExactly("notes.records.menu", "notes.sys.member.manage");
		assertThat(items).allMatch(DelegatedPermissionItem::isGranted);
	}

	@Test
	void listRoles_marksLeaderAndAdminUnassignable() {
		List<DelegatedRoleItem> items = service.listRoles(TENANT_ID, "notes", OPERATOR_ID);

		DelegatedRoleItem memberItem = itemByCode(items, "member");
		DelegatedRoleItem leaderItem = itemByCode(items, "leader");
		DelegatedRoleItem adminItem = itemByCode(items, "admin");
		assertThat(memberItem.isAssignable()).isTrue();
		assertThat(leaderItem.isAssignable()).isFalse();
		assertThat(leaderItem.getUnassignableReason()).isEqualTo("不能授予负责人或管理员角色");
		assertThat(adminItem.isAssignable()).isFalse();
	}

	@Test
	void addMember_assignsAppAndDefaultMemberRole() {
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(" Member@example.com ");

		DelegatedMemberItem result = service.addMember(TENANT_ID, "notes", OPERATOR_ID, request);

		assertThat(result.getUserId()).isEqualTo(MEMBER_ID);
		verify(userAppAssignmentMapper).insert(any());
		verify(userRoleMapper, times(2)).insert(any());
		verify(adminAuditService).record(eq("user_app_assignments"), eq(MEMBER_ID), eq(AdminAuditService.CREATE), any(), any());
	}

	/** 没有 member、也没有配置默认角色时，不再替换成产品角色。 */
	@Test
	void addMember_missingMemberRole_doesNotInventProductRoles() {
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "member")).thenReturn(null);
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);

		assertThatThrownBy(() -> service.addMember(TENANT_ID, "notes", OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class);
		verify(userRoleMapper, never()).insert(argThat(ur -> !USER_ROLE_ID.equals(ur.getRoleId())));
	}

	@Test
	void addMember_unknownEmail_tellsUserToLoginFromFxiaoke() {
		when(userMapper.findAllByEmailIgnoreCase("missing@example.com")).thenReturn(List.of());
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail("missing@example.com");

		assertThatThrownBy(() -> service.addMember(TENANT_ID, "notes", OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("请先从纷享登录一次");
		verify(userAppAssignmentMapper, never()).insert(any());
	}

	@Test
	void addMember_rejectsAssigningLeader() {
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);
		request.setRoleCodes(List.of("leader"));

		assertThatThrownBy(() -> service.addMember(TENANT_ID, "notes", OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("不能授予负责人或管理员角色");
		verify(userAppAssignmentMapper, never()).insert(any());
	}

	@Test
	void addMember_targetOutsideOperatorOrgTree_isAllowed_membershipIgnoresOrgStructure() {
		// 操作人的部门树里没有目标成员：角色成员与组织架构无关，照样可以加
		when(appAccessQueryMapper.findOrgTreePeopleIds(TENANT_ID, OPERATOR_ID)).thenReturn(List.of(OPERATOR_ID));
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);

		DelegatedMemberItem result = service.addMember(TENANT_ID, "notes", OPERATOR_ID, request);

		assertThat(result.getUserId()).isEqualTo(MEMBER_ID);
		verify(userAppAssignmentMapper).insert(any());
		verifyNoInteractions(appAccessQueryMapper);
	}

	@Test
	void replaceAndRemove_targetOutsideOperatorOrgTree_isAllowed() {
		when(appAccessQueryMapper.findOrgTreePeopleIds(TENANT_ID, OPERATOR_ID)).thenReturn(List.of(OPERATOR_ID));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(userRole));
		DelegatedReplaceRolesRequest replace = new DelegatedReplaceRolesRequest();
		replace.setRoleCodes(List.of("member"));

		service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, replace);
		service.removeMember(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID);

		verify(userAppAssignmentMapper).delete(TENANT_ID, MEMBER_ID, APP_ID);
	}

	@Test
	void listMembers_notFilteredByOperatorOrgRange() {
		UUID stranger = UUID.fromString("99999999-9999-9999-9999-999999999999");
		when(userMapper.findById(stranger)).thenReturn(user(stranger, "far@example.com", "外部门"));
		when(userAppAssignmentMapper.findAssignedUserIds(TENANT_ID, APP_ID)).thenReturn(List.of(OPERATOR_ID, MEMBER_ID, stranger));
		when(appAccessQueryMapper.findOrgTreePeopleIds(TENANT_ID, OPERATOR_ID)).thenReturn(List.of(OPERATOR_ID));

		List<DelegatedMemberItem> members = service.listMembers(TENANT_ID, "notes", OPERATOR_ID, null);

		assertThat(members).extracting(DelegatedMemberItem::getUserId).contains(OPERATOR_ID, MEMBER_ID, stranger);
		assertThat(members).filteredOn(m -> stranger.equals(m.getUserId())).allMatch(DelegatedMemberItem::isManageable);
	}

	@Test
	void lookup_anyActiveTenantMember_isInScope() {
		when(appAccessQueryMapper.findOrgTreePeopleIds(TENANT_ID, OPERATOR_ID)).thenReturn(List.of(OPERATOR_ID));

		assertThat(service.lookupMember(TENANT_ID, "notes", OPERATOR_ID, MEMBER_EMAIL).isInScope()).isTrue();
	}

	@Test
	void addMember_configuredDefaults_grantedOnFirstAssignment_skippingUnassignable() {
		Role outreachNotes = role(UUID.randomUUID(), "field_rep", "业务员", DataScopes.SELF, null);
		Role director = role(UUID.randomUUID(), "notes_director", "总负责人", DataScopes.TENANT, null);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "field_rep")).thenReturn(outreachNotes);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "notes_director")).thenReturn(director);
		when(roleMapper.findById(outreachNotes.getId())).thenReturn(outreachNotes);
		when(roleMapper.findById(director.getId())).thenReturn(director);
		when(permissionMapper.findEffectiveByRoleId(outreachNotes.getId()))
				.thenReturn(List.of(permission("notes.records.menu", "记录", "MENU")));
		when(appDefaultRoles.isConfigured("notes")).thenReturn(true);
		when(appDefaultRoles.configured("notes")).thenReturn(List.of("field_rep", "notes_director", "missing"));
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);

		service.addMember(TENANT_ID, "notes", OPERATOR_ID, request);

		// user（入场券）+ field_rep；notes_director 范围比操作人宽、missing 不存在 → 跳过；不再默认给 member
		verify(userRoleMapper).insert(argThat(ur -> USER_ROLE_ID.equals(ur.getRoleId())));
		verify(userRoleMapper).insert(argThat(ur -> outreachNotes.getId().equals(ur.getRoleId())));
		verify(userRoleMapper, never()).insert(argThat(ur -> director.getId().equals(ur.getRoleId())));
		verify(userRoleMapper, never()).insert(argThat(ur -> MEMBER_ROLE_ID.equals(ur.getRoleId())));
	}

	@Test
	void addMember_configuredDefaults_notReappliedWhenAlreadyAssigned() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(appDefaultRoles.isConfigured("notes")).thenReturn(true);
		when(appDefaultRoles.configured("notes")).thenReturn(List.of("member"));
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);

		service.addMember(TENANT_ID, "notes", OPERATOR_ID, request);

		verify(userAppAssignmentMapper, never()).insert(any());
		verify(userRoleMapper, never()).insert(argThat(ur -> MEMBER_ROLE_ID.equals(ur.getRoleId())));
		verify(appDefaultRoles, never()).configured("notes");
	}

	@Test
	void addMember_explicitRoles_winOverConfiguredDefaults() {
		when(appDefaultRoles.isConfigured("notes")).thenReturn(true);
		when(appDefaultRoles.configured("notes")).thenReturn(List.of("field_rep"));
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);
		request.setRoleCodes(List.of("member"));

		service.addMember(TENANT_ID, "notes", OPERATOR_ID, request);

		verify(userRoleMapper).insert(argThat(ur -> MEMBER_ROLE_ID.equals(ur.getRoleId())));
		verify(appDefaultRoles, never()).configured("notes");
	}

	@Test
	void addMember_rejectsExistingLeader() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(leaderRole));
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);

		assertThatThrownBy(() -> service.addMember(TENANT_ID, "notes", OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("不能调整负责人或管理员的权限");
	}

	@Test
	void addMember_rejectsRoleWhosePermissionsExceedOperator() {
		Role extra = role(UUID.fromString("99999999-9999-9999-9999-999999999999"), "ops", "运营", DataScopes.SELF, null);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "ops")).thenReturn(extra);
		when(permissionMapper.findEffectiveByRoleId(extra.getId()))
				.thenReturn(List.of(permission("notes.home.global.view", "全局总览", "MENU")));
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);
		request.setRoleCodes(List.of("ops"));

		assertThatThrownBy(() -> service.addMember(TENANT_ID, "notes", OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("只能授予自己拥有的权限");
	}

	@Test
	void lookup_returnsProvisionHintWhenMissing() {
		when(userMapper.findAllByEmailIgnoreCase("missing@example.com")).thenReturn(List.of());

		DelegatedMemberLookupResponse response = service.lookupMember(TENANT_ID, "notes", OPERATOR_ID, "missing@example.com");

		assertThat(response.isFound()).isFalse();
		assertThat(response.getMessage()).isEqualTo("请先从纷享登录一次");
	}

	@Test
	void lookup_flagsExistingMemberInScope() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(memberRole, userRole));

		DelegatedMemberLookupResponse response = service.lookupMember(TENANT_ID, "notes", OPERATOR_ID, MEMBER_EMAIL);

		assertThat(response.isFound()).isTrue();
		assertThat(response.isInScope()).isTrue();
		assertThat(response.isAuthorized()).isTrue();
		assertThat(response.getRoleCodes()).containsExactly("member", "user");
	}

	@Test
	void listMembers_filtersByEmailAndMapsNotesUserId() {
		when(userAppAssignmentMapper.findAssignedUserIds(TENANT_ID, APP_ID))
				.thenReturn(List.of(OPERATOR_ID, MEMBER_ID));
		UserExternalId ext = new UserExternalId();
		ext.setUserId(MEMBER_ID);
		ext.setExternalId("notes-1001");
		when(userExternalIdMapper.findByTenantIdAndSystemAndUserIds(eq(TENANT_ID), eq("notes"), any()))
				.thenReturn(List.of(ext));

		List<DelegatedMemberItem> items = service.listMembers(TENANT_ID, "notes", OPERATOR_ID, "MEMBER@");

		assertThat(items).hasSize(1);
		assertThat(items.get(0).getUserId()).isEqualTo(MEMBER_ID);
		assertThat(items.get(0).getExternalUserId()).isEqualTo("notes-1001");
	}

	@Test
	void replaceRoles_keepsUserRole_andRemovesOthers() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		Role extra = role(UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"), "ops", "运营", DataScopes.SELF, null);
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new ArrayList<>(List.of(memberRole, userRole, extra)));
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "ops")).thenReturn(extra);
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("member"));

		service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, request);

		verify(userRoleMapper).delete(TENANT_ID, MEMBER_ID, extra.getId());
		verify(userRoleMapper, never()).delete(TENANT_ID, MEMBER_ID, USER_ROLE_ID);
		verify(userRoleMapper, never()).delete(TENANT_ID, MEMBER_ID, MEMBER_ROLE_ID);
	}

	@Test
	void replaceRoles_rejectsSelf() {
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("member"));

		assertThatThrownBy(() -> service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("不能调整自己的角色");
	}

	@Test
	void removeMember_deletesAppAssignmentAndAppRoles() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(memberRole, userRole));

		service.removeMember(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID);

		verify(userRoleMapper).delete(TENANT_ID, MEMBER_ID, MEMBER_ROLE_ID);
		verify(userRoleMapper).delete(TENANT_ID, MEMBER_ID, USER_ROLE_ID);
		verify(userAppAssignmentMapper).delete(TENANT_ID, MEMBER_ID, APP_ID);
		verify(adminAuditService).record(eq("user_app_assignments"), eq(MEMBER_ID), eq(AdminAuditService.DELETE), any(), any());
	}

	@Test
	void tenantScope_canAddAnyoneInTenant() {
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(role(UUID.randomUUID(), "tenant-admin", "租户", DataScopes.TENANT, null), memberRole));
		when(appAccessQueryMapper.findOrgTreePeopleIds(any(), any())).thenReturn(List.of());
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);

		DelegatedMemberItem result = service.addMember(TENANT_ID, "notes", OPERATOR_ID, request);

		assertThat(result.getUserId()).isEqualTo(MEMBER_ID);
		verify(userAppAssignmentMapper).insert(any());
	}

	@Test
	void listPermissions_delegableSysCodes_onlyTheWhitelist() {
		when(permissionMapper.findAll()).thenReturn(List.of(
				permission("notes.sys.member.manage", "成员管理", "BUTTON"),
				permission("notes.sys.settings.menu", "系统设置", "MENU"),
				permission("notes.sys.role.menu", "角色权限", "MENU"),
				permission("notes.sys.role.create", "新建角色", "BUTTON"),
				permission("notes.sys.role.edit", "编辑角色", "BUTTON"),
				permission("notes.sys.role.delete", "删除角色", "BUTTON"),
				permission("notes.sys.role.manage", "管理角色", "BUTTON"),
				permission("notes.sys.admin-email.manage", "管理员邮箱", "BUTTON"),
				permission("notes.records.menu", "记录", "MENU")));

		List<DelegatedPermissionItem> items = service.listPermissions(TENANT_ID, "notes", OPERATOR_ID);

		assertThat(items).filteredOn(DelegatedPermissionItem::isDelegable)
				.extracting(DelegatedPermissionItem::getCode)
				.containsExactlyInAnyOrder("notes.sys.member.manage", "notes.sys.settings.menu", "notes.sys.role.menu",
						"notes.sys.role.create", "notes.sys.role.edit", "notes.sys.role.delete", "notes.records.menu");
		assertThat(items).filteredOn(i -> !i.isDelegable()).extracting(DelegatedPermissionItem::getCode)
				.containsExactlyInAnyOrder("notes.sys.role.manage", "notes.sys.admin-email.manage");
	}

	@Test
	void isDelegableCode_rules() {
		assertThat(AppDelegatedAdminService.isDelegableCode("notes", "notes.tasks.task.menu")).isTrue();
		assertThat(AppDelegatedAdminService.isDelegableCode("notes", "notes.tasks.template.menu")).isTrue();
		assertThat(AppDelegatedAdminService.isDelegableCode("notes", "notes.records.template.edit")).isTrue();
		assertThat(AppDelegatedAdminService.isDelegableCode("notes", "notes.sys.role.edit")).isTrue();
		for (String code : java.util.List.of("notes.tasks.global.view", "notes.tasks.task.global.view", "notes.tasks.item.global.view",
				"notes.records.global.view", "notes.records.task.global.view", "notes.records.item.global.view",
				"notes.notes.global.view", "notes.notes.task.global.view", "notes.notes.item.global.view", "notes.notes.template.global.view",
				"notes.notes.global.dept-filter", "notes.template.global.view", "notes.tasks.task.edit")) {
			assertThat(AppDelegatedAdminService.isDelegableCode("notes", code)).as(code).isTrue();
		}
		assertThat(AppDelegatedAdminService.isLegacyEmailTemplateCode("notes.template.global.view")).isFalse();
		assertThat(AppDelegatedAdminService.isDelegableCode("notes", "notes.sys.role.manage")).isFalse();
		assertThat(AppDelegatedAdminService.isDelegableCode("notes", "notes.sys.crm.manage")).isFalse();
		assertThat(AppDelegatedAdminService.isDelegableCode("notes", "notes.template.email.menu")).isFalse();
		assertThat(AppDelegatedAdminService.isDelegableCode("notes", "notes.template.email.edit")).isFalse();
	}

	@Test
	void listMembers_addsDepartmentNamesAndAssignedAt_inOneBatch() {
		when(userAppAssignmentMapper.findAssignedUserIds(TENANT_ID, APP_ID)).thenReturn(List.of(OPERATOR_ID, MEMBER_ID));
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(memberRole, userRole));
		OffsetDateTime early = OffsetDateTime.parse("2026-01-02T03:04:05+08:00");
		OffsetDateTime late = OffsetDateTime.parse("2026-03-01T00:00:00+08:00");
		when(userRoleMapper.findGrantsByTenantIdAndUserIdsForApp(eq(TENANT_ID), any(), eq(APP_ID))).thenReturn(List.of(
				grant(MEMBER_ID, USER_ROLE_ID, "user", APP_ID, late),
				grant(MEMBER_ID, MEMBER_ROLE_ID, "member", APP_ID, early)));
		when(userOrgMembershipMapper.findOrgUnitViewsByUserIds(eq(TENANT_ID), any())).thenReturn(List.of(
				orgView(MEMBER_ID, "一组", "ACTIVE"),
				orgView(MEMBER_ID, "已撤销部门", "DISABLED"),
				orgView(MEMBER_ID, "示例组", "ACTIVE"),
				orgView(MEMBER_ID, "一组", "ACTIVE")));

		List<DelegatedMemberItem> items = service.listMembers(TENANT_ID, "notes", OPERATOR_ID, null);

		DelegatedMemberItem item = items.stream().filter(i -> MEMBER_ID.equals(i.getUserId())).findFirst().orElseThrow();
		assertThat(item.getDepartmentNames()).containsExactly("一组", "示例组");
		assertThat(item.getAssignedAt()).isEqualTo(early);
		assertThat(item.getRoleAssignedAt()).containsEntry("member", early).containsEntry("user", late);
		assertThat(item.isEditable()).isTrue();
		assertThat(item.getUneditableReason()).isNull();
		DelegatedMemberItem self = items.stream().filter(i -> OPERATOR_ID.equals(i.getUserId())).findFirst().orElseThrow();
		assertThat(self.getDepartmentNames()).isEmpty();
		assertThat(self.getAssignedAt()).isNull();
		assertThat(self.getUneditableReason()).isEqualTo("MEMBER_IS_SELF");
		verify(userRoleMapper, times(1)).findGrantsByTenantIdAndUserIdsForApp(eq(TENANT_ID), any(), eq(APP_ID));
		verify(userOrgMembershipMapper, times(1)).findOrgUnitViewsByUserIds(eq(TENANT_ID), any());
	}

	@Test
	void listMembers_marksHiddenAdminHolders_notEditable() {
		UUID tenantAdminRoleId = UUID.randomUUID();
		when(userAppAssignmentMapper.findAssignedUserIds(TENANT_ID, APP_ID)).thenReturn(List.of(MEMBER_ID));
		when(userRoleMapper.findGrantsByTenantIdAndUserIdsForApp(eq(TENANT_ID), any(), eq(APP_ID))).thenReturn(List.of(
				grant(MEMBER_ID, tenantAdminRoleId, "tenant.admin", null, OffsetDateTime.parse("2025-01-01T00:00:00Z")),
				grant(MEMBER_ID, MEMBER_ROLE_ID, "member", APP_ID, OffsetDateTime.parse("2026-01-01T00:00:00Z"))));

		DelegatedMemberItem item = service.listMembers(TENANT_ID, "notes", OPERATOR_ID, null).get(0);

		assertThat(item.isEditable()).isFalse();
		assertThat(item.isManageable()).isFalse();
		assertThat(item.getUneditableReason()).isEqualTo("MEMBER_HAS_HIDDEN_ADMIN_ROLE");
		// 租户级角色不计入本应用的添加时间
		assertThat(item.getAssignedAt()).isEqualTo(OffsetDateTime.parse("2026-01-01T00:00:00Z"));
		assertThat(item.getRoleAssignedAt()).containsOnlyKeys("member");
	}

	@Test
	void listMembers_reasonCodes_forLeaderAndNoManagePermission() {
		when(userAppAssignmentMapper.findAssignedUserIds(TENANT_ID, APP_ID)).thenReturn(List.of(MEMBER_ID));
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(leaderRole));

		assertThat(service.listMembers(TENANT_ID, "notes", OPERATOR_ID, null).get(0).getUneditableReason())
				.isEqualTo("MEMBER_IS_PRIVILEGED");

		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(permission("notes.sys.role.menu", "角色权限", "MENU")));
		assertThat(service.listMembers(TENANT_ID, "notes", OPERATOR_ID, null).get(0).getUneditableReason())
				.isEqualTo("NO_MEMBER_MANAGE_PERMISSION");
	}

	@Test
	void replaceRoles_rejectsMemberHoldingNotesAdmin_withReasonCode() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(adminRole, userRole));
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("member"));

		assertThatThrownBy(() -> service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, request))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertReason(ex, "MEMBER_IS_SAME_OR_HIGHER_MANAGER"));
		verify(userRoleMapper, never()).delete(any(), any(), any());
	}

	@Test
	void removeMember_rejectsMemberHoldingTenantLevelRole_withReasonCode() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		Role tenantAdmin = role(UUID.randomUUID(), "tenant.admin", "租户管理员", DataScopes.TENANT, null);
		tenantAdmin.setAppId(null);
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(tenantAdmin, memberRole));

		assertThatThrownBy(() -> service.removeMember(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertReason(ex, "MEMBER_HAS_HIDDEN_ADMIN_ROLE"));
		verify(userAppAssignmentMapper, never()).delete(any(), any(), any());
	}

	@Test
	void addMember_rejectsExistingNotesAdmin_withReasonCode() {
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(adminRole));
		DelegatedAddMemberRequest request = new DelegatedAddMemberRequest();
		request.setEmail(MEMBER_EMAIL);

		assertThatThrownBy(() -> service.addMember(TENANT_ID, "notes", OPERATOR_ID, request))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertReason(ex, "MEMBER_IS_SAME_OR_HIGHER_MANAGER"));
	}

	@Test
	void replaceRoles_neverDeletesTenantLevelRoles() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		Role tenantLevel = role(UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"), "crm.viewer", "租户级", DataScopes.SELF, null);
		tenantLevel.setAppId(null);
		Role extra = role(UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"), "ops", "运营", DataScopes.SELF, null);
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(memberRole, userRole, extra));
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("member"));
		// 断言过滤逻辑：即使查询返回了租户级角色，也只删本应用的
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(memberRole, userRole, extra))
				.thenReturn(List.of(memberRole, userRole, extra, tenantLevel));

		service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, request);

		verify(userRoleMapper).delete(TENANT_ID, MEMBER_ID, extra.getId());
		verify(userRoleMapper, never()).delete(TENANT_ID, MEMBER_ID, tenantLevel.getId());
	}

	@Test
	void removeMember_onlyDeletesAppRoles() {
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		Role tenantLevel = role(UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"), "crm.viewer", "租户级", DataScopes.SELF, null);
		tenantLevel.setAppId(null);
		// 第一次给 assertManageable（不含租户级，避免被当成隐藏管理员拦下），之后返回含租户级的完整列表
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(memberRole, userRole))
				.thenReturn(List.of(memberRole, userRole, tenantLevel));

		service.removeMember(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID);

		verify(userRoleMapper).delete(TENANT_ID, MEMBER_ID, MEMBER_ROLE_ID);
		verify(userRoleMapper).delete(TENANT_ID, MEMBER_ID, USER_ROLE_ID);
		verify(userRoleMapper, never()).delete(TENANT_ID, MEMBER_ID, tenantLevel.getId());
	}

	@Test
	void requireOperator_roleManage_requiresRoleManageCode() {
		assertThatThrownBy(() -> service.requireOperator(TENANT_ID, "notes", OPERATOR_ID, "createRole",
				AppDelegatedAdminService.Access.ROLE_MANAGE))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertReason(ex, "NO_ROLE_MANAGE_PERMISSION"));

		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(permission("notes.sys.role.manage", "管理角色", "BUTTON")));
		AppDelegatedAdminService.OperatorContext ctx = service.requireOperator(TENANT_ID, "notes", OPERATOR_ID,
				"createRole", AppDelegatedAdminService.Access.ROLE_MANAGE);
		assertThat(ctx.canManageRoles()).isTrue();
		assertThat(ctx.canManage()).isFalse();
		assertThat(ctx.roles()).contains(leaderRole);
		// role.manage 也能读角色页
		assertThat(service.listRoles(TENANT_ID, "notes", OPERATOR_ID)).isNotEmpty();
		// 旧码 role.manage = 新建 + 编辑 + 删除
		assertThat(ctx.canCreateRoles()).isTrue();
		assertThat(ctx.canEditRoles()).isTrue();
		assertThat(ctx.canDeleteRoles()).isTrue();
	}

	@Test
	void requireOperator_granularRoleCodes_eachGateOnlyItsOperation() {
		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(permission("notes.sys.role.edit", "编辑角色", "BUTTON")));

		AppDelegatedAdminService.OperatorContext ctx = service.requireOperator(TENANT_ID, "notes", OPERATOR_ID,
				"updateRole", AppDelegatedAdminService.Access.ROLE_EDIT);
		assertThat(ctx.canEditRoles()).isTrue();
		assertThat(ctx.canCreateRoles()).isFalse();
		assertThat(ctx.canDeleteRoles()).isFalse();
		assertThatThrownBy(() -> service.requireOperator(TENANT_ID, "notes", OPERATOR_ID, "createRole",
				AppDelegatedAdminService.Access.ROLE_CREATE))
				.satisfies(ex -> assertReason(ex, "NO_ROLE_MANAGE_PERMISSION"));
		assertThatThrownBy(() -> service.requireOperator(TENANT_ID, "notes", OPERATOR_ID, "deleteRole",
				AppDelegatedAdminService.Access.ROLE_DELETE))
				.satisfies(ex -> assertReason(ex, "NO_ROLE_MANAGE_PERMISSION"));

		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(permission("notes.sys.role.create", "新建角色", "BUTTON"),
						permission("notes.sys.role.delete", "删除角色", "BUTTON")));
		assertThat(service.requireOperator(TENANT_ID, "notes", OPERATOR_ID, "createRole",
				AppDelegatedAdminService.Access.ROLE_CREATE).canCreateRoles()).isTrue();
		assertThat(service.requireOperator(TENANT_ID, "notes", OPERATOR_ID, "deleteRole",
				AppDelegatedAdminService.Access.ROLE_DELETE).canDeleteRoles()).isTrue();
		assertThatThrownBy(() -> service.requireOperator(TENANT_ID, "notes", OPERATOR_ID, "updateRole",
				AppDelegatedAdminService.Access.ROLE_EDIT))
				.satisfies(ex -> assertReason(ex, "NO_ROLE_MANAGE_PERMISSION"));
		// 有任一细分写码就能看角色页
		assertThat(service.listRoles(TENANT_ID, "notes", OPERATOR_ID)).isNotEmpty();
	}

	@Test
	void lead_cannotAssignReplaceOrRemovePeerLead() {
		Role outreachLead = outreachLeadRole();
		User peer = stubActiveUser(PEER_LEAD_ID, "zenas@example.com", "同级负责人");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(List.of(outreachLead, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(userMapper.findAllByEmailIgnoreCase(peer.getEmail())).thenReturn(List.of(peer));

		DelegatedAddMemberRequest add = new DelegatedAddMemberRequest();
		add.setEmail(peer.getEmail());
		add.setRoleCodes(List.of("member"));
		assertPeerLeadBlocked(() -> service.addMember(TENANT_ID, "notes", OPERATOR_ID, add));

		DelegatedReplaceRolesRequest replace = new DelegatedReplaceRolesRequest();
		replace.setRoleCodes(List.of("member"));
		assertPeerLeadBlocked(() -> service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, PEER_LEAD_ID, replace));

		assertPeerLeadBlocked(() -> service.removeMember(TENANT_ID, "notes", OPERATOR_ID, PEER_LEAD_ID));
		verify(userAppAssignmentMapper, never()).delete(TENANT_ID, PEER_LEAD_ID, APP_ID);
		verify(userRoleMapper, never()).delete(eq(TENANT_ID), eq(PEER_LEAD_ID), any());
	}

	@Test
	void lead_canPromotePlainNotesToLead() {
		Role outreachLead = outreachLeadRole();
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(memberRole, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("team_lead"));

		service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, request);

		verify(userRoleMapper).insert(argThat(ur -> OUTREACH_LEAD_ROLE_ID.equals(ur.getRoleId())));
	}

	@Test
	void lead_canStillManagePlainNotes() {
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID)).thenReturn(List.of(memberRole, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("member"));

		service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, request);

		verify(userRoleMapper, never()).delete(eq(TENANT_ID), eq(MEMBER_ID), eq(MEMBER_ROLE_ID));
	}

	@Test
	void director_canModifyLead() {
		Role outreachLead = outreachLeadRole();
		Role director = directorRole();
		stubDirectorOperator();
		User lead = stubActiveUser(PEER_LEAD_ID, "lead@example.com", "负责人");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(List.of(outreachLead, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("team_lead"));

		service.replaceRoles(TENANT_ID, "notes", DIRECTOR_OP_ID, PEER_LEAD_ID, request);

		verify(adminAuditService).record(eq("user_roles"), eq(PEER_LEAD_ID), eq(AdminAuditService.UPDATE), any(), any());
	}

	@Test
	void director_canModifyLead_evenWhenLeadAlsoHoldsTenantWideNonManagerRole() {
		Role outreachLead = outreachLeadRole();
		directorRole();
		stubDirectorOperator();
		UUID viewAllId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaab1");
		Role viewAll = role(viewAllId, "notes_custom_view_all", "全部", DataScopes.TENANT, null);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "notes_custom_view_all")).thenReturn(viewAll);
		when(permissionMapper.findEffectiveByRoleId(viewAllId))
				.thenReturn(List.of(permission("notes.records.menu", "记录", "MENU")));
		stubActiveUser(PEER_LEAD_ID, "lead@example.com", "负责人");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(List.of(outreachLead, viewAll, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("team_lead", "notes_custom_view_all"));

		service.replaceRoles(TENANT_ID, "notes", DIRECTOR_OP_ID, PEER_LEAD_ID, request);

		verify(adminAuditService).record(eq("user_roles"), eq(PEER_LEAD_ID), eq(AdminAuditService.UPDATE), any(), any());
	}
	@Test
	void leadWithTenantWideNonManagerRole_cannotModifyPeerLeadWithSameStack() {
		Role outreachLead = outreachLeadRole();
		Role viewAll = tenantWideNonManagerRole();
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(leaderRole, viewAll, memberRole, userRole));
		stubActiveUser(PEER_LEAD_ID, "zenas@example.com", "同级负责人");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(List.of(outreachLead, viewAll, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("notes_custom_view_all"));

		assertPeerLeadBlocked(() -> service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, PEER_LEAD_ID, request));
		assertPeerLeadBlocked(() -> service.removeMember(TENANT_ID, "notes", OPERATOR_ID, PEER_LEAD_ID));
		verify(userRoleMapper, never()).delete(eq(TENANT_ID), eq(PEER_LEAD_ID), any());
	}

	@Test
	void leadWithTenantWideNonManagerRole_cannotModifyPlainPeerLead() {
		Role outreachLead = outreachLeadRole();
		Role viewAll = tenantWideNonManagerRole();
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(leaderRole, viewAll, memberRole, userRole));
		stubActiveUser(PEER_LEAD_ID, "zenas@example.com", "同级负责人");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(List.of(outreachLead, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("member"));

		assertPeerLeadBlocked(() -> service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, PEER_LEAD_ID, request));
		assertPeerLeadBlocked(() -> service.removeMember(TENANT_ID, "notes", OPERATOR_ID, PEER_LEAD_ID));
		verify(userRoleMapper, never()).delete(eq(TENANT_ID), eq(PEER_LEAD_ID), any());
	}

	/** 自定义「全部」：全公司范围、不带任何管理权限码。 */
	private Role tenantWideNonManagerRole() {
		UUID id = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaab2");
		Role role = role(id, "notes_custom_view_all", "全部", DataScopes.TENANT, null);
		when(roleMapper.findById(id)).thenReturn(role);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "notes_custom_view_all")).thenReturn(role);
		when(permissionMapper.findEffectiveByRoleId(id))
				.thenReturn(List.of(permission("notes.records.menu", "记录", "MENU")));
		return role;
	}
	@Test
	void appAdmin_canAssignReplaceAndRemoveDirector() {
		Role director = directorRole();
		stubAdminOperator();
		User target = stubActiveUser(DIRECTOR_TARGET_ID, "director-target@example.com", "总负责人");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, DIRECTOR_TARGET_ID, APP_ID))
				.thenReturn(List.of(director, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, DIRECTOR_TARGET_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(userMapper.findAllByEmailIgnoreCase(target.getEmail())).thenReturn(List.of(target));

		DelegatedAddMemberRequest add = new DelegatedAddMemberRequest();
		add.setEmail(target.getEmail());
		add.setRoleCodes(List.of("member"));
		service.addMember(TENANT_ID, "notes", ADMIN_OP_ID, add);

		DelegatedReplaceRolesRequest replace = new DelegatedReplaceRolesRequest();
		replace.setRoleCodes(List.of("member"));
		service.replaceRoles(TENANT_ID, "notes", ADMIN_OP_ID, DIRECTOR_TARGET_ID, replace);

		service.removeMember(TENANT_ID, "notes", ADMIN_OP_ID, DIRECTOR_TARGET_ID);
		verify(userRoleMapper, atLeastOnce()).delete(TENANT_ID, DIRECTOR_TARGET_ID, DIRECTOR_ROLE_ID);
		verify(userAppAssignmentMapper).delete(TENANT_ID, DIRECTOR_TARGET_ID, APP_ID);
	}

	@Test
	void director_cannotModifyAppAdmin() {
		stubDirectorOperator();
		User target = stubActiveUser(ADMIN_TARGET_ID, "app-admin-target@example.com", "应用管理员");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, ADMIN_TARGET_ID, APP_ID))
				.thenReturn(List.of(adminRole, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, ADMIN_TARGET_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("member"));

		assertPeerLeadBlocked(() -> service.replaceRoles(TENANT_ID, "notes", DIRECTOR_OP_ID, ADMIN_TARGET_ID, request));
		assertPeerLeadBlocked(() -> service.removeMember(TENANT_ID, "notes", DIRECTOR_OP_ID, ADMIN_TARGET_ID));
		verify(userAppAssignmentMapper, never()).delete(TENANT_ID, ADMIN_TARGET_ID, APP_ID);
	}

	@Test
	void appAdmin_cannotModifyAnotherAppAdmin() {
		stubAdminOperator();
		User peer = stubActiveUser(ADMIN_TARGET_ID, "peer-admin@example.com", "另一位应用管理员");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, ADMIN_TARGET_ID, APP_ID))
				.thenReturn(List.of(adminRole, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, ADMIN_TARGET_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("member"));

		assertPeerLeadBlocked(() -> service.replaceRoles(TENANT_ID, "notes", ADMIN_OP_ID, ADMIN_TARGET_ID, request));
		assertPeerLeadBlocked(() -> service.removeMember(TENANT_ID, "notes", ADMIN_OP_ID, ADMIN_TARGET_ID));
		verify(userAppAssignmentMapper, never()).delete(TENANT_ID, ADMIN_TARGET_ID, APP_ID);
	}

	@Test
	void director_cannotModifyAnotherDirector() {
		Role director = directorRole();
		stubDirectorOperator();
		User peer = stubActiveUser(DIRECTOR_TARGET_ID, "peer-director@example.com", "另一位总负责人");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, DIRECTOR_TARGET_ID, APP_ID))
				.thenReturn(List.of(director, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, DIRECTOR_TARGET_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("field_rep"));

		assertPeerLeadBlocked(() -> service.replaceRoles(TENANT_ID, "notes", DIRECTOR_OP_ID, DIRECTOR_TARGET_ID, request));
		assertPeerLeadBlocked(() -> service.removeMember(TENANT_ID, "notes", DIRECTOR_OP_ID, DIRECTOR_TARGET_ID));
		verify(userAppAssignmentMapper, never()).delete(TENANT_ID, DIRECTOR_TARGET_ID, APP_ID);
	}

	@Test
	void listAndLookup_peerLead_areUnaffected() {
		Role outreachLead = outreachLeadRole();
		User peer = stubActiveUser(PEER_LEAD_ID, "zenas@example.com", "同级负责人");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, PEER_LEAD_ID, APP_ID))
				.thenReturn(List.of(outreachLead, userRole));
		when(userAppAssignmentMapper.findAssignedUserIds(TENANT_ID, APP_ID)).thenReturn(List.of(OPERATOR_ID, PEER_LEAD_ID));
		when(userMapper.findAllByEmailIgnoreCase(peer.getEmail())).thenReturn(List.of(peer));

		List<DelegatedMemberItem> members = service.listMembers(TENANT_ID, "notes", OPERATOR_ID, null);
		assertThat(members).filteredOn(m -> PEER_LEAD_ID.equals(m.getUserId())).isNotEmpty();

		DelegatedMemberLookupResponse lookup = service.lookupMember(TENANT_ID, "notes", OPERATOR_ID, peer.getEmail());
		assertThat(lookup.isFound()).isTrue();
	}

	@Test
	void replaceRoles_preservesUnownedExistingRole_whenAddingAssignableRole() {
		Role inquiryNotes = inquiryNotesRole();
		Role dmLead = dmLeadRole();
		stubDmLeadOperatorPermissions();
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(inquiryNotes, userRole));
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("reviewer", "notes_lead"));

		service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, request);

		verify(userRoleMapper, never()).delete(TENANT_ID, MEMBER_ID, inquiryNotes.getId());
		verify(userRoleMapper, never()).delete(TENANT_ID, MEMBER_ID, USER_ROLE_ID);
		verify(userRoleMapper).insert(argThat(ur -> dmLead.getId().equals(ur.getRoleId())));
	}

	@Test
	void replaceRoles_rejectsRemovingUnownedExistingRole() {
		Role inquiryNotes = inquiryNotesRole();
		stubDmLeadOperatorPermissions();
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(inquiryNotes, userRole));
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("user"));

		assertThatThrownBy(() -> service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("只能授予自己拥有的权限");
		verify(userRoleMapper, never()).delete(any(), any(), any());
		verify(userRoleMapper, never()).insert(any());
	}

	@Test
	void replaceRoles_rejectsAddingUnownedRole() {
		Role extra = role(UUID.fromString("99999999-9999-9999-9999-999999999999"), "ops", "运营", DataScopes.SELF, null);
		when(roleMapper.findById(extra.getId())).thenReturn(extra);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "ops")).thenReturn(extra);
		when(permissionMapper.findEffectiveByRoleId(extra.getId()))
				.thenReturn(List.of(permission("notes.home.global.view", "全局总览", "MENU")));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(memberRole, userRole));
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("member", "ops"));

		assertThatThrownBy(() -> service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("只能授予自己拥有的权限");
		verify(userRoleMapper, never()).delete(any(), any(), any());
		verify(userRoleMapper, never()).insert(any());
	}

	@Test
	void replaceRoles_unchangedOnly_isNoOpSuccess() {
		Role inquiryNotes = inquiryNotesRole();
		stubDmLeadOperatorPermissions();
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, MEMBER_ID, APP_ID))
				.thenReturn(List.of(inquiryNotes, userRole));
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("reviewer"));

		service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, MEMBER_ID, request);

		verify(userRoleMapper, never()).delete(TENANT_ID, MEMBER_ID, inquiryNotes.getId());
		verify(userRoleMapper, never()).delete(TENANT_ID, MEMBER_ID, USER_ROLE_ID);
		verify(adminAuditService).record(eq("user_roles"), eq(MEMBER_ID), eq(AdminAuditService.UPDATE), any(), any());
	}

	@Test
	void replaceRoles_sameLevelManager_stillForbidden() {
		Role dmLead = dmLeadRole();
		stubDmLeadOperatorPermissions();
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(dmLead, userRole));
		User peer = stubActiveUser(PEER_LEAD_ID, "dm-peer@example.com", "同级DM负责人");
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, peer.getId(), APP_ID))
				.thenReturn(List.of(dmLead, userRole));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, peer.getId(), APP_ID))
				.thenReturn(new UserAppAssignment());
		DelegatedReplaceRolesRequest request = new DelegatedReplaceRolesRequest();
		request.setRoleCodes(List.of("notes_lead"));

		assertPeerLeadBlocked(() -> service.replaceRoles(TENANT_ID, "notes", OPERATOR_ID, peer.getId(), request));
		verify(userRoleMapper, never()).delete(any(), any(), any());
		verify(userRoleMapper, never()).insert(any());
	}

	private Role inquiryNotesRole() {
		UUID id = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa8");
		Role role = role(id, "reviewer", "记录员", DataScopes.SELF, null);
		when(roleMapper.findById(id)).thenReturn(role);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "reviewer")).thenReturn(role);
		when(permissionMapper.findEffectiveByRoleId(id))
				.thenReturn(List.of(
						permission("notes.records.menu", "记录", "MENU"),
						permission("notes.records.task.edit", "编辑自己的任务", "BUTTON")));
		return role;
	}

	private Role dmLeadRole() {
		UUID id = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaa9");
		Role role = role(id, "notes_lead", "示例负责人", DataScopes.DEPT_AND_CHILDREN, null);
		when(roleMapper.findById(id)).thenReturn(role);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "notes_lead")).thenReturn(role);
		when(permissionMapper.findEffectiveByRoleId(id))
				.thenReturn(List.of(
						permission("notes.sys.member.manage", "成员管理", "BUTTON"),
						permission("notes.sys.settings.menu", "系统设置", "MENU"),
						permission("notes.notes.menu", "示例", "MENU")));
		return role;
	}

	private void stubDmLeadOperatorPermissions() {
		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, OPERATOR_ID, APP_ID))
				.thenReturn(List.of(
						permission("notes.sys.member.manage", "成员管理", "BUTTON"),
						permission("notes.sys.settings.menu", "系统设置", "MENU"),
						permission("notes.notes.menu", "示例", "MENU")));
	}

	private Role outreachLeadRole() {
		Role role = role(OUTREACH_LEAD_ROLE_ID, "team_lead", "负责人", DataScopes.DEPT_AND_CHILDREN, null);
		when(roleMapper.findById(OUTREACH_LEAD_ROLE_ID)).thenReturn(role);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "team_lead")).thenReturn(role);
		when(permissionMapper.findEffectiveByRoleId(OUTREACH_LEAD_ROLE_ID))
				.thenReturn(List.of(
						permission("notes.sys.member.manage", "成员管理", "BUTTON"),
						permission("notes.sys.settings.menu", "系统设置", "MENU")));
		return role;
	}

	private Role directorRole() {
		Role role = role(DIRECTOR_ROLE_ID, "notes_director", "示例应用总负责人", DataScopes.TENANT, null);
		when(roleMapper.findById(DIRECTOR_ROLE_ID)).thenReturn(role);
		when(roleMapper.findByTenantIdAndAppIdAndCode(TENANT_ID, APP_ID, "notes_director")).thenReturn(role);
		when(permissionMapper.findEffectiveByRoleId(DIRECTOR_ROLE_ID))
				.thenReturn(List.of(
						permission("notes.sys.member.manage", "成员管理", "BUTTON"),
						permission("notes.sys.settings.menu", "系统设置", "MENU"),
						permission("notes.sys.role.create", "新建角色", "BUTTON"),
						permission("notes.records.menu", "记录", "MENU"),
						permission("notes.records.task.edit", "编辑自己的任务", "BUTTON")));
		return role;
	}

	private void stubAdminOperator() {
		adminRole.setDataScope(DataScopes.TENANT);
		stubActiveUser(ADMIN_OP_ID, "app-admin@example.com", "应用管理员");
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, ADMIN_OP_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, ADMIN_OP_ID, APP_ID))
				.thenReturn(List.of(adminRole, userRole));
		var adminPerms = List.of(
				permission("notes.admin.access", "后台", "SCOPE"),
				permission("notes.sys.member.manage", "成员管理", "BUTTON"),
				permission("notes.sys.settings.menu", "系统设置", "MENU"),
				permission("notes.sys.role.create", "新建角色", "BUTTON"),
				permission("notes.records.menu", "记录", "MENU"),
				permission("notes.records.task.edit", "编辑自己的任务", "BUTTON"));
		when(permissionMapper.findEffectiveByRoleId(ADMIN_ROLE_ID)).thenReturn(adminPerms);
		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, ADMIN_OP_ID, APP_ID)).thenReturn(adminPerms);
	}

	private void stubDirectorOperator() {
		Role director = directorRole();
		stubActiveUser(DIRECTOR_OP_ID, "director@example.com", "总负责人");
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(TENANT_ID, DIRECTOR_OP_ID, APP_ID))
				.thenReturn(new UserAppAssignment());
		when(roleMapper.findByTenantIdAndUserIdForApp(TENANT_ID, DIRECTOR_OP_ID, APP_ID))
				.thenReturn(List.of(director, userRole));
		when(permissionMapper.findByTenantIdAndUserIdForApp(TENANT_ID, DIRECTOR_OP_ID, APP_ID))
				.thenReturn(List.of(
						permission("notes.sys.member.manage", "成员管理", "BUTTON"),
						permission("notes.sys.settings.menu", "系统设置", "MENU"),
						permission("notes.sys.role.create", "新建角色", "BUTTON"),
						permission("notes.records.menu", "记录", "MENU"),
						permission("notes.records.task.edit", "编辑自己的任务", "BUTTON")));
	}

	private User stubActiveUser(UUID id, String email, String name) {
		User u = user(id, email, name);
		when(userMapper.findById(id)).thenReturn(u);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TENANT_ID, id)).thenReturn(activeMembership(id));
		return u;
	}

	private static void assertPeerLeadBlocked(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
		assertThatThrownBy(call)
				.isInstanceOf(BusinessException.class)
				.hasMessage("不能修改同级或更高级负责人的角色")
				.satisfies(ex -> {
					BusinessException be = (BusinessException) ex;
					assertThat(be.getCode()).isEqualTo(com.iam.common.ErrorCodes.FORBIDDEN);
					assertThat(be.getData()).isEqualTo(java.util.Map.of("reasonCode", "MEMBER_IS_SAME_OR_HIGHER_MANAGER"));
				});
	}

	private static void assertReason(Throwable ex, String reasonCode) {
		BusinessException be = (BusinessException) ex;
		assertThat(be.getCode()).isEqualTo(com.iam.common.ErrorCodes.FORBIDDEN);
		assertThat(be.getData()).isEqualTo(java.util.Map.of("reasonCode", reasonCode));
	}

	private static UserRoleGrantView grant(UUID userId, UUID roleId, String code, UUID appId, OffsetDateTime at) {
		UserRoleGrantView view = new UserRoleGrantView();
		view.setUserId(userId);
		view.setRoleId(roleId);
		view.setRoleCode(code);
		view.setRoleAppId(appId);
		view.setGrantedAt(at);
		return view;
	}

	private static UserOrgUnitView orgView(UUID userId, String name, String status) {
		UserOrgUnitView view = new UserOrgUnitView();
		view.setUserId(userId);
		view.setTenantId(TENANT_ID);
		view.setOrgUnitId(UUID.randomUUID());
		view.setName(name);
		view.setStatus(status);
		return view;
	}

	private static DelegatedRoleItem itemByCode(List<DelegatedRoleItem> items, String code) {
		return items.stream().filter(item -> code.equals(item.getCode())).findFirst().orElseThrow();
	}

	private static User user(UUID id, String email, String name) {
		User user = new User();
		user.setId(id);
		user.setEmail(email);
		user.setDisplayName(name);
		user.setStatus("ACTIVE");
		return user;
	}

	private static TenantMembership activeMembership(UUID userId) {
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(TENANT_ID);
		membership.setUserId(userId);
		membership.setStatus("ACTIVE");
		return membership;
	}

	private static Role role(UUID id, String code, String name, String dataScope, UUID includesRoleId) {
		Role role = new Role();
		role.setId(id);
		role.setTenantId(TENANT_ID);
		role.setAppId(APP_ID);
		role.setCode(code);
		role.setName(name);
		role.setDataScope(dataScope);
		role.setIncludesRoleId(includesRoleId);
		return role;
	}

	private static Permission permission(String code, String name, String kind) {
		Permission permission = new Permission();
		permission.setCode(code);
		permission.setName(name);
		permission.setKind(kind);
		int dot = code.indexOf('.');
		permission.setAppCode(dot > 0 ? code.substring(0, dot) : code);
		return permission;
	}
}
