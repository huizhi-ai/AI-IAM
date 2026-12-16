package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.App;
import com.iam.domain.Permission;
import com.iam.domain.PermissionGroup;
import com.iam.domain.Role;
import com.iam.domain.RolePermission;
import com.iam.domain.RolePermissionGroup;
import com.iam.dto.AssignPermissionGroupsRequest;
import com.iam.dto.AssignPermissionsRequest;
import com.iam.dto.RoleCreateRequest;
import com.iam.dto.RoleMemberCount;
import com.iam.dto.RoleResponse;
import com.iam.dto.RoleUpdateRequest;
import com.iam.mapper.AppMapper;
import com.iam.mapper.PermissionGroupMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.RolePermissionGroupMapper;
import com.iam.mapper.RolePermissionMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrivilegedScopes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RoleAdminService {

	/** 角色「直接授予」支持 MENU/BUTTON 与非特权 SCOPE；API 请绑定到菜单或按钮（存量 API 保留）。 */
	private static final Set<String> DIRECT_PERMISSION_KINDS = Set.of("MENU", "BUTTON", "SCOPE");
	private static final String OP_DELETE = "role.delete";
	private static final String OP_UPDATE = "role.update";
	private static final String OP_ASSIGN_PERMISSIONS = "role.assignPermissions";
	private static final String OP_ASSIGN_GROUPS = "role.assignPermissionGroups";

	private final RoleMapper roleMapper;
	private final AppMapper appMapper;
	private final PermissionMapper permissionMapper;
	private final RolePermissionMapper rolePermissionMapper;
	private final PermissionGroupMapper permissionGroupMapper;
	private final RolePermissionGroupMapper rolePermissionGroupMapper;
	private final AppAdminService appAdminService;
	private final TenantService tenantService;
	private final PlatformAdminAuthorization authorization;
	private final AdminAuditService adminAuditService;

	public List<RoleResponse> list(UUID tenantId) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		List<RoleMemberCount> counts = roleMapper.countMembersByTenant(tenantId);
		Map<UUID, Long> members = new HashMap<>();
		if (counts != null) {
			for (RoleMemberCount row : counts) {
				if (row.getRoleId() != null) {
					members.put(row.getRoleId(), row.getMemberCount() == null ? 0L : row.getMemberCount());
				}
			}
		}
		return roleMapper.findByTenantId(tenantId).stream()
				.map(role -> {
					RoleResponse response = toResponse(role);
					response.setAssignedUserCount(members.getOrDefault(role.getId(), 0L));
					return response;
				})
				.collect(Collectors.toList());
	}

	@Transactional
	public RoleResponse create(UUID tenantId, RoleCreateRequest request) {
		authorization.requireTenantAccess(tenantId);
		tenantService.requireTenant(tenantId);
		String code = request.getCode().trim();
		UUID appId = request.getAppId();
		// platform.admin / tenant.admin 保留，禁止租户管理员自造同名角色提权。
		authorization.assertCanManageReservedRole(tenantId, code, appId);
		if (appId != null) {
			appAdminService.requireAppInTenant(appId, tenantId);
			if (roleMapper.findByTenantIdAndAppIdAndCode(tenantId, appId, code) != null) {
				throw BusinessException.badRequest("Role code already exists");
			}
		}
		else if (roleMapper.findByTenantIdAndCode(tenantId, code) != null) {
			throw BusinessException.badRequest("Role code already exists");
		}
		Role role = new Role();
		role.setId(UUID.randomUUID());
		role.setTenantId(tenantId);
		role.setAppId(appId);
		role.setCode(code);
		role.setName(request.getName().trim());
		role.setDescription(request.getDescription());
		role.setDataScope(StringUtils.hasText(request.getDataScope()) ? request.getDataScope() : "SELF");
		role.setIncludesRoleId(resolveIncludes(tenantId, role.getId(), request.getIncludesRoleId()));
		role.setSource(RoleSources.ADMIN);
		role.setCreatedBy(AuthContext.getUserId());
		roleMapper.insert(role);
		Role created = roleMapper.findById(role.getId());
		adminAuditService.record("roles", created.getId(), AdminAuditService.CREATE, null, roleSnapshot(created));
		// 创建时可一并挂套餐 / 直接授予菜单按钮，避免再走二次保存
		if (request.getPermissionGroupCodes() != null && !request.getPermissionGroupCodes().isEmpty()) {
			AssignPermissionGroupsRequest groups = new AssignPermissionGroupsRequest();
			groups.setGroupCodes(request.getPermissionGroupCodes());
			assignPermissionGroups(tenantId, created.getId(), groups);
		}
		if (request.getPermissionCodes() != null && !request.getPermissionCodes().isEmpty()) {
			AssignPermissionsRequest perms = new AssignPermissionsRequest();
			perms.setPermissionCodes(request.getPermissionCodes());
			assignPermissions(tenantId, created.getId(), perms);
		}
		return toResponse(roleMapper.findById(created.getId()));
	}

	@Transactional
	public RoleResponse update(UUID tenantId, UUID id, RoleUpdateRequest request) {
		authorization.requireTenantAccess(tenantId);
		Role role = requireRoleInTenant(id, tenantId);
		assertCanModify(tenantId, role, OP_UPDATE);
		Map<String, Object> before = roleSnapshot(role);
		if (request.getAppId() != null && !request.getAppId().equals(role.getAppId())) {
			if (PlatformAdminAuthorization.isReservedRoleCode(role.getCode())) {
				authorization.assertCanManageReservedRole(tenantId, role.getCode(), request.getAppId());
			}
			appAdminService.requireAppInTenant(request.getAppId(), tenantId);
			role.setAppId(request.getAppId());
		}
		if (StringUtils.hasText(request.getCode()) && !request.getCode().equals(role.getCode())) {
			String code = request.getCode().trim();
			if (role.getAppId() == null && PlatformAdminAuthorization.isReservedRoleCode(role.getCode())) {
				// 改掉 platform.admin / tenant.admin 的 code 等于一次性撤掉所有人的超管 / 租户管理员，可能把所有人锁在外面
				throw AdminRefusals.refuse(ErrorCodes.BUILTIN_PROTECTED, OP_UPDATE, "reserved-code-rename", tenantId,
						"role:" + id + " " + role.getCode(), role.getCode() + " 是系统保留角色，不能修改角色编码");
			}
			authorization.assertCanManageReservedRole(tenantId, code, role.getAppId());
			Role byCode = role.getAppId() == null
					? roleMapper.findByTenantIdAndCode(tenantId, code)
					: roleMapper.findByTenantIdAndAppIdAndCode(tenantId, role.getAppId(), code);
			if (byCode != null && !byCode.getId().equals(id)) {
				throw BusinessException.badRequest("Role code already exists");
			}
			role.setCode(code);
		}
		if (StringUtils.hasText(request.getName())) {
			role.setName(request.getName().trim());
		}
		if (request.getDescription() != null) {
			role.setDescription(request.getDescription());
		}
		if (StringUtils.hasText(request.getDataScope())) {
			role.setDataScope(request.getDataScope());
		}
		if (request.getIncludesRoleId() != null) {
			role.setIncludesRoleId(resolveIncludes(tenantId, id, request.getIncludesRoleId()));
		}
		roleMapper.update(role);
		Role updated = roleMapper.findById(id);
		adminAuditService.record("roles", id, AdminAuditService.UPDATE, before, roleSnapshot(updated));
		return toResponse(updated);
	}

	/**
	 * 删除角色。依次检查：系统内置角色 → 仍分配给用户 → 被其他角色继承，任一命中即拒绝并给出中文原因；
	 * 角色上的权限码 / 权限组绑定由外键级联删除，删除前的完整快照写入管理审计。
	 * <p>先对角色行加锁：检查通过后若有人并发分配该角色，插入 user_roles 会等锁并在删除后因外键失败，
	 * 不会出现「分配成功却被级联悄悄删掉」。
	 */
	@Transactional
	public void delete(UUID tenantId, UUID id) {
		authorization.requireTenantAccess(tenantId);
		Role role = roleMapper.findByIdForUpdate(id);
		if (role == null || !tenantId.equals(role.getTenantId())) {
			throw BusinessException.notFound("Role not found");
		}
		String appCode = appCodeOf(role);
		String label = roleLabel(role, appCode);
		String target = "role:" + id + " " + qualifiedCode(role, appCode);
		if (BuiltinRoles.isBuiltin(appCode, role.getCode())) {
			throw AdminRefusals.refuse(ErrorCodes.BUILTIN_PROTECTED, OP_DELETE, "builtin-check", tenantId, target,
					label + " 是系统内置角色，不能删除");
		}
		long assignedUsers = roleMapper.countAssignedUsers(id);
		if (assignedUsers > 0) {
			List<String> names = roleMapper.findAssignedUserNames(id, AdminRefusals.SAMPLE_LIMIT);
			throw AdminRefusals.refuse(ErrorCodes.RESOURCE_IN_USE, OP_DELETE, "assignment-check", tenantId, target,
					label + " 仍分配给 " + assignedUsers + " 个用户（" + AdminRefusals.sample(names, assignedUsers)
							+ "），请先在用户管理中移除这些用户的该角色后再删除");
		}
		List<Role> includers = roleMapper.findByIncludesRoleId(id);
		if (!includers.isEmpty()) {
			List<String> names = includers.stream()
					.limit(AdminRefusals.SAMPLE_LIMIT)
					.map(r -> roleLabel(r, appCodeOf(r)))
					.toList();
			throw AdminRefusals.refuse(ErrorCodes.RESOURCE_IN_USE, OP_DELETE, "includes-check", tenantId, target,
					label + " 被 " + includers.size() + " 个角色继承（" + AdminRefusals.sample(names, includers.size())
							+ "），请先取消这些角色的继承后再删除");
		}
		Map<String, Object> before = new LinkedHashMap<>(roleSnapshot(role));
		before.put("appCode", appCode);
		before.put("permissionCodes", permissionMapper.findByRoleId(id).stream()
				.map(Permission::getCode).sorted().toList());
		before.put("permissionGroupCodes", permissionGroupMapper.findByRoleId(id).stream()
				.map(PermissionGroup::getCode).sorted().toList());
		roleMapper.deleteById(id);
		adminAuditService.record("roles", id, AdminAuditService.DELETE, before, null);
	}

	@Transactional
	public RoleResponse assignPermissions(UUID tenantId, UUID roleId, AssignPermissionsRequest request) {
		authorization.requireTenantAccess(tenantId);
		Role role = requireRoleInTenant(roleId, tenantId);
		assertCanModify(tenantId, role, OP_ASSIGN_PERMISSIONS);
		List<Permission> previousPerms = permissionMapper.findByRoleId(roleId);
		List<String> beforeCodes = previousPerms.stream()
				.map(Permission::getCode)
				.sorted()
				.toList();
		List<Permission> resolved = resolveDirectPermissions(role, request.getPermissionCodes(), previousPerms);
		rolePermissionMapper.deleteByRoleId(roleId);
		for (Permission permission : resolved) {
			RolePermission rp = new RolePermission();
			rp.setRoleId(roleId);
			rp.setPermissionId(permission.getId());
			rolePermissionMapper.insert(rp);
		}
		List<String> afterCodes = resolved.stream().map(Permission::getCode).sorted().toList();
		adminAuditService.record("role_permissions", roleId, AdminAuditService.UPDATE,
				AdminAuditService.snapshot(
						"roleId", roleId,
						"roleCode", role.getCode(),
						"permissionCodes", beforeCodes),
				AdminAuditService.snapshot(
						"roleId", roleId,
						"roleCode", role.getCode(),
						"permissionCodes", afterCodes));
		return toResponse(roleMapper.findById(roleId));
	}

	/**
	 * 直接授予：新增只接受 MENU/BUTTON；角色上已有的 API/SCOPE 即使请求未带回也强制保留
	 *（控制台只提交 MENU/BUTTON，否则保存一次就会清空示例应用等存量 API）。
	 */
	private List<Permission> resolveDirectPermissions(Role role, List<String> permissionCodes,
			List<Permission> previouslyGranted) {
		LinkedHashSet<String> codes = new LinkedHashSet<>();
		if (permissionCodes != null) {
			for (String raw : permissionCodes) {
				if (StringUtils.hasText(raw)) {
					codes.add(raw.trim());
				}
			}
		}
		List<Permission> previous = previouslyGranted == null ? List.of() : previouslyGranted;
		Set<String> previousCodes = previous.stream()
				.map(Permission::getCode)
				.filter(StringUtils::hasText)
				.collect(Collectors.toSet());
		List<Permission> resolved = new ArrayList<>();
		LinkedHashSet<String> resolvedCodes = new LinkedHashSet<>();
		for (String code : codes) {
			Permission permission = permissionMapper.findByCode(code);
			if (permission == null) {
				throw BusinessException.notFound("Permission not found: " + code);
			}
			if (PrivilegedScopes.isPrivileged(code) || Boolean.TRUE.equals(permission.getPrivilegedMachineOnly())) {
				throw BusinessException.badRequest("Permission cannot be bound to a tenant role: " + code);
			}
			String kind = permission.getKind() == null ? "" : permission.getKind().trim().toUpperCase(Locale.ROOT);
			if (!DIRECT_PERMISSION_KINDS.contains(kind)) {
				if (!previousCodes.contains(code)) {
					throw BusinessException.badRequest(
							"角色直接授予新增只支持 MENU/BUTTON/SCOPE；存量 API 可保留，不能新加: " + code);
				}
			}
			resolved.add(permission);
			resolvedCodes.add(permission.getCode());
		}
		for (Permission prev : previous) {
			String kind = prev.getKind() == null ? "" : prev.getKind().trim().toUpperCase(Locale.ROOT);
			if ("API".equals(kind)
					&& StringUtils.hasText(prev.getCode())
					&& resolvedCodes.add(prev.getCode())) {
				resolved.add(prev);
			}
		}
		assertPermissionsMatchRoleApp(role, resolved);
		return resolved;
	}

	/**
	 * 应用角色只能挂 app_code 与本应用 code 一致的权限；租户全局角色不限。
	 * 空套餐允许挂到任意应用角色（无权限项可校验）。
	 */
	private void assertPermissionsMatchRoleApp(Role role, List<Permission> permissions) {
		if (role.getAppId() == null || permissions == null || permissions.isEmpty()) {
			return;
		}
		App app = appMapper.findById(role.getAppId());
		if (app == null || !StringUtils.hasText(app.getCode())) {
			return;
		}
		String appCode = app.getCode().trim();
		for (Permission permission : permissions) {
			if (permission == null) {
				continue;
			}
			if (!StringUtils.hasText(permission.getAppCode())) {
				throw BusinessException.badRequest(
						"权限未绑定应用，不能挂到应用角色: " + permission.getCode());
			}
			if (!appCode.equals(permission.getAppCode())) {
				throw BusinessException.badRequest(
						"应用角色只能授予本应用权限（app=" + appCode + "），不能挂: " + permission.getCode());
			}
		}
	}

	@Transactional
	public RoleResponse assignPermissionGroups(UUID tenantId, UUID roleId, AssignPermissionGroupsRequest request) {
		authorization.requireTenantAccess(tenantId);
		Role role = requireRoleInTenant(roleId, tenantId);
		assertCanModify(tenantId, role, OP_ASSIGN_GROUPS);
		List<String> beforeCodes = permissionGroupMapper.findByRoleId(roleId).stream()
				.map(PermissionGroup::getCode)
				.sorted()
				.toList();
		rolePermissionGroupMapper.deleteByRoleId(roleId);
		if (request.getGroupCodes() != null) {
			for (String code : request.getGroupCodes()) {
				if (!StringUtils.hasText(code)) {
					continue;
				}
				var group = permissionGroupMapper.findByCode(code.trim());
				if (group == null) {
					throw BusinessException.notFound("Permission group not found: " + code);
				}
				List<Permission> groupPerms = permissionGroupMapper.findPermissionsByGroupId(group.getId());
				rejectPrivilegedPermissions(groupPerms);
				assertPermissionsMatchRoleApp(role, groupPerms);
				RolePermissionGroup row = new RolePermissionGroup();
				row.setRoleId(roleId);
				row.setGroupId(group.getId());
				rolePermissionGroupMapper.insert(row);
			}
		}
		List<String> afterCodes = AdminAuditService.sortedCopy(request.getGroupCodes());
		adminAuditService.record("role_permission_groups", roleId, AdminAuditService.UPDATE,
				AdminAuditService.snapshot(
						"roleId", roleId,
						"roleCode", role.getCode(),
						"groupCodes", beforeCodes),
				AdminAuditService.snapshot(
						"roleId", roleId,
						"roleCode", role.getCode(),
						"groupCodes", afterCodes));
		return toResponse(roleMapper.findById(roleId));
	}

	private void rejectPrivilegedPermissions(List<Permission> permissions) {
		if (permissions == null) {
			return;
		}
		for (Permission p : permissions) {
			if (p != null && (PrivilegedScopes.isPrivileged(p.getCode()) || Boolean.TRUE.equals(p.getPrivilegedMachineOnly()))) {
				throw BusinessException.badRequest("Permission cannot be bound to a tenant role: " + p.getCode());
			}
		}
	}

	/**
	 * 系统内置角色（source = SYSTEM 或登记在 {@link BuiltinRoles}）只有平台超级管理员能改名称、范围、继承和授权；
	 * 租户管理员只读，拒绝时记录操作人、租户、操作和原因。
	 */
	private void assertCanModify(UUID tenantId, Role role, String op) {
		String appCode = appCodeOf(role);
		if (!RoleSources.isSystem(role, appCode) || authorization.isPlatformAdmin()) {
			return;
		}
		throw AdminRefusals.refuse(ErrorCodes.SYSTEM_ROLE_PROTECTED, op, "system-role-check", tenantId,
				"role:" + role.getId() + " " + qualifiedCode(role, appCode),
				roleLabel(role, appCode) + " 是系统内置角色，只有平台超级管理员可以修改");
	}

	private Role requireRoleInTenant(UUID id, UUID tenantId) {
		Role role = roleMapper.findById(id);
		if (role == null || !tenantId.equals(role.getTenantId())) {
			throw BusinessException.notFound("Role not found");
		}
		return role;
	}

	private UUID resolveIncludes(UUID tenantId, UUID roleId, UUID includesRoleId) {
		if (includesRoleId == null) {
			return null;
		}
		if (includesRoleId.equals(roleId)) {
			throw BusinessException.badRequest("Role cannot include itself");
		}
		Role included = requireRoleInTenant(includesRoleId, tenantId);
		if (PlatformAdminAuthorization.isReservedRoleCode(included.getCode())) {
			authorization.assertCanManageReservedRole(tenantId, included.getCode(), included.getAppId());
		}
		Set<UUID> seen = new HashSet<>();
		seen.add(roleId);
		Role cursor = included;
		while (cursor != null) {
			if (!seen.add(cursor.getId())) {
				throw BusinessException.badRequest("Role include cycle");
			}
			if (cursor.getIncludesRoleId() == null) {
				break;
			}
			cursor = roleMapper.findById(cursor.getIncludesRoleId());
		}
		return includesRoleId;
	}

	private String appCodeOf(Role role) {
		if (role.getAppId() == null) {
			return null;
		}
		App app = appMapper.findById(role.getAppId());
		return app == null ? null : app.getCode();
	}

	/** 例如 {@code desk:leader}；租户级角色只有 code。 */
	private static String qualifiedCode(Role role, String appCode) {
		return appCode == null ? role.getCode() : appCode + ":" + role.getCode();
	}

	/** 拒绝原因里展示的角色名，例如 {@code 角色「应用负责人」(desk:leader)}。 */
	private static String roleLabel(Role role, String appCode) {
		return "角色「" + role.getName() + "」(" + qualifiedCode(role, appCode) + ")";
	}

	private Map<String, Object> roleSnapshot(Role role) {
		return AdminAuditService.snapshot(
				"id", role.getId(),
				"tenantId", role.getTenantId(),
				"appId", role.getAppId(),
				"code", role.getCode(),
				"name", role.getName(),
				"description", role.getDescription(),
				"dataScope", role.getDataScope(),
				"includesRoleId", role.getIncludesRoleId(),
				"source", role.getSource(),
				"createdBy", role.getCreatedBy());
	}

	private RoleResponse toResponse(Role role) {
		RoleResponse response = new RoleResponse();
		response.setId(role.getId());
		response.setTenantId(role.getTenantId());
		response.setAppId(role.getAppId());
		if (role.getAppId() != null) {
			App app = appMapper.findById(role.getAppId());
			if (app != null) {
				response.setAppCode(app.getCode());
			}
		}
		response.setCode(role.getCode());
		response.setBuiltin(BuiltinRoles.isBuiltin(response.getAppCode(), role.getCode()));
		response.setSource(role.getSource());
		response.setCreatedBy(role.getCreatedBy());
		response.setName(role.getName());
		response.setDescription(role.getDescription());
		response.setDataScope(role.getDataScope());
		response.setIncludesRoleId(role.getIncludesRoleId());
		if (role.getIncludesRoleId() != null) {
			Role included = roleMapper.findById(role.getIncludesRoleId());
			if (included != null) {
				response.setIncludesRoleCode(included.getCode());
			}
		}
		response.setPermissionCodes(permissionMapper.findByRoleId(role.getId()).stream()
				.map(Permission::getCode)
				.collect(Collectors.toList()));
		response.setPermissionGroupCodes(permissionGroupMapper.findByRoleId(role.getId()).stream()
				.map(PermissionGroup::getCode)
				.collect(Collectors.toList()));
		response.setCreatedAt(role.getCreatedAt());
		response.setUpdatedAt(role.getUpdatedAt());
		return response;
	}
}
