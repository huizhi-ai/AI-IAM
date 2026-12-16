package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.domain.Permission;
import com.iam.domain.PermissionGroup;
import com.iam.dto.AssignApiBindingsRequest;
import com.iam.dto.PermissionCatalogItem;
import com.iam.dto.PermissionCatalogLink;
import com.iam.dto.PermissionCatalogTenant;
import com.iam.dto.PermissionCreateRequest;
import com.iam.dto.PermissionDetailResponse;
import com.iam.dto.PermissionResponse;
import com.iam.dto.PermissionRoleBinding;
import com.iam.dto.PermissionUpdateRequest;
import com.iam.dto.PermissionUserBinding;
import com.iam.mapper.AppMapper;
import com.iam.mapper.FeatureApiBindingMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import com.iam.security.PrivilegedScopes;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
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
public class PermissionAdminService {

	private static final Set<String> KINDS = Set.of("SCOPE", "API", "MENU", "BUTTON");
	private static final Set<String> GATEWAY_AUDIENCES = Set.of("ai", "mcp");
	private static final Set<String> RISK_LEVELS = Set.of("READ", "PROPOSE", "WRITE", "PRIVILEGED");
	/** OAuth 客户端 scope 只接受这两种类型。 */
	private static final Set<String> CLIENT_SCOPE_KINDS = Set.of("SCOPE", "API");
	private static final Set<String> BINDABLE_SOURCE_KINDS = Set.of("MENU", "BUTTON");
	private static final String OP_UPDATE = "permission.update";
	private static final String OP_DELETE = "permission.delete";
	private static final String OP_BINDINGS = "permission.api-bindings";

	private final PermissionMapper permissionMapper;
	private final FeatureApiBindingMapper featureApiBindingMapper;
	private final AppMapper appMapper;
	private final PlatformAdminAuthorization authorization;
	private final AdminAuditService adminAuditService;
	@Autowired(required = false)
	private PrincipalLiveCache principalLiveCache;

	public List<PermissionResponse> list() {
		authorization.requirePlatformAdmin();
		Map<UUID, List<String>> apisBySource = codesByPermission(featureApiBindingMapper.findAllSourceApiCodes());
		return permissionMapper.findAll().stream()
				.map(permission -> toResponse(permission, apisBySource.getOrDefault(permission.getId(), List.of())))
				.collect(Collectors.toList());
	}

	public List<PermissionCatalogTenant> catalog() {
		authorization.requirePlatformAdmin();
		List<Permission> permissions = permissionMapper.findAll();
		Map<UUID, List<PermissionCatalogLink>> tenantsByPermission = groupLinks(permissionMapper.findCatalogTenants());
		Map<UUID, List<String>> groupsByPermission = codesByPermission(permissionMapper.findCatalogGroups());
		Map<String, List<String>> rolesByPermissionTenant = codesByPermissionTenant(permissionMapper.findCatalogRoles());
		Map<String, List<String>> usersByPermissionTenant = codesByPermissionTenant(permissionMapper.findCatalogUsers());

		Map<UUID, PermissionCatalogTenant> byTenant = new LinkedHashMap<>();
		PermissionCatalogTenant unassigned = new PermissionCatalogTenant();
		unassigned.setTenantName("未归属租户");
		unassigned.setTenantCode("-");

		for (Permission permission : permissions) {
			List<PermissionCatalogLink> tenants = tenantsByPermission.getOrDefault(permission.getId(), List.of());
			if (tenants.isEmpty()) {
				unassigned.getPermissions().add(toCatalogItem(permission,
						groupsByPermission.getOrDefault(permission.getId(), List.of()),
						List.of(),
						List.of()));
				continue;
			}
			for (PermissionCatalogLink tenant : tenants) {
				PermissionCatalogTenant group = byTenant.computeIfAbsent(tenant.getTenantId(), id -> {
					PermissionCatalogTenant item = new PermissionCatalogTenant();
					item.setTenantId(tenant.getTenantId());
					item.setTenantCode(tenant.getTenantCode());
					item.setTenantName(tenant.getTenantName());
					return item;
				});
				String key = permission.getId() + ":" + tenant.getTenantId();
				group.getPermissions().add(toCatalogItem(permission,
						groupsByPermission.getOrDefault(permission.getId(), List.of()),
						rolesByPermissionTenant.getOrDefault(key, List.of()),
						usersByPermissionTenant.getOrDefault(key, List.of())));
			}
		}

		List<PermissionCatalogTenant> result = new ArrayList<>(byTenant.values());
		if (!unassigned.getPermissions().isEmpty()) {
			result.add(unassigned);
		}
		return result;
	}

