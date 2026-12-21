package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.EmailNormalizer;
import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserExternalId;
import com.iam.domain.UserOrgUnitView;
import com.iam.domain.UserRole;
import com.iam.domain.UserRoleGrantView;
import com.iam.dto.DelegatedAddMemberRequest;
import com.iam.dto.DelegatedMemberItem;
import com.iam.dto.DelegatedMemberLookupResponse;
import com.iam.dto.DelegatedPermissionItem;
import com.iam.dto.DelegatedReplaceRolesRequest;
import com.iam.dto.DelegatedRoleItem;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.PrincipalLiveCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 业务系统「角色权限」页的委托管理：给本租户已有的在职 IAM 用户授予 / 移除本应用角色，不创建账号。
 * 角色成员与组织架构无关，不按操作人的部门范围限制授权对象；仍要求所授角色的权限码 ⊆ 操作人、数据范围不宽于操作人。
 * 不能修改同级或更高级负责人的角色：目标已持有成员/角色管理权限或本应用 admin 角色；
 * 比较时先看是否持有本应用 admin（更高一档），再比较 dataScope。因此同是 TENANT 时，admin 高于业务负责人角色。
 * 新增内部接口，不影响管理台现有 CRUD。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppDelegatedAdminService {

	public static final String SOURCE = "app-delegated";
	public static final String DEFAULT_MEMBER_ROLE = "member";
	/**
	 * 没指定角色、也没配置 {@code iam.app-default-roles.<app>} 时使用的角色。
	 * 公开版不预置产品角色；某个应用要换默认角色，写到配置里。
	 */
	static final Map<String, List<String>> LEGACY_MEMBER_REPLACEMENTS = Map.of();
	public static final String DEFAULT_USER_ROLE = "user";
	public static final String MEMBER_MANAGE_SUFFIX = ".sys.member.manage";
	/** 能打开「角色权限」页即可读角色、成员、权限列表；写操作仍要求 {@link #MEMBER_MANAGE_SUFFIX}。 */
	public static final String ROLE_MENU_SUFFIX = ".sys.role.menu";
	/** 旧码：新建 / 编辑 / 删除自建角色（委托角色接口）。保留兼容，等同于下面三个细分码之和；不能授予自建角色。 */
	public static final String ROLE_MANAGE_SUFFIX = ".sys.role.manage";
	/** 新建自建角色。 */
	public static final String ROLE_CREATE_SUFFIX = ".sys.role.create";
	/** 编辑自建角色（名称、描述、权限、数据范围）。 */
	public static final String ROLE_EDIT_SUFFIX = ".sys.role.edit";
	/** 删除自建角色。 */
	public static final String ROLE_DELETE_SUFFIX = ".sys.role.delete";
	/** 系统设置入口。 */
	public static final String SETTINGS_MENU_SUFFIX = ".sys.settings.menu";
	/**
	 * 可以经委托接口挂到自建角色上的 {@code <app>.sys.*} 码（仍要求操作人自己有）：系统设置入口、角色页查看、
	 * 角色新建/编辑/删除、成员管理。其余 sys 码（含旧码 role.manage、管理员邮箱、数据导入导出等）不可委托。
	 */
	public static final List<String> DELEGABLE_SYS_SUFFIXES = List.of(SETTINGS_MENU_SUFFIX, ".sys.role.menu",
			ROLE_CREATE_SUFFIX, ROLE_EDIT_SUFFIX, ROLE_DELETE_SUFFIX, ".sys.member.manage");
	/** {@code <app>.sys.*} 是管理码，只能由内置负责人/管理员或 IAM 后台授予，委托接口不能挂到自建角色上。 */
	public static final String SYS_CODE_INFIX = ".sys.";
	/** 本应用的管理员角色：应用侧不可见，持有者不能被委托接口调整。 */
	public static final String HIDDEN_ADMIN_ROLE_CODE = "admin";
	public static final Set<String> PRIVILEGED_ROLE_CODES = Set.of("admin", "leader");

	private static final String MSG_NOT_PROVISIONED = "请先从纷享登录一次";
	private static final String MSG_NO_MANAGE = "操作人没有成员管理权限";
	private static final String MSG_NO_VIEW = "操作人没有角色权限页的查看权限";
	private static final String MSG_NO_ROLE_MANAGE = "操作人没有角色管理权限";
	private static final String MSG_PRIVILEGED_TARGET = "不能调整负责人或管理员的权限";
	private static final String MSG_PRIVILEGED_ROLE = "不能授予负责人或管理员角色";
	private static final String MSG_WIDER_SCOPE = "不能授予比自己更宽的数据范围";
	private static final String MSG_PERM_SUBSET = "只能授予自己拥有的权限";
	private static final String MSG_SELF = "不能调整自己的角色";
	private static final String MSG_SAME_OR_HIGHER_MANAGER = "不能修改同级或更高级负责人的角色";
	private static final String MSG_NOT_MEMBER = "该用户尚未开通本应用";
	private static final String MSG_INACTIVE = "该账号已停用";
	private static final String MSG_NO_TENANT = "该用户尚未加入本租户";
	private static final String MSG_AMBIGUOUS_EMAIL = "该邮箱对应多个账号，请联系管理员";

	private final AppAdminService appAdminService;
	private final UserMapper userMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final UserAppAssignmentMapper userAppAssignmentMapper;
	private final RoleMapper roleMapper;
	private final PermissionMapper permissionMapper;
	private final UserRoleMapper userRoleMapper;
	private final UserExternalIdMapper userExternalIdMapper;
	private final AdminAuditService adminAuditService;
	private final UserOrgMembershipMapper userOrgMembershipMapper;
	private final AppDefaultRoles appDefaultRoles;
	private final PrincipalLiveCache principalLiveCache;

	public List<DelegatedPermissionItem> listPermissions(UUID tenantId, String appCode, UUID operatorUserId) {
		OperatorContext operator = requireOperator(tenantId, appCode, operatorUserId, "listPermissions", Access.VIEW);
		String boundApp = operator.app().getCode();
		return permissionMapper.findAll().stream()
				.filter(permission -> isMenuOrButton(permission) && boundApp.equals(permission.getAppCode()))
				.sorted(Comparator.comparing(Permission::getCode, Comparator.nullsLast(String::compareTo)))
				.map(permission -> toPermissionItem(permission, operator.permissionCodes().contains(permission.getCode()),
						isDelegableCode(boundApp, permission.getCode())))
				.toList();
	}

	public List<DelegatedRoleItem> listRoles(UUID tenantId, String appCode, UUID operatorUserId) {
		OperatorContext operator = requireOperator(tenantId, appCode, operatorUserId, "listRoles", Access.VIEW);
		return appRoles(operator).stream()
				.sorted(Comparator.comparing(Role::getCode, Comparator.nullsLast(String::compareTo)))
				.map(role -> toRoleItem(role, operator))
				.toList();
	}

	public List<DelegatedMemberItem> listMembers(UUID tenantId, String appCode, UUID operatorUserId, String email) {
		OperatorContext operator = requireOperator(tenantId, appCode, operatorUserId, "listMembers", Access.VIEW);
		List<UUID> assignedIds = userAppAssignmentMapper.findAssignedUserIds(tenantId, operator.app().getId());
		// 角色成员与组织架构无关：能进角色权限页的人看得到本租户所有已开通本应用的成员
		List<UUID> visibleIds = assignedIds == null ? List.of() : List.copyOf(assignedIds);
		if (visibleIds.isEmpty()) {
			return List.of();
		}
		String needle = StringUtils.hasText(email) ? email.trim().toLowerCase(Locale.ROOT) : null;
		Map<UUID, String> externalIds = resolveExternalIds(tenantId, operator.app().getCode(), visibleIds);
		Map<UUID, List<UserRoleGrantView>> grants = resolveGrants(operator, visibleIds);
		Map<UUID, List<String>> departments = resolveDepartmentNames(tenantId, visibleIds);
		return visibleIds.stream()
				.map(userMapper::findById)
				.filter(Objects::nonNull)
				.filter(user -> needle == null || containsIgnoreCase(user.getEmail(), needle))
				.map(user -> toMemberItem(operator, user, externalIds.get(user.getId()),
						grants.getOrDefault(user.getId(), List.of()),
						departments.getOrDefault(user.getId(), List.of())))
				.sorted(Comparator.comparing(DelegatedMemberItem::getEmail, Comparator.nullsLast(String::compareTo)))
				.toList();
	}

	public DelegatedMemberLookupResponse lookupMember(UUID tenantId, String appCode, UUID operatorUserId, String email) {
		OperatorContext operator = requireOperator(tenantId, appCode, operatorUserId, "lookupMember");
		String normalized = requireEmail(email, operator, "lookupMember");
		List<User> matches = userMapper.findAllByEmailIgnoreCase(normalized);
		DelegatedMemberLookupResponse response = new DelegatedMemberLookupResponse();
		response.setEmail(normalized);
		response.setRoleCodes(List.of());
		if (matches.isEmpty()) {
			response.setFound(false);
			response.setMessage(MSG_NOT_PROVISIONED);
			return response;
		}
		if (matches.size() > 1) {
			fail(operator, "lookupMember", normalized, null, MSG_AMBIGUOUS_EMAIL);
			throw BusinessException.badRequest(MSG_AMBIGUOUS_EMAIL);
		}
		User target = matches.get(0);
		return fillLookup(operator, target);
	}

	@Transactional
	public DelegatedMemberItem addMember(UUID tenantId, String appCode, UUID operatorUserId,
			DelegatedAddMemberRequest request) {
		OperatorContext operator = requireOperator(tenantId, appCode, operatorUserId, "addMember");
		String email = request == null ? null : request.getEmail();
		String normalized = requireEmail(email, operator, "addMember");
		User target = requireExistingUser(operator, normalized, "addMember");
		assertManageable(operator, target, "addMember", false);
		List<String> explicitCodes = request == null ? null : request.getRoleCodes();
		boolean hasExplicit = explicitCodes != null && explicitCodes.stream().anyMatch(StringUtils::hasText);
		// 没指定角色且配置了 iam.app-default-roles.<app>：按配置给默认角色（只在第一次开通时），否则给 member。
		boolean useConfiguredDefaults = !hasExplicit && appDefaultRoles.isConfigured(operator.app().getCode());
		List<String> requested = useConfiguredDefaults
				? new ArrayList<>()
				: resolveRequestedRoles(operator, explicitCodes, true);
		boolean alreadyAssigned = userAppAssignmentMapper
				.findByTenantIdAndUserIdAndAppId(tenantId, target.getId(), operator.app().getId()) != null;
		if (!alreadyAssigned) {
			assignApp(operator, target);
		}
		grantBaselineUserRole(operator, target);
		if (useConfiguredDefaults && !alreadyAssigned) {
			requested.addAll(assignableConfiguredDefaults(operator, target));
		}
		for (String roleCode : requested) {
			grantRole(operator, target, roleCode);
		}
		adminAuditService.record("user_app_assignments", target.getId(), AdminAuditService.CREATE,
				alreadyAssigned ? currentSnapshot(operator, target) : null,
				afterSnapshot(operator, target, requested, alreadyAssigned ? "ensure-roles" : "add"));
		return memberItem(operator, target);
	}

	@Transactional
	public DelegatedMemberItem replaceRoles(UUID tenantId, String appCode, UUID operatorUserId,
			UUID targetUserId, DelegatedReplaceRolesRequest request) {
		OperatorContext operator = requireOperator(tenantId, appCode, operatorUserId, "replaceRoles");
		User target = requireTargetUser(operator, targetUserId, "replaceRoles");
		assertManageable(operator, target, "replaceRoles", true);
		requireAssigned(operator, target, "replaceRoles");
		List<String> requested = normalizeRequestedRoleCodes(request == null ? null : request.getRoleCodes());
		// 只动本应用的角色；租户级角色（app_id 为空，如 tenant.admin）绝不能被委托接口删掉
		List<Role> existing = appRolesOf(operator, target.getId());
		validateRoleDiff(operator, target, existing, requested);
		Map<String, Object> before = currentSnapshot(operator, target);
		Set<String> keep = new LinkedHashSet<>();
		keep.add(DEFAULT_USER_ROLE);
		keep.addAll(requested);
		for (Role role : existing) {
			if (!keep.contains(role.getCode())) {
				userRoleMapper.delete(tenantId, target.getId(), role.getId());
			}
		}
		grantBaselineUserRole(operator, target);
		for (String roleCode : requested) {
			grantRole(operator, target, roleCode);
		}
		adminAuditService.record("user_roles", target.getId(), AdminAuditService.UPDATE, before,
				afterSnapshot(operator, target, requested, "replace-roles"));
		return memberItem(operator, target);
	}

	@Transactional
	public void removeMember(UUID tenantId, String appCode, UUID operatorUserId, UUID targetUserId) {
		OperatorContext operator = requireOperator(tenantId, appCode, operatorUserId, "removeMember");
		User target = requireTargetUser(operator, targetUserId, "removeMember");
		assertManageable(operator, target, "removeMember", true);
		requireAssigned(operator, target, "removeMember");
		Map<String, Object> before = currentSnapshot(operator, target);
		for (Role role : appRolesOf(operator, target.getId())) {
			userRoleMapper.delete(tenantId, target.getId(), role.getId());
		}
		userAppAssignmentMapper.delete(tenantId, target.getId(), operator.app().getId());
		principalLiveCache.invalidateProductAccess(tenantId, target.getId(), operator.app().getCode());
		adminAuditService.record("user_app_assignments", target.getId(), AdminAuditService.DELETE, before,
				AdminAuditService.snapshot("source", SOURCE, "operatorUserId", operator.user().getId(),
						"tenantId", operator.tenantId(), "appCode", operator.app().getCode()));
	}

	private OperatorContext requireOperator(UUID tenantId, String appCode, UUID operatorUserId, String operation) {
		return requireOperator(tenantId, appCode, operatorUserId, operation, Access.MANAGE);
	}

	OperatorContext requireOperator(UUID tenantId, String appCode, UUID operatorUserId, String operation,
			Access access) {
		if (tenantId == null || operatorUserId == null || !StringUtils.hasText(appCode)) {
			throw BusinessException.badRequest("tenantId、appCode、operatorUserId 不能为空");
		}
		User operator = userMapper.findById(operatorUserId);
		if (operator == null || !"ACTIVE".equals(operator.getStatus())) {
			fail(tenantId, operatorUserId, appCode, operation, null, operatorUserId, "操作人账号不存在或已停用");
			throw BusinessException.forbidden("操作人账号不存在或已停用");
		}
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, operatorUserId);
		if (membership == null || !"ACTIVE".equals(membership.getStatus())) {
			fail(tenantId, operatorUserId, appCode, operation, operator.getEmail(), operatorUserId, "操作人不是本租户的有效成员");
			throw BusinessException.forbidden("操作人不是本租户的有效成员");
		}
		App app = appAdminService.requireEnabledAppByCode(tenantId, appCode);
		if (userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, operatorUserId, app.getId()) == null) {
			fail(tenantId, operatorUserId, appCode, operation, operator.getEmail(), operatorUserId, "操作人未开通该应用");
			throw BusinessException.forbidden("操作人未开通该应用");
		}
		List<Role> roles = roleMapper.findByTenantIdAndUserIdForApp(tenantId, operatorUserId, app.getId());
		Set<String> permissionCodes = permissionMapper
				.findByTenantIdAndUserIdForApp(tenantId, operatorUserId, app.getId())
				.stream()
				.map(Permission::getCode)
				.filter(StringUtils::hasText)
				.collect(Collectors.toCollection(LinkedHashSet::new));
		boolean canManage = permissionCodes.contains(app.getCode() + MEMBER_MANAGE_SUFFIX);
		boolean canCreateRoles = hasRoleWriteCode(permissionCodes, app.getCode(), ROLE_CREATE_SUFFIX);
		boolean canEditRoles = hasRoleWriteCode(permissionCodes, app.getCode(), ROLE_EDIT_SUFFIX);
		boolean canDeleteRoles = hasRoleWriteCode(permissionCodes, app.getCode(), ROLE_DELETE_SUFFIX);
		boolean canManageRoles = canCreateRoles || canEditRoles || canDeleteRoles;
		boolean canView = canManage || canManageRoles || permissionCodes.contains(app.getCode() + ROLE_MENU_SUFFIX);
		String missingRoleCode = switch (access) {
			case ROLE_MANAGE -> canManageRoles ? null : ROLE_MANAGE_SUFFIX;
			case ROLE_CREATE -> canCreateRoles ? null : ROLE_CREATE_SUFFIX;
			case ROLE_EDIT -> canEditRoles ? null : ROLE_EDIT_SUFFIX;
			case ROLE_DELETE -> canDeleteRoles ? null : ROLE_DELETE_SUFFIX;
			default -> null;
		};
		if (missingRoleCode != null) {
			fail(tenantId, operatorUserId, appCode, operation, operator.getEmail(), operatorUserId,
					DelegatedReasonCodes.NO_ROLE_MANAGE_PERMISSION + " 缺少 " + app.getCode() + missingRoleCode
							+ "（或旧码 " + app.getCode() + ROLE_MANAGE_SUFFIX + "）");
			throw BusinessException.withReason(com.iam.common.ErrorCodes.FORBIDDEN, MSG_NO_ROLE_MANAGE,
					DelegatedReasonCodes.NO_ROLE_MANAGE_PERMISSION);
		}
		if (access == Access.MANAGE && !canManage) {
			fail(tenantId, operatorUserId, appCode, operation, operator.getEmail(), operatorUserId, MSG_NO_MANAGE);
			throw BusinessException.forbidden(MSG_NO_MANAGE);
		}
		if (access == Access.VIEW && !canView) {
			fail(tenantId, operatorUserId, appCode, operation, operator.getEmail(), operatorUserId, MSG_NO_VIEW);
			throw BusinessException.forbidden(MSG_NO_VIEW);
		}
		String dataScope = DataScopes.widest(roles);
		return new OperatorContext(tenantId, app, operator, dataScope, permissionCodes, canManage,
				canManageRoles, List.copyOf(roles));
	}

	/** 有细分码，或有旧码 {@code <app>.sys.role.manage}（= 新建 + 编辑 + 删除）。 */
	static boolean hasRoleWriteCode(Set<String> permissionCodes, String appCode, String suffix) {
		return permissionCodes != null
				&& (permissionCodes.contains(appCode + suffix) || permissionCodes.contains(appCode + ROLE_MANAGE_SUFFIX));
	}

	private String requireEmail(String email, OperatorContext operator, String operation) {
		if (!StringUtils.hasText(email)) {
			fail(operator, operation, email, null, "email 不能为空");
			throw BusinessException.badRequest("email 不能为空");
		}
		return EmailNormalizer.normalize(email);
	}

	private User requireExistingUser(OperatorContext operator, String email, String operation) {
		List<User> matches = userMapper.findAllByEmailIgnoreCase(email);
		if (matches.isEmpty()) {
			fail(operator, operation, email, null, MSG_NOT_PROVISIONED);
			throw BusinessException.notFound(MSG_NOT_PROVISIONED);
		}
		if (matches.size() > 1) {
			fail(operator, operation, email, null, MSG_AMBIGUOUS_EMAIL);
			throw BusinessException.badRequest(MSG_AMBIGUOUS_EMAIL);
		}
		return matches.get(0);
	}

	private User requireTargetUser(OperatorContext operator, UUID targetUserId, String operation) {
		if (targetUserId == null) {
			fail(operator, operation, null, null, "userId 不能为空");
			throw BusinessException.badRequest("userId 不能为空");
		}
		User target = userMapper.findById(targetUserId);
		if (target == null) {
			fail(operator, operation, null, targetUserId, "用户不存在");
			throw BusinessException.notFound("用户不存在");
		}
		return target;
	}

	private void assertManageable(OperatorContext operator, User target, String operation, boolean rejectSelf) {
		if (rejectSelf && operator.user().getId().equals(target.getId())) {
			fail(operator, operation, target.getEmail(), target.getId(), MSG_SELF);
			throw BusinessException.forbidden(MSG_SELF);
		}
		if (!"ACTIVE".equals(target.getStatus())) {
			fail(operator, operation, target.getEmail(), target.getId(), MSG_INACTIVE);
			throw BusinessException.forbidden(MSG_INACTIVE);
		}
		TenantMembership membership = tenantMembershipMapper
				.findByTenantIdAndUserId(operator.tenantId(), target.getId());
		if (membership == null || !"ACTIVE".equals(membership.getStatus())) {
			fail(operator, operation, target.getEmail(), target.getId(), MSG_NO_TENANT);
			throw BusinessException.forbidden(MSG_NO_TENANT);
		}
		List<Role> targetRoles = roleMapper.findByTenantIdAndUserIdForApp(operator.tenantId(), target.getId(),
				operator.app().getId());
		if (targetRoles.stream().anyMatch(AppDelegatedAdminService::isTenantLevelRole)) {
			fail(operator, operation, target.getEmail(), target.getId(),
					DelegatedReasonCodes.MEMBER_HAS_HIDDEN_ADMIN_ROLE + " 目标持有管理员或租户级角色");
			throw BusinessException.withReason(com.iam.common.ErrorCodes.FORBIDDEN, MSG_PRIVILEGED_TARGET,
					DelegatedReasonCodes.MEMBER_HAS_HIDDEN_ADMIN_ROLE);
		}
		if (targetRoles.stream().map(Role::getCode).anyMatch(AppDelegatedAdminService::isNonAdminPrivileged)) {
			fail(operator, operation, target.getEmail(), target.getId(), MSG_PRIVILEGED_TARGET);
			throw BusinessException.forbidden(MSG_PRIVILEGED_TARGET);
		}
		assertNotSameOrHigherManager(operator, target, targetRoles, operation);
	}

	/**
	 * 目标已经是负责人（本应用下持有成员/角色管理权限，或持有本应用 admin 角色），且档位/范围不低于操作人时，
	 * 不能再改其角色或将其移出。把普通成员提成负责人不走这条（目标当时还不是负责人）。
	 */
	private void assertNotSameOrHigherManager(OperatorContext operator, User target, List<Role> targetRoles,
			String operation) {
		UUID appId = operator.app().getId();
		List<Role> managerRoles = managerRoles(operator, targetRoles);
		if (managerRoles.isEmpty() && !ManagerRanks.holdsAppAdmin(targetRoles, appId)) {
			return;
		}
		int targetTier = ManagerRanks.tier(targetRoles, appId);
		int operatorTier = ManagerRanks.tier(operator.roles(), appId);
		// 双方用同一口径定级别：只看带管理权限的角色（及本应用 admin），叠加的全公司普通角色（如自定义「全部」）不计入
		String targetScope = rankScope(operator, targetRoles, managerRoles);
		String operatorScope = rankScope(operator, operator.roles(), managerRoles(operator, operator.roles()));
		if (!ManagerRanks.isSameOrHigher(targetTier, targetScope, operatorTier, operatorScope)) {
			return;
		}
		String reason = MSG_SAME_OR_HIGHER_MANAGER
				+ " targetTier=" + targetTier + " targetScope=" + targetScope
				+ " operatorTier=" + operatorTier + " operatorScope=" + operatorScope;
		fail(operator, operation, target.getEmail(), target.getId(), reason);
		throw BusinessException.withReason(com.iam.common.ErrorCodes.FORBIDDEN, MSG_SAME_OR_HIGHER_MANAGER,
				DelegatedReasonCodes.MEMBER_IS_SAME_OR_HIGHER_MANAGER);
	}

	/** 比级别用的范围：负责人角色加本应用 admin 角色里最宽的那个；都没有时为 SELF。 */
	private static String rankScope(OperatorContext operator, List<Role> roles, List<Role> managerRoles) {
		UUID appId = operator.app().getId();
		List<Role> rankRoles = new ArrayList<>(managerRoles);
		if (roles != null) {
			roles.stream()
					.filter(role -> role != null && appId.equals(role.getAppId())
							&& ManagerRanks.APP_ADMIN_ROLE_CODE.equals(role.getCode())
							&& !rankRoles.contains(role))
					.forEach(rankRoles::add);
		}
		return DataScopes.widest(rankRoles);
	}
	/** 本应用下持有成员管理或角色新建/编辑/删除/旧管理码的角色（负责人角色）；为空表示不是负责人。 */
	private List<Role> managerRoles(OperatorContext operator, List<Role> roles) {
		List<Role> result = new ArrayList<>();
		if (roles == null || roles.isEmpty() || operator.app() == null || !StringUtils.hasText(operator.app().getCode())) {
			return result;
		}
		String app = operator.app().getCode();
		Set<String> managerCodes = Set.of(
				app + MEMBER_MANAGE_SUFFIX,
				app + ROLE_CREATE_SUFFIX,
				app + ROLE_EDIT_SUFFIX,
				app + ROLE_DELETE_SUFFIX,
				app + ROLE_MANAGE_SUFFIX);
		for (Role role : roles) {
			if (role == null || role.getId() == null) {
				continue;
			}
			List<Permission> permissions = permissionMapper.findEffectiveByRoleId(role.getId());
			if (permissions == null) {
				continue;
			}
			for (Permission permission : permissions) {
				if (permission != null && managerCodes.contains(permission.getCode())) {
					result.add(role);
					break;
				}
			}
		}
		return result;
	}

	private void requireAssigned(OperatorContext operator, User target, String operation) {
		if (userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(
				operator.tenantId(), target.getId(), operator.app().getId()) == null) {
			fail(operator, operation, target.getEmail(), target.getId(), MSG_NOT_MEMBER);
			throw BusinessException.notFound(MSG_NOT_MEMBER);
		}
	}

	private List<String> normalizeRequestedRoleCodes(List<String> roleCodes) {
		List<String> requested = new ArrayList<>();
		if (roleCodes != null) {
			for (String code : roleCodes) {
				if (StringUtils.hasText(code) && !requested.contains(code.trim())) {
					requested.add(code.trim());
				}
			}
		}
		return requested;
	}

	private List<String> resolveRequestedRoles(OperatorContext operator, List<String> roleCodes, boolean defaultMember) {
		List<String> requested = normalizeRequestedRoleCodes(roleCodes);
		if (requested.isEmpty() && defaultMember) {
			requested.addAll(defaultMemberRoles(operator));
		}
		for (String code : requested) {
			assertAssignableRole(operator, requireAppRole(operator, code));
		}
		return requested;
	}

	private void validateRoleDiff(OperatorContext operator, User target, List<Role> existing, List<String> requested) {
		Set<String> existingCodes = existing.stream()
				.map(Role::getCode)
				.filter(StringUtils::hasText)
				.collect(Collectors.toSet());
		Set<String> requestedSet = new LinkedHashSet<>(requested);
		for (String code : requested) {
			if (!existingCodes.contains(code)) {
				assertAssignableRole(operator, "replaceRoles", target,
						requireAppRole(operator, "replaceRoles", target, code));
			}
		}
		for (Role role : existing) {
			String code = role.getCode();
			if (!DEFAULT_USER_ROLE.equals(code) && !requestedSet.contains(code)) {
				assertAssignableRole(operator, "replaceRoles", target, role);
			}
		}
	}

	/** 默认成员角色：member 还在就用 member；已被 V22 删除则用 {@link #LEGACY_MEMBER_REPLACEMENTS}。 */
	private List<String> defaultMemberRoles(OperatorContext operator) {
		if (roleMapper.findByTenantIdAndAppIdAndCode(operator.tenantId(), operator.app().getId(),
				DEFAULT_MEMBER_ROLE) != null) {
			return List.of(DEFAULT_MEMBER_ROLE);
		}
		String appCode = operator.app().getCode() == null ? "" : operator.app().getCode().toLowerCase(Locale.ROOT);
		List<String> replacements = LEGACY_MEMBER_REPLACEMENTS.get(appCode);
		if (replacements == null) {
			return List.of(DEFAULT_MEMBER_ROLE);
		}
		log.info("delegated addMember default role: app={} tenantId={} operator={} member role absent, using {}",
				appCode, operator.tenantId(), operator.user().getId(), replacements);
		return replacements;
	}

	/**
	 * 配置的默认角色里操作人能授予的部分（角色存在、且通过与手动授权相同的校验）；
	 * 不能授予的跳过并记日志，不让整个加人失败（默认角色是系统策略，不是操作人的选择）。
	 */
	private List<String> assignableConfiguredDefaults(OperatorContext operator, User target) {
		List<String> granted = new ArrayList<>();
		for (String code : appDefaultRoles.configured(operator.app().getCode())) {
			Role role = roleMapper.findByTenantIdAndAppIdAndCode(operator.tenantId(), operator.app().getId(), code);
			String reason = role == null ? "角色不存在，请检查 IAM_APP_DEFAULT_ROLES_"
					+ operator.app().getCode().toUpperCase(Locale.ROOT) : unassignableReason(operator, role);
			if (reason != null) {
				fail(operator, "addMember.defaultRole", target.getEmail(), target.getId(),
						"默认角色 " + code + " 未授予: " + reason);
				continue;
			}
			granted.add(code);
		}
		return granted;
	}

	private Role requireAppRole(OperatorContext operator, String roleCode) {
		return requireAppRole(operator, "grantRole", null, roleCode);
	}

	private Role requireAppRole(OperatorContext operator, String operation, User target, String roleCode) {
		Role role = roleMapper.findByTenantIdAndAppIdAndCode(operator.tenantId(), operator.app().getId(), roleCode);
		if (role == null) {
			fail(operator, operation, target == null ? null : target.getEmail(),
					target == null ? null : target.getId(), "角色不存在: " + roleCode);
			throw BusinessException.badRequest("角色不存在: " + roleCode);
		}
		return role;
	}

	private void assertAssignableRole(OperatorContext operator, Role role) {
		assertAssignableRole(operator, "grantRole", null, role);
	}

	private void assertAssignableRole(OperatorContext operator, String operation, User target, Role role) {
		String reason = unassignableReason(operator, role);
		if (reason != null) {
			fail(operator, operation, target == null ? null : target.getEmail(),
					target == null ? null : target.getId(), reason + ": " + role.getCode());
			throw BusinessException.forbidden(reason);
		}
	}

	private String unassignableReason(OperatorContext operator, Role role) {
		if (!operator.canManage()) {
			return MSG_NO_MANAGE;
		}
		if (isPrivileged(role.getCode())) {
			return MSG_PRIVILEGED_ROLE;
		}
		if (!DataScopes.isNotWiderThan(role.getDataScope(), operator.dataScope())) {
			return MSG_WIDER_SCOPE;
		}
		Set<String> rolePerms = collectRolePermissionCodes(role);
		if (!operator.permissionCodes().containsAll(rolePerms)) {
			return MSG_PERM_SUBSET;
		}
		return null;
	}

	private Set<String> collectRolePermissionCodes(Role role) {
		Set<String> codes = new LinkedHashSet<>();
		Set<UUID> visited = new HashSet<>();
		Role current = role;
		while (current != null && visited.add(current.getId())) {
			List<Permission> permissions = permissionMapper.findEffectiveByRoleId(current.getId());
			if (permissions != null) {
				for (Permission permission : permissions) {
					if (permission != null && StringUtils.hasText(permission.getCode())) {
						codes.add(permission.getCode());
					}
				}
			}
			current = current.getIncludesRoleId() == null ? null : roleMapper.findById(current.getIncludesRoleId());
		}
		return codes;
	}

	private void assignApp(OperatorContext operator, User target) {
		UserAppAssignment assignment = new UserAppAssignment();
		assignment.setTenantId(operator.tenantId());
		assignment.setUserId(target.getId());
		assignment.setAppId(operator.app().getId());
		assignment.setGrantedAt(OffsetDateTime.now());
		userAppAssignmentMapper.insert(assignment);
		principalLiveCache.invalidateProductAccess(operator.tenantId(), target.getId(), operator.app().getCode());
	}

	private void grantBaselineUserRole(OperatorContext operator, User target) {
		Role userRole = roleMapper.findByTenantIdAndAppIdAndCode(
				operator.tenantId(), operator.app().getId(), DEFAULT_USER_ROLE);
		if (userRole == null) {
			return;
		}
		if (userRoleMapper.findByTenantIdAndUserIdAndRoleId(operator.tenantId(), target.getId(), userRole.getId()) != null) {
			return;
		}
		insertUserRole(operator.tenantId(), target.getId(), userRole.getId());
	}

	private void grantRole(OperatorContext operator, User target, String roleCode) {
		Role role = requireAppRole(operator, roleCode);
		if (userRoleMapper.findByTenantIdAndUserIdAndRoleId(operator.tenantId(), target.getId(), role.getId()) != null) {
			return;
		}
		insertUserRole(operator.tenantId(), target.getId(), role.getId());
	}

	private void insertUserRole(UUID tenantId, UUID userId, UUID roleId) {
		UserRole binding = new UserRole();
		binding.setTenantId(tenantId);
		binding.setUserId(userId);
		binding.setRoleId(roleId);
		binding.setGrantedAt(OffsetDateTime.now());
		userRoleMapper.insert(binding);
	}

	/** 目标用户在本应用的角色（不含租户级 app_id 为空的角色）。 */
	private List<Role> appRolesOf(OperatorContext operator, UUID userId) {
		UUID appId = operator.app().getId();
		return roleMapper.findByTenantIdAndUserIdForApp(operator.tenantId(), userId, appId).stream()
				.filter(role -> appId.equals(role.getAppId()))
				.toList();
	}

	/** 委托接口看不到的管理员角色：本应用的 admin，或任何租户级角色（platform.admin / tenant.admin）。 */
	static boolean isHiddenAdminRole(OperatorContext operator, UUID roleAppId, String roleCode) {
		if (roleAppId == null) {
			return true;
		}
		return operator.app().getId().equals(roleAppId) && HIDDEN_ADMIN_ROLE_CODE.equals(roleCode);
	}

	/**
	 * 能否经委托接口授予给自建角色：非 sys 码都可以（旧码 {@code <app>.template.email.*} 除外）；
	 * sys 码只有 {@link #DELEGABLE_SYS_SUFFIXES} 里的可以（仍要求操作人自己有，由调用方校验）。
	 */
	static boolean isDelegableCode(String appCode, String permissionCode) {
		if (isLegacyEmailTemplateCode(permissionCode)) {
			return false;
		}
		if (!isSysCode(appCode, permissionCode)) {
			return true;
		}
		for (String suffix : DELEGABLE_SYS_SUFFIXES) {
			if (permissionCode.equals(appCode + suffix)) {
				return true;
			}
		}
		return false;
	}

	/** {@code <app>.sys.*} 管理码。 */
	static boolean isSysCode(String appCode, String permissionCode) {
		return permissionCode != null && appCode != null && permissionCode.startsWith(appCode + SYS_CODE_INFIX);
	}

	/** 旧邮件模板码，与 {@code <app>.sys.role.manage} 一样标记为不可授予自建角色。 */
	static boolean isLegacyEmailTemplateCode(String permissionCode) {
		return permissionCode != null && permissionCode.contains(".template.email.");
	}

	private static boolean isPrivileged(String roleCode) {
		return roleCode != null && PRIVILEGED_ROLE_CODES.contains(roleCode);
	}

	/** 旧 leader 等特权角色仍直接拒绝调整；本应用 admin 改由 {@link #assertNotSameOrHigherManager} 按档位比较。 */
	private static boolean isNonAdminPrivileged(String roleCode) {
		return isPrivileged(roleCode) && !HIDDEN_ADMIN_ROLE_CODE.equals(roleCode);
	}

	private static boolean isTenantLevelRole(Role role) {
		return role != null && role.getAppId() == null;
	}

	private List<Role> appRoles(OperatorContext operator) {
		return roleMapper.findByTenantId(operator.tenantId()).stream()
				.filter(role -> operator.app().getId().equals(role.getAppId()))
				.toList();
	}

	private DelegatedPermissionItem toPermissionItem(Permission permission, boolean granted, boolean delegable) {
		DelegatedPermissionItem item = new DelegatedPermissionItem();
		item.setCode(permission.getCode());
		item.setName(permission.getName());
		item.setKind(permission.getKind());
		item.setGranted(granted);
		item.setDelegable(delegable);
		return item;
	}

	private DelegatedRoleItem toRoleItem(Role role, OperatorContext operator) {
		DelegatedRoleItem item = new DelegatedRoleItem();
		item.setId(role.getId());
		item.setCode(role.getCode());
		item.setName(role.getName());
		item.setDataScope(role.getDataScope());
		String reason = unassignableReason(operator, role);
		item.setAssignable(reason == null);
		item.setUnassignableReason(reason);
		return item;
	}

	private DelegatedMemberItem memberItem(OperatorContext operator, User target) {
		List<UUID> ids = List.of(target.getId());
		return toMemberItem(operator, target, externalId(operator, target.getId()),
				resolveGrants(operator, ids).getOrDefault(target.getId(), List.of()),
				resolveDepartmentNames(operator.tenantId(), ids).getOrDefault(target.getId(), List.of()));
	}

	private DelegatedMemberItem toMemberItem(OperatorContext operator, User user, String externalUserId,
			List<UserRoleGrantView> grants, List<String> departmentNames) {
		List<String> roleCodes = roleMapper
				.findByTenantIdAndUserIdForApp(operator.tenantId(), user.getId(), operator.app().getId())
				.stream()
				.map(Role::getCode)
				.filter(StringUtils::hasText)
				.sorted()
				.toList();
		DelegatedMemberItem item = new DelegatedMemberItem();
		item.setUserId(user.getId());
		item.setEmail(user.getEmail());
		item.setDisplayName(user.getDisplayName());
		item.setStatus(user.getStatus());
		item.setExternalUserId(externalUserId);
		item.setRoleCodes(roleCodes);
		item.setPrivileged(roleCodes.stream().anyMatch(AppDelegatedAdminService::isPrivileged));
		boolean hiddenAdmin = grants.stream()
				.anyMatch(grant -> isHiddenAdminRole(operator, grant.getRoleAppId(), grant.getRoleCode()));
		String reason;
		if (!operator.canManage()) {
			reason = DelegatedReasonCodes.NO_MEMBER_MANAGE_PERMISSION;
		}
		else if (user.getId().equals(operator.user().getId())) {
			reason = DelegatedReasonCodes.MEMBER_IS_SELF;
		}
		else if (hiddenAdmin) {
			reason = DelegatedReasonCodes.MEMBER_HAS_HIDDEN_ADMIN_ROLE;
		}
		else if (item.isPrivileged()) {
			reason = DelegatedReasonCodes.MEMBER_IS_PRIVILEGED;
		}
		else {
			reason = null;
		}
		item.setManageable(reason == null);
		item.setEditable(reason == null);
		item.setUneditableReason(reason);
		item.setDepartmentNames(departmentNames);
		Map<String, OffsetDateTime> roleAssignedAt = new java.util.TreeMap<>();
		OffsetDateTime earliest = null;
		for (UserRoleGrantView grant : grants) {
			if (!operator.app().getId().equals(grant.getRoleAppId()) || grant.getGrantedAt() == null
					|| !StringUtils.hasText(grant.getRoleCode())) {
				continue;
			}
			roleAssignedAt.merge(grant.getRoleCode(), grant.getGrantedAt(), (a, b) -> a.isBefore(b) ? a : b);
			if (earliest == null || grant.getGrantedAt().isBefore(earliest)) {
				earliest = grant.getGrantedAt();
			}
		}
		item.setAssignedAt(earliest);
		item.setRoleAssignedAt(roleAssignedAt);
		return item;
	}

	private DelegatedMemberLookupResponse fillLookup(OperatorContext operator, User target) {
		DelegatedMemberLookupResponse response = new DelegatedMemberLookupResponse();
		response.setFound(true);
		response.setUserId(target.getId());
		response.setEmail(target.getEmail());
		response.setDisplayName(target.getDisplayName());
		response.setRoleCodes(List.of());
		if (!"ACTIVE".equals(target.getStatus())) {
			response.setInScope(false);
			response.setMessage(MSG_INACTIVE);
			return response;
		}
		TenantMembership membership = tenantMembershipMapper
				.findByTenantIdAndUserId(operator.tenantId(), target.getId());
		if (membership == null || !"ACTIVE".equals(membership.getStatus())) {
			response.setInScope(false);
			response.setMessage(MSG_NO_TENANT);
			return response;
		}
		// 角色成员与组织架构无关：本租户在职成员都可授权；inScope 保留给调用方，恒为 true
		response.setInScope(true);
		boolean authorized = userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(
				operator.tenantId(), target.getId(), operator.app().getId()) != null;
		response.setAuthorized(authorized);
		if (authorized) {
			List<String> roleCodes = roleMapper
					.findByTenantIdAndUserIdForApp(operator.tenantId(), target.getId(), operator.app().getId())
					.stream()
					.map(Role::getCode)
					.filter(StringUtils::hasText)
					.sorted()
					.toList();
			response.setRoleCodes(roleCodes);
			response.setPrivileged(roleCodes.stream().anyMatch(AppDelegatedAdminService::isPrivileged));
		}
		if (response.isPrivileged()) {
			response.setMessage(MSG_PRIVILEGED_TARGET);
		}
		else if (!authorized) {
			response.setMessage("可授权");
		}
		return response;
	}

	private Map<UUID, String> resolveExternalIds(UUID tenantId, String appCode, List<UUID> userIds) {
		if (!StringUtils.hasText(appCode) || userIds == null || userIds.isEmpty()) {
			return Map.of();
		}
		List<UserExternalId> rows = userExternalIdMapper
				.findByTenantIdAndSystemAndUserIds(tenantId, appCode, userIds);
		if (rows == null || rows.isEmpty()) {
			return Map.of();
		}
		return rows.stream()
				.filter(row -> row.getUserId() != null && StringUtils.hasText(row.getExternalId()))
				.collect(Collectors.toMap(UserExternalId::getUserId, UserExternalId::getExternalId, (a, b) -> a));
	}

	/** 一次查出一批用户的角色绑定（本应用 + 租户级），避免 N+1。 */
	private Map<UUID, List<UserRoleGrantView>> resolveGrants(OperatorContext operator, List<UUID> userIds) {
		if (userIds.isEmpty()) {
			return Map.of();
		}
		List<UserRoleGrantView> rows = userRoleMapper.findGrantsByTenantIdAndUserIdsForApp(
				operator.tenantId(), userIds, operator.app().getId());
		Map<UUID, List<UserRoleGrantView>> byUser = new HashMap<>();
		if (rows != null) {
			for (UserRoleGrantView row : rows) {
				if (row != null && row.getUserId() != null) {
					byUser.computeIfAbsent(row.getUserId(), k -> new ArrayList<>()).add(row);
				}
			}
		}
		return byUser;
	}

	/** 一次查出一批用户在本租户所属的 ACTIVE 部门名称（主部门在前，按路径排序，去重）。 */
	private Map<UUID, List<String>> resolveDepartmentNames(UUID tenantId, Collection<UUID> userIds) {
		if (userIds.isEmpty()) {
			return Map.of();
		}
		List<UserOrgUnitView> rows = userOrgMembershipMapper.findOrgUnitViewsByUserIds(tenantId, List.copyOf(userIds));
		Map<UUID, LinkedHashSet<String>> byUser = new HashMap<>();
		if (rows != null) {
			for (UserOrgUnitView row : rows) {
				if (row == null || row.getUserId() == null || !"ACTIVE".equals(row.getStatus())
						|| !StringUtils.hasText(row.getName())) {
					continue;
				}
				byUser.computeIfAbsent(row.getUserId(), k -> new LinkedHashSet<>()).add(row.getName());
			}
		}
		Map<UUID, List<String>> result = new HashMap<>();
		byUser.forEach((userId, names) -> result.put(userId, List.copyOf(names)));
		return result;
	}

	private String externalId(OperatorContext operator, UUID userId) {
		return resolveExternalIds(operator.tenantId(), operator.app().getCode(), List.of(userId)).get(userId);
	}

	private Map<String, Object> currentSnapshot(OperatorContext operator, User target) {
		List<String> roleCodes = roleMapper
				.findByTenantIdAndUserIdForApp(operator.tenantId(), target.getId(), operator.app().getId())
				.stream()
				.map(Role::getCode)
				.filter(StringUtils::hasText)
				.sorted()
				.toList();
		return AdminAuditService.snapshot(
				"source", SOURCE,
				"operatorUserId", operator.user().getId(),
				"tenantId", operator.tenantId(),
				"appCode", operator.app().getCode(),
				"email", target.getEmail(),
				"roleCodes", roleCodes);
	}

	private Map<String, Object> afterSnapshot(OperatorContext operator, User target, List<String> requested, String op) {
		return AdminAuditService.snapshot(
				"source", SOURCE,
				"operatorUserId", operator.user().getId(),
				"tenantId", operator.tenantId(),
				"appCode", operator.app().getCode(),
				"email", target.getEmail(),
				"requestedRoleCodes", requested,
				"op", op);
	}

	private static boolean isMenuOrButton(Permission permission) {
		return permission != null && ("MENU".equals(permission.getKind()) || "BUTTON".equals(permission.getKind()));
	}

	private static boolean containsIgnoreCase(String value, String needle) {
		return StringUtils.hasText(value) && value.toLowerCase(Locale.ROOT).contains(needle);
	}

	private void fail(OperatorContext operator, String operation, String email, UUID targetUserId, String reason) {
		log.warn("delegated {} failed operator={} operatorEmail={} tenant={} app={} email={} target={} reason={}",
				operation, operator.user().getId(), operator.user().getEmail(),
				operator.tenantId(), operator.app().getCode(), email, targetUserId, reason);
	}

	private void fail(UUID tenantId, UUID operatorUserId, String appCode, String operation,
			String email, UUID targetUserId, String reason) {
		log.warn("delegated {} failed operator={} tenant={} app={} email={} target={} reason={}",
				operation, operatorUserId, tenantId, appCode, email, targetUserId, reason);
	}

	/**
	 * 委托接口的访问级别：VIEW 只读列表，MANAGE 加人/改角色/移除，ROLE_MANAGE 新建/编辑/删除任一，
	 * ROLE_CREATE / ROLE_EDIT / ROLE_DELETE 分别要求对应细分码（或旧码 role.manage）。
	 */
	enum Access { VIEW, MANAGE, ROLE_MANAGE, ROLE_CREATE, ROLE_EDIT, ROLE_DELETE }

	/**
	 * @param roles 操作人在本租户直接持有的角色（本应用 + 租户级），不含继承
	 */
	record OperatorContext(UUID tenantId, App app, User user, String dataScope, Set<String> permissionCodes,
			boolean canManage, boolean canManageRoles, List<Role> roles) {

		boolean canCreateRoles() {
			return hasRoleWriteCode(permissionCodes, app.getCode(), ROLE_CREATE_SUFFIX);
		}

		boolean canEditRoles() {
			return hasRoleWriteCode(permissionCodes, app.getCode(), ROLE_EDIT_SUFFIX);
		}

		boolean canDeleteRoles() {
			return hasRoleWriteCode(permissionCodes, app.getCode(), ROLE_DELETE_SUFFIX);
		}
	}
}
