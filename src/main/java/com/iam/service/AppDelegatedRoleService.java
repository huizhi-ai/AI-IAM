package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.RolePermission;
import com.iam.dto.DelegatedRoleCreateRequest;
import com.iam.dto.DelegatedRoleDetail;
import com.iam.dto.DelegatedRoleUpdateRequest;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.RolePermissionMapper;
import com.iam.service.AppDelegatedAdminService.Access;
import com.iam.service.AppDelegatedAdminService.OperatorContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * 业务系统「角色权限」页的委托角色管理：在 {@code <app>} 应用下新建 / 编辑 / 删除自建角色。
 *
 * <p>规则（全部在 IAM 服务端强制，不依赖前端）：
 * <ul>
 *   <li>只处理本租户、本应用（roles.app_id = app）的角色；租户级角色（app_id 为空）和其他应用的角色一律 404。</li>
 *   <li>本应用的 {@code admin}、{@code user} 不返回给业务系统（404）；其他内置角色（member / leader）只读。</li>
 *   <li>只能看到 / 操作权限码 ⊆ 操作人、数据范围不宽于操作人的角色；继承了该角色的其他角色也必须在操作人范围内。</li>
 *   <li>提交的权限码必须是本应用 MENU/BUTTON 码，且 ⊆ 操作人；{@code <app>.sys.*} 管理码只有
 *       {@link AppDelegatedAdminService#DELEGABLE_SYS_SUFFIXES} 里的可以授予自建角色（旧码 role.manage 永远不行）。</li>
 *   <li>新建 / 编辑 / 删除分别要求 {@code <app>.sys.role.create / edit / delete}（或旧码 {@code <app>.sys.role.manage}）。</li>
 *   <li>不能编辑 / 删除自己持有的角色（含经继承间接持有）；有成员或被继承的角色不能删。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AppDelegatedRoleService {

	/** 业务系统看不到的本应用内置角色。 */
	public static final Set<String> HIDDEN_ROLE_CODES = Set.of("admin", "user");
	public static final String CUSTOM_ROLE_CODE_PREFIX = "_custom_";
	static final int MAX_NAME_LENGTH = 256;
	static final int MAX_DESCRIPTION_LENGTH = 512;
	private static final int CODE_ATTEMPTS = 5;

	private static final String MSG_NOT_FOUND = "角色不存在";
	private static final Map<String, String> MESSAGES = Map.of(
			DelegatedReasonCodes.NO_ROLE_MANAGE_PERMISSION, "操作人没有角色管理权限",
			DelegatedReasonCodes.BUILTIN_ROLE_LOCKED, "内置角色不能修改或删除",
			DelegatedReasonCodes.OPERATOR_HOLDS_ROLE, "不能修改或删除自己持有的角色",
			DelegatedReasonCodes.ROLE_EXCEEDS_OPERATOR_PERMISSIONS, "角色的权限超出了你自己的权限",
			DelegatedReasonCodes.ROLE_EXCEEDS_OPERATOR_SCOPE, "角色的数据范围比你自己的更宽",
			DelegatedReasonCodes.ROLE_HAS_MEMBERS, "角色还有成员，请先移除成员",
			DelegatedReasonCodes.ROLE_INHERITED_BY_OTHERS, "角色被其他角色继承，不能删除",
			DelegatedReasonCodes.PERMISSION_CODE_INVALID, "权限码无效或不能授予",
			DelegatedReasonCodes.ROLE_CODE_CONFLICT, "角色编码冲突，请重试");

	private final AppDelegatedAdminService delegatedAdminService;
	private final RoleMapper roleMapper;
	private final PermissionMapper permissionMapper;
	private final RolePermissionMapper rolePermissionMapper;
	private final AdminAuditService adminAuditService;

	/** {@code GET /roles?view=manage}：角色管理页的列表，已隐藏 admin/user，只含操作人范围内的角色。 */
	public List<DelegatedRoleDetail> listManageableRoles(UUID tenantId, String appCode, UUID operatorUserId) {
		OperatorContext operator = delegatedAdminService.requireOperator(tenantId, appCode, operatorUserId,
				"listManageableRoles", Access.VIEW);
		RoleGraph graph = loadGraph(operator);
		return graph.appRoles().stream()
				.filter(role -> !isHidden(role))
				.filter(role -> rangeReason(operator, graph, role) == null)
				.sorted(Comparator.comparing((Role role) -> !isBuiltin(operator, role))
						.thenComparing(Role::getCode, Comparator.nullsLast(String::compareTo)))
				.map(role -> toDetail(operator, graph, role))
				.toList();
	}

	public DelegatedRoleDetail getRole(UUID tenantId, String appCode, UUID operatorUserId, UUID roleId) {
		OperatorContext operator = delegatedAdminService.requireOperator(tenantId, appCode, operatorUserId,
				"getRole", Access.VIEW);
		Role role = requireVisibleRole(operator, roleId, "getRole", false);
		RoleGraph graph = loadGraph(operator);
		String range = rangeReason(operator, graph, role);
		if (range != null) {
			throw reject(operator, "getRole", roleId, range, "角色不在操作人范围内");
		}
		return toDetail(operator, graph, role);
	}

	@Transactional
	public DelegatedRoleDetail createRole(UUID tenantId, String appCode, UUID operatorUserId,
			DelegatedRoleCreateRequest request) {
		OperatorContext operator = delegatedAdminService.requireOperator(tenantId, appCode, operatorUserId,
				"createRole", Access.ROLE_CREATE);
		if (request == null) {
			throw invalid(operator, "createRole", null, "请求体不能为空");
		}
		String name = requireName(operator, "createRole", null, request.getName());
		String description = normalizeDescription(operator, "createRole", null, request.getDescription());
		Map<String, Permission> catalog = appCatalog(operator);
		RoleGraph graph = loadGraph(operator);

		Set<String> codes = new LinkedHashSet<>(normalizeCodes(request.getPermissionCodes()));
		String sourceScope = null;
		if (request.getCopyFromRoleId() != null) {
			Role source = requireVisibleRole(operator, request.getCopyFromRoleId(), "createRole.copyFrom", false);
			String range = rangeReason(operator, graph, source);
			if (range != null) {
				throw reject(operator, "createRole.copyFrom", source.getId(), range, "复制来源角色不在操作人范围内");
			}
			// 复制来源的有效 MENU/BUTTON 码作为直接码；不可委托的 sys 管理码不复制（自建角色不能带）
			for (String code : effectiveMenuButtonCodes(operator, graph, source, catalog)) {
				if (AppDelegatedAdminService.isDelegableCode(operator.app().getCode(), code)) {
					codes.add(code);
				}
			}
			sourceScope = source.getDataScope();
		}
		String dataScope = request.getDataScope() == null
				? (sourceScope != null ? sourceScope : DataScopes.SELF)
				: requireDataScope(operator, "createRole", null, request.getDataScope());
		validateGrantableCodes(operator, "createRole", null, codes, Set.of(), catalog);
		if (!DataScopes.isNotWiderThan(dataScope, operator.dataScope())) {
			throw reject(operator, "createRole", null, DelegatedReasonCodes.ROLE_EXCEEDS_OPERATOR_SCOPE,
					"dataScope=" + dataScope + " 宽于操作人 " + operator.dataScope());
		}

		Role role = new Role();
		role.setId(UUID.randomUUID());
		role.setTenantId(operator.tenantId());
		role.setAppId(operator.app().getId());
		role.setCode(generateCode(operator));
		role.setName(name);
		role.setDescription(description);
		role.setDataScope(dataScope);
		role.setIncludesRoleId(null);
		role.setSource(RoleSources.USER);
		role.setCreatedBy(operator.user().getId());
		try {
			roleMapper.insert(role);
		}
		catch (DuplicateKeyException ex) {
			throw conflict(operator, "createRole", role.getCode());
		}
		OffsetDateTime now = OffsetDateTime.now();
		for (String code : codes) {
			insertRolePermission(role.getId(), catalog.get(code).getId(), now);
		}
		List<String> sortedCodes = sorted(codes);
		adminAuditService.record("roles", role.getId(), AdminAuditService.CREATE, null,
				roleSnapshot(operator, role, sortedCodes, request.getCopyFromRoleId()));
		adminAuditService.record("role_permissions", role.getId(), AdminAuditService.CREATE, null,
				permissionSnapshot(operator, role, sortedCodes));
		log.info("delegated createRole ok operator={} tenant={} app={} role={} code={} dataScope={} permissionCount={}",
				operator.user().getId(), operator.tenantId(), operator.app().getCode(), role.getId(), role.getCode(),
				dataScope, codes.size());
		return toDetail(operator, loadGraph(operator), role);
	}

	@Transactional
	public DelegatedRoleDetail updateRole(UUID tenantId, String appCode, UUID operatorUserId, UUID roleId,
			DelegatedRoleUpdateRequest request) {
		OperatorContext operator = delegatedAdminService.requireOperator(tenantId, appCode, operatorUserId,
				"updateRole", Access.ROLE_EDIT);
		if (request == null) {
			throw invalid(operator, "updateRole", roleId, "请求体不能为空");
		}
		Role role = requireVisibleRole(operator, roleId, "updateRole", true);
		RoleGraph graph = loadGraph(operator);
		String reason = editReason(operator, graph, role);
		if (reason != null) {
			throw reject(operator, "updateRole", roleId, reason, "角色 code=" + role.getCode());
		}
		String name = requireName(operator, "updateRole", roleId, request.getName());
		String description = normalizeDescription(operator, "updateRole", roleId, request.getDescription());
		String dataScope = request.getDataScope() == null
				? role.getDataScope()
				: requireDataScope(operator, "updateRole", roleId, request.getDataScope());
		if (!DataScopes.isNotWiderThan(dataScope, operator.dataScope())) {
			throw reject(operator, "updateRole", roleId, DelegatedReasonCodes.ROLE_EXCEEDS_OPERATOR_SCOPE,
					"dataScope=" + dataScope + " 宽于操作人 " + operator.dataScope());
		}
		Map<String, Permission> catalog = appCatalog(operator);
		List<Permission> currentDirect = nullToEmpty(permissionMapper.findByRoleId(role.getId()));
		// 可编辑层：本应用、非 sys 的 MENU/BUTTON 直接码；API/SCOPE、权限组、sys 码、其他应用的码原样保留
		Map<String, Permission> editableDirect = new HashMap<>();
		Set<String> lockedDirect = new HashSet<>();
		for (Permission permission : currentDirect) {
			if (permission == null || !StringUtils.hasText(permission.getCode())) {
				continue;
			}
			if (isEditableLayer(operator, permission)) {
				editableDirect.put(permission.getCode(), permission);
			}
			else {
				lockedDirect.add(permission.getCode());
			}
		}
		List<String> beforeCodes = sorted(directMenuButtonCodes(operator, currentDirect));
		Set<String> target = request.getPermissionCodes() == null
				? new LinkedHashSet<>(editableDirect.keySet())
				: new LinkedHashSet<>(normalizeCodes(request.getPermissionCodes()));
		// 已直接挂在角色上的锁定码（如 IAM 后台授予的 sys 码）原样提交回来视为不变，不报错
		target.removeAll(lockedDirect);
		validateGrantableCodes(operator, "updateRole", roleId, target, editableDirect.keySet(), catalog);

		Map<String, Object> before = roleSnapshot(operator, role, beforeCodes, null);
		role.setName(name);
		role.setDescription(description);
		role.setDataScope(dataScope);
		roleMapper.update(role);
		OffsetDateTime now = OffsetDateTime.now();
		for (Map.Entry<String, Permission> entry : editableDirect.entrySet()) {
			if (!target.contains(entry.getKey())) {
				rolePermissionMapper.delete(role.getId(), entry.getValue().getId());
			}
		}
		for (String code : target) {
			if (!editableDirect.containsKey(code)) {
				insertRolePermission(role.getId(), catalog.get(code).getId(), now);
			}
		}
		List<String> afterCodes = new ArrayList<>(target);
		for (Permission permission : currentDirect) {
			if (permission != null && lockedDirect.contains(permission.getCode()) && isMenuOrButton(permission)
					&& operator.app().getCode().equals(permission.getAppCode())) {
				afterCodes.add(permission.getCode());
			}
		}
		afterCodes = sorted(afterCodes);
		adminAuditService.record("roles", role.getId(), AdminAuditService.UPDATE, before,
				roleSnapshot(operator, role, afterCodes, null));
		adminAuditService.record("role_permissions", role.getId(), AdminAuditService.UPDATE,
				permissionSnapshot(operator, role, beforeCodes), permissionSnapshot(operator, role, afterCodes));
		log.info("delegated updateRole ok operator={} tenant={} app={} role={} code={} dataScope={} permissionCount={}",
				operator.user().getId(), operator.tenantId(), operator.app().getCode(), role.getId(), role.getCode(),
				dataScope, afterCodes.size());
		return toDetail(operator, loadGraph(operator), role);
	}

	@Transactional
	public void deleteRole(UUID tenantId, String appCode, UUID operatorUserId, UUID roleId) {
		OperatorContext operator = delegatedAdminService.requireOperator(tenantId, appCode, operatorUserId,
				"deleteRole", Access.ROLE_DELETE);
		// 行锁：并发的 user_roles 插入 / includes_role 指向它时，外键检查会等锁，不会删掉正在被授予的角色
		Role role = requireVisibleRole(operator, roleId, "deleteRole", true);
		RoleGraph graph = loadGraph(operator);
		String reason = deleteReason(operator, graph, role);
		if (DelegatedReasonCodes.ROLE_HAS_MEMBERS.equals(reason)) {
			long memberCount = roleMapper.countAssignedUsers(role.getId());
			throw reject(operator, "deleteRole", roleId, reason,
					"角色 code=" + role.getCode() + " 仍有 " + memberCount + " 名成员",
					Map.of("memberCount", memberCount));
		}
		if (reason != null) {
			throw reject(operator, "deleteRole", roleId, reason, "角色 code=" + role.getCode());
		}
		List<String> beforeCodes = sorted(directMenuButtonCodes(operator,
				nullToEmpty(permissionMapper.findByRoleId(role.getId()))));
		rolePermissionMapper.deleteByRoleId(role.getId());
		roleMapper.deleteById(role.getId());
		adminAuditService.record("role_permissions", role.getId(), AdminAuditService.DELETE,
				permissionSnapshot(operator, role, beforeCodes), null);
		adminAuditService.record("roles", role.getId(), AdminAuditService.DELETE,
				roleSnapshot(operator, role, beforeCodes, null), null);
		log.info("delegated deleteRole ok operator={} tenant={} app={} role={} code={}",
				operator.user().getId(), operator.tenantId(), operator.app().getCode(), role.getId(), role.getCode());
	}

	// ---- 规则 ----

	/** 角色是否在操作人可见 / 可管理的范围内（自身及所有继承它的角色）。null = 在范围内。 */
	String rangeReason(OperatorContext operator, RoleGraph graph, Role role) {
		List<Role> affected = new ArrayList<>();
		affected.add(role);
		affected.addAll(graph.transitiveIncluders(role.getId()));
		for (Role candidate : affected) {
			if (!operator.permissionCodes().containsAll(graph.effectiveCodes(candidate))) {
				return DelegatedReasonCodes.ROLE_EXCEEDS_OPERATOR_PERMISSIONS;
			}
		}
		for (Role candidate : affected) {
			if (!DataScopes.isNotWiderThan(candidate.getDataScope(), operator.dataScope())) {
				return DelegatedReasonCodes.ROLE_EXCEEDS_OPERATOR_SCOPE;
			}
		}
		return null;
	}

	/** 编辑：要求 {@code <app>.sys.role.edit}（或旧码 manage），再看角色本身是否可改。 */
	String editReason(OperatorContext operator, RoleGraph graph, Role role) {
		if (!operator.canEditRoles()) {
			return DelegatedReasonCodes.NO_ROLE_MANAGE_PERMISSION;
		}
		return lockReason(operator, graph, role);
	}

	/** 内置、操作人自己持有、超出操作人范围的角色既不能改也不能删。 */
	String lockReason(OperatorContext operator, RoleGraph graph, Role role) {
		if (isBuiltin(operator, role)) {
			return DelegatedReasonCodes.BUILTIN_ROLE_LOCKED;
		}
		if (graph.operatorHeldRoleIds().contains(role.getId())) {
			return DelegatedReasonCodes.OPERATOR_HOLDS_ROLE;
		}
		return rangeReason(operator, graph, role);
	}

	/** 删除：要求 {@code <app>.sys.role.delete}（或旧码 manage），角色可改，且没有成员、没有被继承。 */
	String deleteReason(OperatorContext operator, RoleGraph graph, Role role) {
		if (!operator.canDeleteRoles()) {
			return DelegatedReasonCodes.NO_ROLE_MANAGE_PERMISSION;
		}
		String reason = lockReason(operator, graph, role);
		if (reason != null) {
			return reason;
		}
		if (roleMapper.countAssignedUsers(role.getId()) > 0) {
			return DelegatedReasonCodes.ROLE_HAS_MEMBERS;
		}
		if (!nullToEmpty(roleMapper.findByIncludesRoleId(role.getId())).isEmpty()) {
			return DelegatedReasonCodes.ROLE_INHERITED_BY_OTHERS;
		}
		return null;
	}

	/**
	 * 新提交的码：必须存在、属于本应用、是 MENU/BUTTON、不是 sys 管理码，并且 ⊆ 操作人。
	 * {@code alreadyGranted} 里的码（角色上已有的可编辑层）保持不变时不重复校验归属，但仍要求 ⊆ 操作人。
	 */
	private void validateGrantableCodes(OperatorContext operator, String operation, UUID roleId,
			Collection<String> codes, Set<String> alreadyGranted, Map<String, Permission> catalog) {
		String appCode = operator.app().getCode();
		for (String code : codes) {
			Permission permission = catalog.get(code);
			if (permission == null || !isMenuOrButton(permission)) {
				throw reject(operator, operation, roleId, DelegatedReasonCodes.PERMISSION_CODE_INVALID,
						"权限码不存在或不是本应用的 MENU/BUTTON: " + code);
			}
			if (!AppDelegatedAdminService.isDelegableCode(appCode, code) && !alreadyGranted.contains(code)) {
				throw reject(operator, operation, roleId, DelegatedReasonCodes.PERMISSION_CODE_INVALID,
						"管理码不能授予自建角色: " + code);
			}
		}
		for (String code : codes) {
			if (!operator.permissionCodes().contains(code)) {
				throw reject(operator, operation, roleId, DelegatedReasonCodes.ROLE_EXCEEDS_OPERATOR_PERMISSIONS,
						"操作人没有权限码: " + code);
			}
		}
	}

	// ---- 查询与组装 ----

	private Role requireVisibleRole(OperatorContext operator, UUID roleId, String operation, boolean forUpdate) {
		if (roleId == null) {
			throw invalid(operator, operation, null, "roleId 不能为空");
		}
		Role role = forUpdate ? roleMapper.findByIdForUpdate(roleId) : roleMapper.findById(roleId);
		if (role == null || !operator.tenantId().equals(role.getTenantId()) || role.getAppId() == null
				|| !operator.app().getId().equals(role.getAppId()) || isHidden(role)) {
			log.warn("delegated {} failed operator={} tenant={} app={} role={} reason={}",
					operation, operator.user().getId(), operator.tenantId(), operator.app().getCode(), roleId,
					role == null ? "角色不存在" : "角色不属于本租户本应用或对业务系统隐藏");
			throw BusinessException.notFound(MSG_NOT_FOUND);
		}
		return role;
	}

	private static boolean isHidden(Role role) {
		return role.getAppId() == null || HIDDEN_ROLE_CODES.contains(role.getCode());
	}

	private static boolean isBuiltin(OperatorContext operator, Role role) {
		return RoleSources.isSystem(role, operator.app().getCode());
	}

	private boolean isEditableLayer(OperatorContext operator, Permission permission) {
		return isMenuOrButton(permission)
				&& operator.app().getCode().equals(permission.getAppCode())
				&& AppDelegatedAdminService.isDelegableCode(operator.app().getCode(), permission.getCode());
	}

	private static boolean isMenuOrButton(Permission permission) {
		return permission != null && ("MENU".equals(permission.getKind()) || "BUTTON".equals(permission.getKind()));
	}

	private Map<String, Permission> appCatalog(OperatorContext operator) {
		Map<String, Permission> catalog = new HashMap<>();
		for (Permission permission : nullToEmpty(permissionMapper.findAll())) {
			if (permission != null && StringUtils.hasText(permission.getCode())
					&& operator.app().getCode().equals(permission.getAppCode())) {
				catalog.put(permission.getCode(), permission);
			}
		}
		return catalog;
	}

	private DelegatedRoleDetail toDetail(OperatorContext operator, RoleGraph graph, Role role) {
		Set<String> direct = directMenuButtonCodes(operator, nullToEmpty(permissionMapper.findByRoleId(role.getId())));
		Set<String> self = menuButtonCodes(operator, graph.ownEffective(role.getId()));
		Set<String> inherited = new TreeSet<>();
		for (Role ancestor : graph.chain(role)) {
			if (!ancestor.getId().equals(role.getId())) {
				inherited.addAll(menuButtonCodes(operator, graph.ownEffective(ancestor.getId())));
			}
		}
		inherited.removeAll(direct);
		Set<String> effective = new TreeSet<>(self);
		effective.addAll(direct);
		effective.addAll(inherited);

		DelegatedRoleDetail detail = new DelegatedRoleDetail();
		detail.setId(role.getId());
		detail.setCode(role.getCode());
		detail.setName(role.getName());
		detail.setDescription(role.getDescription());
		detail.setDataScope(role.getDataScope());
		detail.setBuiltin(isBuiltin(operator, role));
		detail.setSource(role.getSource());
		detail.setCreatedBy(role.getCreatedBy());
		detail.setIncludesRoleId(role.getIncludesRoleId());
		Role included = role.getIncludesRoleId() == null ? null : graph.byId(role.getIncludesRoleId());
		detail.setIncludesRoleCode(included == null ? null : included.getCode());
		detail.setDirectPermissionCodes(sorted(direct));
		detail.setInheritedPermissionCodes(List.copyOf(inherited));
		detail.setEffectivePermissionCodes(List.copyOf(effective));
		detail.setAssignedUserCount(roleMapper.countAssignedUsers(role.getId()));
		String editReason = editReason(operator, graph, role);
		detail.setEditable(editReason == null);
		detail.setUneditableReason(editReason);
		String lockReason = operator.canDeleteRoles() ? lockReason(operator, graph, role)
				: DelegatedReasonCodes.NO_ROLE_MANAGE_PERMISSION;
		String deleteReason = lockReason != null ? lockReason
				: detail.getAssignedUserCount() > 0 ? DelegatedReasonCodes.ROLE_HAS_MEMBERS
				: !graph.directIncluders(role.getId()).isEmpty() ? DelegatedReasonCodes.ROLE_INHERITED_BY_OTHERS
				: null;
		detail.setDeletable(deleteReason == null);
		detail.setUndeletableReason(deleteReason);
		return detail;
	}

	private Set<String> effectiveMenuButtonCodes(OperatorContext operator, RoleGraph graph, Role role,
			Map<String, Permission> catalog) {
		Set<String> codes = new LinkedHashSet<>();
		for (Role ancestor : graph.chain(role)) {
			for (String code : menuButtonCodes(operator, graph.ownEffective(ancestor.getId()))) {
				if (catalog.containsKey(code)) {
					codes.add(code);
				}
			}
		}
		return codes;
	}

	private Set<String> directMenuButtonCodes(OperatorContext operator, List<Permission> permissions) {
		return menuButtonCodes(operator, permissions);
	}

	private Set<String> menuButtonCodes(OperatorContext operator, List<Permission> permissions) {
		Set<String> codes = new TreeSet<>();
		for (Permission permission : permissions) {
			if (isMenuOrButton(permission) && StringUtils.hasText(permission.getCode())
					&& operator.app().getCode().equals(permission.getAppCode())) {
				codes.add(permission.getCode());
			}
		}
		return codes;
	}

	private RoleGraph loadGraph(OperatorContext operator) {
		List<Role> tenantRoles = nullToEmpty(roleMapper.findByTenantId(operator.tenantId()));
		return new RoleGraph(operator, tenantRoles, roleMapper, permissionMapper);
	}

	private String generateCode(OperatorContext operator) {
		String prefix = operator.app().getCode().toLowerCase(Locale.ROOT) + CUSTOM_ROLE_CODE_PREFIX;
		for (int i = 0; i < CODE_ATTEMPTS; i++) {
			String candidate = prefix + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
			if (roleMapper.findByTenantIdAndAppIdAndCode(operator.tenantId(), operator.app().getId(), candidate) == null) {
				return candidate;
			}
		}
		throw conflict(operator, "createRole", prefix + "*");
	}

	private void insertRolePermission(UUID roleId, UUID permissionId, OffsetDateTime now) {
		RolePermission binding = new RolePermission();
		binding.setRoleId(roleId);
		binding.setPermissionId(permissionId);
		binding.setGrantedAt(now);
		rolePermissionMapper.insert(binding);
	}

	private String requireName(OperatorContext operator, String operation, UUID roleId, String raw) {
		String name = raw == null ? null : raw.trim();
		if (!StringUtils.hasText(name)) {
			throw invalid(operator, operation, roleId, "角色名称不能为空");
		}
		if (name.length() > MAX_NAME_LENGTH) {
			throw invalid(operator, operation, roleId, "角色名称不能超过 " + MAX_NAME_LENGTH + " 个字符");
		}
		return name;
	}

	private String normalizeDescription(OperatorContext operator, String operation, UUID roleId, String raw) {
		String description = raw == null ? null : raw.trim();
		if (description != null && description.length() > MAX_DESCRIPTION_LENGTH) {
			throw invalid(operator, operation, roleId, "角色描述不能超过 " + MAX_DESCRIPTION_LENGTH + " 个字符");
		}
		return StringUtils.hasText(description) ? description : null;
	}

	private String requireDataScope(OperatorContext operator, String operation, UUID roleId, String raw) {
		String scope = raw == null ? null : raw.trim().toUpperCase(Locale.ROOT);
		if (scope == null || !DataScopes.ORDER.contains(scope)) {
			throw invalid(operator, operation, roleId, "dataScope 只能是 " + String.join("/", DataScopes.ORDER));
		}
		return scope;
	}

	private static List<String> normalizeCodes(List<String> raw) {
		List<String> codes = new ArrayList<>();
		if (raw != null) {
			for (String code : raw) {
				if (StringUtils.hasText(code) && !codes.contains(code.trim())) {
					codes.add(code.trim());
				}
			}
		}
		return codes;
	}

	private static List<String> sorted(Collection<String> codes) {
		return codes.stream().sorted().distinct().toList();
	}

	private static <T> List<T> nullToEmpty(List<T> values) {
		return values == null ? List.of() : values;
	}

	private Map<String, Object> roleSnapshot(OperatorContext operator, Role role, List<String> permissionCodes,
			UUID copyFromRoleId) {
		return AdminAuditService.snapshot(
				"source", AppDelegatedAdminService.SOURCE,
				"operatorUserId", operator.user().getId(),
				"tenantId", operator.tenantId(),
				"appCode", operator.app().getCode(),
				"code", role.getCode(),
				"name", role.getName(),
				"description", role.getDescription(),
				"dataScope", role.getDataScope(),
				"permissionCodes", permissionCodes,
				"copyFromRoleId", copyFromRoleId);
	}

	private Map<String, Object> permissionSnapshot(OperatorContext operator, Role role, List<String> permissionCodes) {
		return AdminAuditService.snapshot(
				"source", AppDelegatedAdminService.SOURCE,
				"operatorUserId", operator.user().getId(),
				"tenantId", operator.tenantId(),
				"appCode", operator.app().getCode(),
				"roleCode", role.getCode(),
				"permissionCodes", permissionCodes);
	}

	private BusinessException reject(OperatorContext operator, String operation, UUID roleId, String reasonCode,
			String detail) {
		return reject(operator, operation, roleId, reasonCode, detail, Map.of());
	}

	/** 拒绝并在响应 {@code data} 里带上 {@code reasonCode} 和额外字段（如 {@code memberCount}）。 */
	private BusinessException reject(OperatorContext operator, String operation, UUID roleId, String reasonCode,
			String detail, Map<String, Object> extra) {
		log.warn("delegated {} failed operator={} email={} tenant={} app={} role={} reasonCode={} reason={}",
				operation, operator.user().getId(), operator.user().getEmail(), operator.tenantId(),
				operator.app().getCode(), roleId, reasonCode, detail);
		Map<String, Object> data = new java.util.LinkedHashMap<>();
		data.put("reasonCode", reasonCode);
		data.putAll(extra);
		return new BusinessException(ErrorCodes.FORBIDDEN, MESSAGES.getOrDefault(reasonCode, reasonCode), data);
	}

	private BusinessException conflict(OperatorContext operator, String operation, String code) {
		log.warn("delegated {} failed operator={} tenant={} app={} code={} reasonCode={} reason=角色 code 已存在",
				operation, operator.user().getId(), operator.tenantId(), operator.app().getCode(), code,
				DelegatedReasonCodes.ROLE_CODE_CONFLICT);
		return BusinessException.withReason(ErrorCodes.CONFLICT,
				MESSAGES.get(DelegatedReasonCodes.ROLE_CODE_CONFLICT), DelegatedReasonCodes.ROLE_CODE_CONFLICT);
	}

	private BusinessException invalid(OperatorContext operator, String operation, UUID roleId, String message) {
		log.warn("delegated {} failed operator={} tenant={} app={} role={} reason={}",
				operation, operator.user().getId(), operator.tenantId(), operator.app().getCode(), roleId, message);
		return new BusinessException(ErrorCodes.VALIDATION_FAILED, message);
	}

	/**
	 * 本租户角色的继承关系快照：一次请求内缓存每个角色自身的有效权限（直接 + 权限组 + API 绑定），
	 * 并预先算出操作人持有（含继承）的角色 id。
	 */
	static final class RoleGraph {

		private final OperatorContext operator;
		private final Map<UUID, Role> rolesById = new HashMap<>();
		private final Map<UUID, List<Role>> includersById = new HashMap<>();
		private final Map<UUID, List<Permission>> ownEffective = new HashMap<>();
		private final RoleMapper roleMapper;
		private final PermissionMapper permissionMapper;
		private final Set<UUID> operatorHeldRoleIds;

		RoleGraph(OperatorContext operator, List<Role> tenantRoles, RoleMapper roleMapper,
				PermissionMapper permissionMapper) {
			this.operator = operator;
			this.roleMapper = roleMapper;
			this.permissionMapper = permissionMapper;
			for (Role role : tenantRoles) {
				if (role != null && role.getId() != null) {
					rolesById.put(role.getId(), role);
				}
			}
			for (Role role : rolesById.values()) {
				if (role.getIncludesRoleId() != null) {
					includersById.computeIfAbsent(role.getIncludesRoleId(), k -> new ArrayList<>()).add(role);
				}
			}
			Set<UUID> held = new HashSet<>();
			for (Role role : operator.roles() == null ? List.<Role>of() : operator.roles()) {
				for (Role ancestor : chain(role)) {
					held.add(ancestor.getId());
				}
			}
			this.operatorHeldRoleIds = held;
		}

		List<Role> appRoles() {
			UUID appId = operator.app().getId();
			return rolesById.values().stream()
					.filter(role -> appId.equals(role.getAppId()))
					.toList();
		}

		Set<UUID> operatorHeldRoleIds() {
			return operatorHeldRoleIds;
		}

		Role byId(UUID id) {
			Role role = rolesById.get(id);
			if (role == null && id != null) {
				role = roleMapper.findById(id);
				if (role != null) {
					rolesById.put(id, role);
				}
			}
			return role;
		}

		/** role 自己 + includes_role 链上的祖先（防环）。 */
		List<Role> chain(Role role) {
			List<Role> chain = new ArrayList<>();
			Set<UUID> visited = new HashSet<>();
			Role current = role;
			while (current != null && current.getId() != null && visited.add(current.getId())) {
				chain.add(current);
				current = current.getIncludesRoleId() == null ? null : byId(current.getIncludesRoleId());
			}
			return chain;
		}

		List<Role> directIncluders(UUID roleId) {
			return includersById.getOrDefault(roleId, List.of());
		}

		/** 直接或间接 includes 了 roleId 的角色（不含自己）。 */
		List<Role> transitiveIncluders(UUID roleId) {
			List<Role> result = new ArrayList<>();
			Set<UUID> visited = new HashSet<>();
			visited.add(roleId);
			Deque<UUID> queue = new ArrayDeque<>();
			queue.add(roleId);
			while (!queue.isEmpty()) {
				for (Role includer : includersById.getOrDefault(queue.poll(), List.of())) {
					if (visited.add(includer.getId())) {
						result.add(includer);
						queue.add(includer.getId());
					}
				}
			}
			return result;
		}

		List<Permission> ownEffective(UUID roleId) {
			return ownEffective.computeIfAbsent(roleId, id -> {
				List<Permission> permissions = permissionMapper.findEffectiveByRoleId(id);
				return permissions == null ? List.of() : permissions;
			});
		}

		/** 角色最终生效的全部权限码（任意 kind，含继承），用于和操作人比较。 */
		Set<String> effectiveCodes(Role role) {
			Set<String> codes = new LinkedHashSet<>();
			for (Role ancestor : chain(role)) {
				for (Permission permission : ownEffective(ancestor.getId())) {
					if (permission != null && StringUtils.hasText(permission.getCode())) {
						codes.add(permission.getCode());
					}
				}
			}
			return codes;
		}
	}
}