	public PermissionDetailResponse get(UUID id) {
		authorization.requirePlatformAdmin();
		Permission permission = permissionMapper.findById(id);
		if (permission == null) {
			throw BusinessException.notFound("Permission not found");
		}
		PermissionDetailResponse response = new PermissionDetailResponse();
		response.setId(permission.getId());
		response.setCode(permission.getCode());
		response.setName(permission.getName());
		response.setKind(permission.getKind());
		response.setAppCode(permission.getAppCode());
		response.setDescription(permission.getDescription());
		response.setGatewayAudience(permission.getGatewayAudience());
		response.setAutoGrantOnAppAccess(Boolean.TRUE.equals(permission.getAutoGrantOnAppAccess()));
		response.setPrivilegedMachineOnly(Boolean.TRUE.equals(permission.getPrivilegedMachineOnly()));
		response.setRiskLevel(permission.getRiskLevel());
		response.setGroups(permissionMapper.findGroupsByPermissionId(id).stream().map(this::toGroupRef).toList());
		response.setRoles(permissionMapper.findBoundRolesByPermissionId(id).stream().map(this::toRoleRef).toList());
		response.setUsers(permissionMapper.findUsersByPermissionId(id).stream().map(this::toUserRef).toList());
		return response;
	}

	@Transactional
	public PermissionResponse create(PermissionCreateRequest request) {
		authorization.requirePlatformAdmin();
		if (!KINDS.contains(request.getKind())) {
			throw BusinessException.badRequest("kind must be SCOPE, API, MENU, or BUTTON");
		}
		if (permissionMapper.findByCode(request.getCode().trim()) != null) {
			throw BusinessException.badRequest("Permission code already exists");
		}
		String appCode = normalizeAppCode(request.getAppCode());
		Permission permission = new Permission();
		permission.setId(UUID.randomUUID());
		permission.setCode(request.getCode().trim());
		permission.setName(request.getName().trim());
		permission.setKind(request.getKind());
		permission.setAppCode(appCode);
		permission.setDescription(request.getDescription());
		applyScopeMetadata(
				permission,
				request.getGatewayAudience(),
				request.getAutoGrantOnAppAccess(),
				request.getPrivilegedMachineOnly(),
				request.getRiskLevel(),
				true);
		permissionMapper.insert(permission);
		invalidateScopeCache();
		Permission created = permissionMapper.findById(permission.getId());
		adminAuditService.record("permissions", permission.getId(), AdminAuditService.CREATE, null,
				permissionSnapshot(created));
		return toResponse(created, List.of());
	}

