package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserExternalId;
import com.iam.domain.UserOrgMembership;
import com.iam.domain.UserOrgUnitView;
import com.iam.dto.AppUserAccessResponse;
import com.iam.dto.AppUsersByPermissionResponse;
import com.iam.dto.AppVisibleUsersResponse;
import com.iam.mapper.AppAccessQueryMapper;
import com.iam.mapper.OrgUnitMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 业务系统（经内部密钥）查询“某用户在某应用下”的实时授权与数据范围成员。只读，不改任何现有登录/签票流程。
 * 权限码只返回 app_code 与当前应用一致的部分，避免租户级角色把其他应用的码带进来。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppAccessQueryService {

	private static final int ORG_UNIT_LOOKUP_BATCH = 500;

	private final AppAdminService appAdminService;
	private final UserMapper userMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final UserAppAssignmentMapper userAppAssignmentMapper;
	private final RoleMapper roleMapper;
	private final PermissionMapper permissionMapper;
	private final UserOrgMembershipMapper userOrgMembershipMapper;
	private final OrgUnitMapper orgUnitMapper;
	private final AppAccessQueryMapper appAccessQueryMapper;
	private final UserExternalIdMapper userExternalIdMapper;
	private final ModuleDataScopeService moduleDataScopeService;

	public AppUserAccessResponse getAccess(UUID tenantId, String appCode, UUID userId) {
		AccessContext ctx = requireContext(tenantId, appCode, userId, "getAccess");
		List<String> permissions = permissionMapper.findByTenantIdAndUserIdForApp(tenantId, userId, ctx.app().getId())
				.stream()
				.map(Permission::getCode)
				.distinct()
				.sorted()
				.toList();
		AppUserAccessResponse response = new AppUserAccessResponse();
		response.setUserId(userId);
		response.setTenantId(tenantId);
		response.setApp(ctx.app().getCode());
		response.setRoles(ctx.roles().stream().map(Role::getCode).distinct().sorted().toList());
		response.setPermissions(permissions);
		response.setDataScope(DataScopes.widest(ctx.roles()));
		response.setDataScopes(moduleDataScopeService.compute(ctx.app().getCode(), ctx.roles()));
		response.setOrgUnitIds(userOrgMembershipMapper.findByTenantIdAndUserId(tenantId, userId).stream()
				.map(UserOrgMembership::getOrgUnitId)
				.toList());
		return response;
	}

	/**
	 * 租户内具备指定权限码的活跃应用成员（不按调用方部门/数据范围裁剪）。
	 * {@code permissionCode} 为空时默认 {@code {appCode}.app.access}（如 desk → desk.app.access）。
	 */
	public AppUsersByPermissionResponse listUsersByPermission(UUID tenantId, String appCode, String permissionCode) {
		if (tenantId == null) {
			throw BusinessException.badRequest("tenantId is required");
		}
		App app = appAdminService.requireEnabledAppByCode(tenantId, appCode);
		String code = StringUtils.hasText(permissionCode)
				? permissionCode.trim()
				: app.getCode() + ".app.access";
		Permission permission = permissionMapper.findByCode(code);
		if (permission == null) {
			log.warn("app users-by-permission rejected: tenantId={}, app={}, permissionCode={}, reason=unknown code",
					tenantId, app.getCode(), code);
			throw BusinessException.badRequest("未知权限码: " + code);
		}
		if (!app.getCode().equals(permission.getAppCode())) {
			log.warn("app users-by-permission rejected: tenantId={}, app={}, permissionCode={}, permissionApp={}, "
					+ "reason=permission not owned by app",
					tenantId, app.getCode(), code, permission.getAppCode());
			throw BusinessException.badRequest("权限码不属于应用 " + app.getCode() + ": " + code);
		}
		List<UUID> ids = permissionMapper.findActiveAssignedUserIdsByPermissionCode(tenantId, app.getId(), code);
		Set<UUID> ordered = new LinkedHashSet<>(ids == null ? List.of() : ids);
		AppUsersByPermissionResponse response = new AppUsersByPermissionResponse();
		response.setTenantId(tenantId);
		response.setApp(app.getCode());
		response.setPermissionCode(code);
		response.setUserIds(new ArrayList<>(ordered));
		response.setExternalUserIds(resolveExternalIds(tenantId, app.getCode(), ordered));
		return response;
	}

	public AppVisibleUsersResponse getVisibleUsers(UUID tenantId, String appCode, UUID userId) {
		return getVisibleUsers(tenantId, appCode, userId, null);
	}

	/**
	 * @param module 可选；指定时按该模块的数据范围算可见成员（模块没有权限时按 SELF），不指定时与原来一致（所有角色取最宽）
	 */
	public AppVisibleUsersResponse getVisibleUsers(UUID tenantId, String appCode, UUID userId, String module) {
		AccessContext ctx = requireContext(tenantId, appCode, userId, "getVisibleUsers");
		String normalizedModule = StringUtils.hasText(module) ? module.trim().toLowerCase(Locale.ROOT) : null;
		String dataScope;
		String moduleScope = null;
		if (normalizedModule == null) {
			dataScope = DataScopes.widest(ctx.roles());
		}
		else {
			if (!AppPermissionModules.isModule(ctx.app().getCode(), normalizedModule)) {
				log.warn("app access query rejected: op=getVisibleUsers, userId={}, tenantId={}, app={}, module={}, "
						+ "reason=unknown module (known: {})",
						userId, tenantId, appCode, module, AppPermissionModules.moduleKeys(ctx.app().getCode()));
				throw BusinessException.badRequest("未知模块: " + module + "，可选 "
						+ AppPermissionModules.moduleKeys(ctx.app().getCode()));
			}
			moduleScope = moduleDataScopeService.compute(ctx.app().getCode(), ctx.roles()).get(normalizedModule);
			dataScope = moduleScope == null ? DataScopes.SELF : moduleScope;
		}
		UUID appId = ctx.app().getId();
		AppVisibleUsersResponse response = new AppVisibleUsersResponse();
		response.setUserId(userId);
		response.setTenantId(tenantId);
		response.setApp(ctx.app().getCode());
		response.setDataScope(dataScope);
		response.setModule(normalizedModule);
		response.setModuleDataScope(moduleScope);
		if (DataScopes.TENANT.equals(dataScope)) {
			response.setAllUsers(true);
			response.setUserIds(List.of());
			response.setExternalUserIds(List.of());
			response.setOrgUnitIds(List.of());
			return response;
		}
		Set<UUID> ids = new LinkedHashSet<>();
		ids.add(userId);
		switch (dataScope) {
			case DataScopes.SUBORDINATES -> ids.addAll(appAccessQueryMapper.findLedOrgTreeUserIds(tenantId, userId, appId));
			case DataScopes.DEPT -> ids.addAll(appAccessQueryMapper.findSameOrgUserIds(tenantId, userId, appId));
			case DataScopes.DEPT_AND_CHILDREN -> ids.addAll(appAccessQueryMapper.findOrgTreeUserIds(tenantId, userId, appId));
			default -> {
				// SELF：只有本人
			}
		}
		response.setAllUsers(false);
		response.setUserIds(new ArrayList<>(ids));
		response.setExternalUserIds(resolveExternalIds(tenantId, ctx.app().getCode(), ids));
		response.setOrgUnitIds(resolveVisibleOrgUnitIds(tenantId, response.getUserIds()));
		return response;
	}

	/**
	 * 可见用户直属、且自身及祖先均为 ACTIVE 的部门 id（去重，按 path、id 稳定排序）。
	 * {@code userIds} 为空时不查库。
	 */
	List<UUID> resolveVisibleOrgUnitIds(UUID tenantId, List<UUID> userIds) {
		if (userIds == null || userIds.isEmpty()) {
			return List.of();
		}
		Set<UUID> fullyActive = InternalOrgQueryService.fullyActiveIds(orgUnitMapper.findByTenantId(tenantId));
		if (fullyActive.isEmpty()) {
			return List.of();
		}
		Map<UUID, String> pathById = new LinkedHashMap<>();
		for (List<UUID> chunk : chunks(userIds, ORG_UNIT_LOOKUP_BATCH)) {
			for (UserOrgUnitView view : userOrgMembershipMapper.findOrgUnitViewsByUserIds(tenantId, chunk)) {
				if (view.getOrgUnitId() == null || !fullyActive.contains(view.getOrgUnitId())) {
					continue;
				}
				if (view.getTenantId() != null && !tenantId.equals(view.getTenantId())) {
					continue;
				}
				pathById.putIfAbsent(view.getOrgUnitId(), view.getPath() == null ? "" : view.getPath());
			}
		}
		return pathById.entrySet().stream()
				.sorted(Comparator.comparing(Map.Entry<UUID, String>::getValue)
						.thenComparing(entry -> entry.getKey().toString()))
				.map(Map.Entry::getKey)
				.toList();
	}

	private static <T> List<List<T>> chunks(List<T> items, int size) {
		List<List<T>> parts = new ArrayList<>();
		for (int i = 0; i < items.size(); i += size) {
			parts.add(items.subList(i, Math.min(i + size, items.size())));
		}
		return parts;
	}

	private List<String> resolveExternalIds(UUID tenantId, String appCode, Set<UUID> userIds) {
		if (userIds.isEmpty() || !StringUtils.hasText(appCode)) {
			return List.of();
		}
		Map<UUID, String> byUser = userExternalIdMapper
				.findByTenantIdAndSystemAndUserIds(tenantId, appCode, new ArrayList<>(userIds))
				.stream()
				.filter(row -> row.getUserId() != null && StringUtils.hasText(row.getExternalId()))
				.collect(Collectors.toMap(UserExternalId::getUserId, UserExternalId::getExternalId,
						(first, ignored) -> first, LinkedHashMap::new));
		List<String> externalIds = new ArrayList<>();
		for (UUID id : userIds) {
			String externalId = byUser.get(id);
			if (externalId != null) {
				externalIds.add(externalId);
			}
		}
		return externalIds;
	}

	private AccessContext requireContext(UUID tenantId, String appCode, UUID userId, String operation) {
		User user = userMapper.findById(userId);
		if (user == null || !"ACTIVE".equals(user.getStatus())) {
			log.warn("app access query rejected: op={}, userId={}, email={}, tenantId={}, app={}, reason=user not found or not ACTIVE",
					operation, userId, user == null ? null : user.getEmail(), tenantId, appCode);
			throw BusinessException.forbidden("User is missing or disabled");
		}
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId);
		if (membership == null || !"ACTIVE".equals(membership.getStatus())) {
			log.warn("app access query rejected: op={}, userId={}, email={}, tenantId={}, app={}, reason=no ACTIVE tenant membership",
					operation, userId, user.getEmail(), tenantId, appCode);
			throw BusinessException.forbidden("User has no active tenant membership");
		}
		App app = appAdminService.requireEnabledAppByCode(tenantId, appCode);
		if (userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, app.getId()) == null) {
			log.warn("app access query rejected: op={}, userId={}, email={}, tenantId={}, app={}, reason=app not assigned",
					operation, userId, user.getEmail(), tenantId, appCode);
			throw BusinessException.forbidden("User has no access to app: " + appCode);
		}
		List<Role> roles = roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, app.getId());
		return new AccessContext(app, roles);
	}

	private record AccessContext(App app, List<Role> roles) {
	}
}