	/**
	 * 编辑权限码的展示信息（name / kind / description / appCode），字段为 null 表示不改。
	 * <p>code 不可修改：应用、网关和已签发的令牌都按 code 判断权限，改 code 等于让所有引用方静默失效。
	 * kind 可改，但已作为 OAuth 客户端 scope 使用的权限码只能是 SCOPE / API。
	 */
	@Transactional
	public PermissionResponse update(UUID id, PermissionUpdateRequest request) {
		authorization.requirePlatformAdmin();
		Permission permission = permissionMapper.findById(id);
		if (permission == null) {
			throw BusinessException.notFound("Permission not found");
		}
		String target = target(permission);
		Map<String, Object> before = permissionSnapshot(permission);
		if (request.getCode() != null && !request.getCode().trim().equals(permission.getCode())) {
			throw AdminRefusals.refuse(ErrorCodes.BAD_REQUEST, OP_UPDATE, "code-immutable", null, target,
					label(permission) + " 的 code 创建后不可修改（应用和已签发的令牌按 code 判断权限）；"
							+ "如需更换，请新建权限码，再把角色 / 权限组改绑过去");
		}
		if (request.getName() != null) {
			if (!StringUtils.hasText(request.getName())) {
				throw AdminRefusals.refuse(ErrorCodes.BAD_REQUEST, OP_UPDATE, "validate-name", null, target,
						"权限名称不能为空");
			}
			permission.setName(request.getName().trim());
		}
		if (request.getKind() != null) {
			String kind = request.getKind().trim();
			if (!KINDS.contains(kind)) {
				throw AdminRefusals.refuse(ErrorCodes.BAD_REQUEST, OP_UPDATE, "validate-kind", null, target,
						"权限类型只能是 SCOPE、API、MENU 或 BUTTON");
			}
			if (!kind.equals(permission.getKind())) {
				refuseKindChangeIfBound(permission, kind, target);
				if (!CLIENT_SCOPE_KINDS.contains(kind)) {
					List<String> clients = permissionMapper.findClientIdsByPermissionId(id);
					if (!clients.isEmpty()) {
						throw AdminRefusals.refuse(ErrorCodes.RESOURCE_IN_USE, OP_UPDATE, "kind-client-check", null, target,
								label(permission) + " 正被 " + clients.size() + " 个 OAuth 客户端作为 scope 使用（"
										+ AdminRefusals.sample(head(clients), clients.size())
										+ "），类型只能是 SCOPE 或 API；请先从这些客户端移除后再改类型");
					}
				}
			}
			permission.setKind(kind);
		}
		if (request.getAppCode() != null) {
			String nextAppCode = normalizeAppCode(request.getAppCode());
			refuseAppCodeChangeIfBound(permission, nextAppCode, target);
			permission.setAppCode(nextAppCode);
		}
		if (request.getDescription() != null) {
			permission.setDescription(StringUtils.hasText(request.getDescription())
					? request.getDescription().trim() : null);
		}
		applyScopeMetadata(
				permission,
				request.getGatewayAudience(),
				request.getAutoGrantOnAppAccess(),
				request.getPrivilegedMachineOnly(),
				request.getRiskLevel(),
				false);
		permissionMapper.update(permission);
		invalidateScopeCache();
		Permission updated = permissionMapper.findById(id);
		List<String> apis = featureApiBindingMapper.findApisBySourceId(id).stream()
				.map(Permission::getCode)
				.sorted()
				.toList();
		adminAuditService.record("permissions", id, AdminAuditService.UPDATE, before, permissionSnapshot(updated));
		return toResponse(updated, apis);
	}

	/**
	 * 删除权限码。只要还被引用就拒绝，并在原因里列出引用方（数量 + 前几个名字）：
	 * 直接绑定的角色、包含它的权限组、scope 含它的 OAuth 客户端和未吊销的 Agent API Key。
	 * 角色经权限组间接拿到的权限，由「权限组包含」一项覆盖。
	 */
	@Transactional
	public void delete(UUID id) {
		authorization.requirePlatformAdmin();
		Permission permission = permissionMapper.findByIdForUpdate(id);
		if (permission == null) {
			throw BusinessException.notFound("Permission not found");
		}
		List<String> references = new ArrayList<>();
		addReference(references, "个角色直接绑定", permissionMapper.findDirectRolesByPermissionId(id).stream()
				.map(PermissionAdminService::roleLabel).toList());
		addReference(references, "个权限组包含", permissionMapper.findGroupsByPermissionId(id).stream()
				.map(g -> "「" + g.getName() + "」(" + g.getCode() + ")").toList());
		addReference(references, "个 OAuth 客户端的 scope 包含", permissionMapper.findClientIdsByPermissionId(id));
		addReference(references, "个未吊销的 Agent API Key 的 scope 包含",
				permissionMapper.findActiveAgentKeyLabelsByScope(permission.getCode()));
		// API 被菜单/按钮绑定时不能静默 CASCADE 拆掉，否则用户会悄悄少权限
		addReference(references, "个菜单/按钮绑定了该接口", featureApiBindingMapper.findSourcesByApiId(id).stream()
				.map(p -> "「" + p.getName() + "」(" + p.getCode() + ")").toList());
		if (!references.isEmpty()) {
			throw AdminRefusals.refuse(ErrorCodes.RESOURCE_IN_USE, OP_DELETE, "reference-check", null,
					target(permission), label(permission) + " 仍被引用，不能删除：" + String.join("；", references)
							+ "。请先解除这些引用后再删除");
		}
		permissionMapper.deleteById(id);
		invalidateScopeCache();
		adminAuditService.record("permissions", id, AdminAuditService.DELETE, permissionSnapshot(permission), null);
	}

	private void applyScopeMetadata(
			Permission permission,
			String gatewayAudience,
			Boolean autoGrantOnAppAccess,
			Boolean privilegedMachineOnly,
			String riskLevel,
			boolean creating) {
		if (!"SCOPE".equalsIgnoreCase(permission.getKind())) {
			permission.setGatewayAudience(null);
			permission.setAutoGrantOnAppAccess(false);
			permission.setPrivilegedMachineOnly(false);
			permission.setRiskLevel(null);
			return;
		}
		if (gatewayAudience != null) {
			permission.setGatewayAudience(normalizeGatewayAudience(gatewayAudience));
		}
		else if (creating) {
			permission.setGatewayAudience(null);
		}
		if (autoGrantOnAppAccess != null) {
			permission.setAutoGrantOnAppAccess(autoGrantOnAppAccess);
		}
		else if (creating && permission.getAutoGrantOnAppAccess() == null) {
			permission.setAutoGrantOnAppAccess(false);
		}
		if (privilegedMachineOnly != null) {
			permission.setPrivilegedMachineOnly(privilegedMachineOnly);
		}
		else if (creating && permission.getPrivilegedMachineOnly() == null) {
			permission.setPrivilegedMachineOnly(false);
		}
		if (riskLevel != null) {
			permission.setRiskLevel(normalizeRiskLevel(riskLevel));
		}
		else if (creating) {
			permission.setRiskLevel(null);
		}
		if (Boolean.TRUE.equals(permission.getPrivilegedMachineOnly())
				&& Boolean.TRUE.equals(permission.getAutoGrantOnAppAccess())) {
			throw BusinessException.badRequest("仅限机器凭证的特权 SCOPE 不能开启开通应用自动授予");
		}
	}

	private static String normalizeGatewayAudience(String raw) {
		if (!StringUtils.hasText(raw)) {
			return null;
		}
		String aud = raw.trim().toLowerCase(Locale.ROOT);
		if (!GATEWAY_AUDIENCES.contains(aud)) {
			throw BusinessException.badRequest("gatewayAudience must be ai or mcp");
		}
		return aud;
	}

	private static String normalizeRiskLevel(String raw) {
		if (!StringUtils.hasText(raw)) {
			return null;
		}
		String risk = raw.trim().toUpperCase(Locale.ROOT);
		if (!RISK_LEVELS.contains(risk)) {
			throw BusinessException.badRequest("riskLevel must be READ, PROPOSE, WRITE, or PRIVILEGED");
		}
		return risk;
	}

	private void invalidateScopeCache() {
		if (principalLiveCache != null) {
			principalLiveCache.invalidateGatewayScopes();
		}
	}

	/** 非空 appCode 必须已有对应业务应用登记（全平台唯一 code）；空表示平台/全局权限。 */
	private String normalizeAppCode(String raw) {
		if (!StringUtils.hasText(raw)) {
			return null;
		}
		String code = raw.trim();
		if (!appMapper.existsByCode(code)) {
			throw AdminRefusals.refuse(ErrorCodes.BAD_REQUEST, OP_UPDATE, "app-code-missing", null,
					"permission-app:" + code, "所属应用不存在，请先在「业务产品」注册: " + code);
		}
		return code;
	}

	private void refuseKindChangeIfBound(Permission permission, String nextKind, String target) {
		String current = permission.getKind() == null ? "" : permission.getKind().trim().toUpperCase(Locale.ROOT);
		if (BINDABLE_SOURCE_KINDS.contains(current) && !BINDABLE_SOURCE_KINDS.contains(nextKind)) {
			List<Permission> apis = featureApiBindingMapper.findApisBySourceId(permission.getId());
			if (!apis.isEmpty()) {
				List<String> names = apis.stream().map(p -> p.getCode()).toList();
				throw AdminRefusals.refuse(ErrorCodes.RESOURCE_IN_USE, OP_UPDATE, "kind-binding-source", null, target,
						label(permission) + " 仍绑定 " + apis.size() + " 个接口（"
								+ AdminRefusals.sample(head(names), names.size())
								+ "），请先清空绑定后再改类型");
			}
		}
		if ("API".equals(current) && !"API".equalsIgnoreCase(nextKind)) {
			List<Permission> sources = featureApiBindingMapper.findSourcesByApiId(permission.getId());
			if (!sources.isEmpty()) {
				List<String> names = sources.stream().map(p -> p.getCode()).toList();
				throw AdminRefusals.refuse(ErrorCodes.RESOURCE_IN_USE, OP_UPDATE, "kind-binding-api", null, target,
						label(permission) + " 仍被 " + sources.size() + " 个菜单/按钮绑定（"
								+ AdminRefusals.sample(head(names), names.size())
								+ "），请先解除绑定后再改类型");
			}
		}
	}

	private void refuseAppCodeChangeIfBound(Permission permission, String nextAppCode, String target) {
		String current = permission.getAppCode();
		if ((current == null && nextAppCode == null) || (current != null && current.equals(nextAppCode))) {
			return;
		}
		List<Permission> apis = featureApiBindingMapper.findApisBySourceId(permission.getId());
		for (Permission api : apis) {
			if (StringUtils.hasText(api.getAppCode())
					&& (nextAppCode == null || !api.getAppCode().equals(nextAppCode))) {
				throw AdminRefusals.refuse(ErrorCodes.RESOURCE_IN_USE, OP_UPDATE, "app-code-binding", null, target,
						label(permission) + " 已绑定接口「" + api.getCode() + "」(app=" + api.getAppCode()
								+ ")，改归属会导致跨应用绑定；请先调整绑定");
			}
		}
		List<Permission> sources = featureApiBindingMapper.findSourcesByApiId(permission.getId());
		for (Permission source : sources) {
			if (StringUtils.hasText(nextAppCode)
					&& (source.getAppCode() == null || !nextAppCode.equals(source.getAppCode()))) {
				throw AdminRefusals.refuse(ErrorCodes.RESOURCE_IN_USE, OP_UPDATE, "app-code-binding", null, target,
						label(permission) + " 已被「" + source.getCode() + "」绑定，改归属会导致跨应用绑定；请先解除绑定");
			}
		}
	}

	public List<PermissionResponse> listApiBindings(UUID sourcePermissionId) {
		authorization.requirePlatformAdmin();
		Permission source = requireBindableSource(sourcePermissionId);
		return featureApiBindingMapper.findApisBySourceId(source.getId()).stream()
				.map(api -> toResponse(api, List.of()))
				.toList();
	}

	@Transactional
	public PermissionResponse replaceApiBindings(UUID sourcePermissionId, AssignApiBindingsRequest request) {
		authorization.requirePlatformAdmin();
		Permission source = requireBindableSource(sourcePermissionId);
		String target = target(source);
		List<String> before = featureApiBindingMapper.findApisBySourceId(source.getId()).stream()
				.map(Permission::getCode)
				.sorted()
				.toList();
		LinkedHashSet<String> codes = new LinkedHashSet<>();
		if (request != null && request.getApiPermissionCodes() != null) {
			for (String raw : request.getApiPermissionCodes()) {
				if (StringUtils.hasText(raw)) {
					codes.add(raw.trim());
				}
			}
		}
		featureApiBindingMapper.deleteBySourceId(source.getId());
		List<String> after = new ArrayList<>();
		for (String code : codes) {
			Permission api = permissionMapper.findByCode(code);
			if (api == null) {
				throw AdminRefusals.refuse(ErrorCodes.NOT_FOUND, OP_BINDINGS, "api-missing", null, target,
						"Permission not found: " + code);
			}
			if (!"API".equalsIgnoreCase(api.getKind())) {
				throw AdminRefusals.refuse(ErrorCodes.BAD_REQUEST, OP_BINDINGS, "api-kind", null, target,
						"只能绑定 kind=API 的权限码: " + code);
			}
			if (PrivilegedScopes.isPrivileged(code)) {
				throw AdminRefusals.refuse(ErrorCodes.BAD_REQUEST, OP_BINDINGS, "api-privileged", null, target,
						"特权 SCOPE/API 不能绑定到菜单或按钮: " + code);
			}
			if (api.getId().equals(source.getId())) {
				throw AdminRefusals.refuse(ErrorCodes.BAD_REQUEST, OP_BINDINGS, "self-bind", null, target,
						"不能绑定自身");
			}
			// 绑定的 API 必须是全局（app_code 空）或与源菜单/按钮同属一个应用
			if (StringUtils.hasText(api.getAppCode())
					&& !api.getAppCode().equals(source.getAppCode())) {
				throw AdminRefusals.refuse(ErrorCodes.BAD_REQUEST, OP_BINDINGS, "app-mismatch", null, target,
						"只能绑定同应用或全局 API：源 app=" + source.getAppCode()
								+ "，接口 " + code + " app=" + api.getAppCode());
			}
			featureApiBindingMapper.insert(source.getId(), api.getId());
			after.add(code);
		}
		after = after.stream().sorted().toList();
		// 已签发 JWT 的 scope 是登录时快照；绑定变更后需用户重新登录/刷新才会带上新接口。
		adminAuditService.record("feature_api_bindings", source.getId(), AdminAuditService.UPDATE,
				AdminAuditService.snapshot("sourceCode", source.getCode(), "apiPermissionCodes", before),
				AdminAuditService.snapshot("sourceCode", source.getCode(), "apiPermissionCodes", after));
		return toResponse(source, after);
	}

	private Permission requireBindableSource(UUID id) {
		Permission permission = permissionMapper.findById(id);
		if (permission == null) {
			throw BusinessException.notFound("Permission not found");
		}
		String kind = permission.getKind() == null ? "" : permission.getKind().trim().toUpperCase(Locale.ROOT);
		if (!BINDABLE_SOURCE_KINDS.contains(kind)) {
			throw AdminRefusals.refuse(ErrorCodes.BAD_REQUEST, OP_BINDINGS, "source-kind", null, target(permission),
					"只有 MENU/BUTTON 可以绑定接口权限");
		}
		return permission;
	}

	/** 例如「2 个角色直接绑定（「普通成员」(demo/desk:member)、…）」；没有引用时不加。 */
	private static void addReference(List<String> references, String what, List<String> names) {
		if (names.isEmpty()) {
			return;
		}
		references.add(names.size() + " " + what + "（" + AdminRefusals.sample(head(names), names.size()) + "）");
	}

	private static List<String> head(List<String> names) {
		return names.size() <= AdminRefusals.SAMPLE_LIMIT ? names : names.subList(0, AdminRefusals.SAMPLE_LIMIT);
	}

	/** 例如 {@code 「普通成员」(demo/desk:member)}。 */
	private static String roleLabel(PermissionRoleBinding role) {
		String app = StringUtils.hasText(role.getAppCode()) ? role.getAppCode() + ":" : "";
		return "「" + role.getName() + "」(" + role.getTenantCode() + "/" + app + role.getCode() + ")";
	}

	private static String label(Permission permission) {
		return "权限码「" + permission.getName() + "」(" + permission.getCode() + ")";
	}

	private static String target(Permission permission) {
		return "permission:" + permission.getId() + " " + permission.getCode();
	}

	private static Map<String, Object> permissionSnapshot(Permission permission) {
		if ("SCOPE".equalsIgnoreCase(permission.getKind())) {
			return AdminAuditService.snapshot(
					"id", permission.getId(),
					"code", permission.getCode(),
					"name", permission.getName(),
					"kind", permission.getKind(),
					"appCode", permission.getAppCode(),
					"description", permission.getDescription(),
					"gatewayAudience", permission.getGatewayAudience(),
					"autoGrantOnAppAccess", Boolean.TRUE.equals(permission.getAutoGrantOnAppAccess()),
					"privilegedMachineOnly", Boolean.TRUE.equals(permission.getPrivilegedMachineOnly()),
					"riskLevel", permission.getRiskLevel());
		}
		return AdminAuditService.snapshot(
				"id", permission.getId(),
				"code", permission.getCode(),
				"name", permission.getName(),
				"kind", permission.getKind(),
				"appCode", permission.getAppCode(),
				"description", permission.getDescription());
	}

	private PermissionCatalogItem toCatalogItem(Permission permission, List<String> groups,
			List<String> roles, List<String> users) {
		PermissionCatalogItem item = new PermissionCatalogItem();
		item.setId(permission.getId());
		item.setCode(permission.getCode());
		item.setName(permission.getName());
		item.setKind(permission.getKind());
		item.setAppCode(permission.getAppCode());
		item.setDescription(permission.getDescription());
		item.setGroupCodes(sortedDistinct(groups));
		item.setRoleCodes(sortedDistinct(roles));
		item.setUserNames(sortedDistinct(users));
		return item;
	}

	private PermissionDetailResponse.GroupRef toGroupRef(PermissionGroup group) {
		PermissionDetailResponse.GroupRef ref = new PermissionDetailResponse.GroupRef();
		ref.setId(group.getId());
		ref.setCode(group.getCode());
		ref.setName(group.getName());
		return ref;
	}

	private PermissionDetailResponse.RoleRef toRoleRef(PermissionRoleBinding binding) {
		PermissionDetailResponse.RoleRef ref = new PermissionDetailResponse.RoleRef();
		ref.setId(binding.getId());
		ref.setTenantId(binding.getTenantId());
		ref.setTenantCode(binding.getTenantCode());
		ref.setTenantName(binding.getTenantName());
		ref.setAppCode(binding.getAppCode());
		ref.setCode(binding.getCode());
		ref.setName(binding.getName());
		ref.setSource(binding.getSource());
		return ref;
	}

	private PermissionDetailResponse.UserRef toUserRef(PermissionUserBinding binding) {
		PermissionDetailResponse.UserRef ref = new PermissionDetailResponse.UserRef();
		ref.setId(binding.getId());
		ref.setUsername(binding.getUsername());
		ref.setDisplayName(binding.getDisplayName());
		ref.setEmail(binding.getEmail());
		ref.setTenantId(binding.getTenantId());
		ref.setTenantCode(binding.getTenantCode());
		ref.setViaRoleCodes(splitCsv(binding.getViaRoleCodes()));
		ref.setDirectGrant(binding.isDirectGrant());
		return ref;
	}

	private Map<UUID, List<PermissionCatalogLink>> groupLinks(List<PermissionCatalogLink> links) {
		Map<UUID, List<PermissionCatalogLink>> map = new LinkedHashMap<>();
		for (PermissionCatalogLink link : links) {
			map.computeIfAbsent(link.getPermissionId(), id -> new ArrayList<>()).add(link);
		}
		return map;
	}

	private Map<UUID, List<String>> codesByPermission(List<PermissionCatalogLink> links) {
		Map<UUID, List<String>> map = new LinkedHashMap<>();
		for (PermissionCatalogLink link : links) {
			if (!StringUtils.hasText(link.getCode())) {
				continue;
			}
			map.computeIfAbsent(link.getPermissionId(), id -> new ArrayList<>()).add(link.getCode());
		}
		return map;
	}

	private Map<String, List<String>> codesByPermissionTenant(List<PermissionCatalogLink> links) {
		Map<String, List<String>> map = new LinkedHashMap<>();
		for (PermissionCatalogLink link : links) {
			if (link.getPermissionId() == null || link.getTenantId() == null || !StringUtils.hasText(link.getCode())) {
				continue;
			}
			String key = link.getPermissionId() + ":" + link.getTenantId();
			map.computeIfAbsent(key, id -> new ArrayList<>()).add(link.getCode());
		}
		return map;
	}

	private static List<String> sortedDistinct(List<String> values) {
		return values.stream().filter(StringUtils::hasText).distinct().sorted().toList();
	}

	private static List<String> splitCsv(String value) {
		if (!StringUtils.hasText(value)) {
			return List.of();
		}
		return Arrays.stream(value.split(",")).map(String::trim).filter(StringUtils::hasText).toList();
	}

	private PermissionResponse toResponse(Permission permission, List<String> apiBindingCodes) {
		PermissionResponse response = new PermissionResponse();
		response.setId(permission.getId());
		response.setCode(permission.getCode());
		response.setName(permission.getName());
		response.setKind(permission.getKind());
		response.setAppCode(permission.getAppCode());
		response.setDescription(permission.getDescription());
		response.setGatewayAudience(permission.getGatewayAudience());
		response.setAutoGrantOnAppAccess(Boolean.TRUE.equals(permission.getAutoGrantOnAppAccess()));
		response.setPrivilegedMachineOnly(Boolean.TRUE.equals(permission.getPrivilegedMachineOnly()));
		response.setRiskLevel(permission.getRiskLevel());
		response.setApiBindingCodes(apiBindingCodes == null ? List.of() : List.copyOf(apiBindingCodes));
		response.setCreatedAt(permission.getCreatedAt());
		response.setUpdatedAt(permission.getUpdatedAt());
		return response;
	}
}
