package com.iam.service;

import com.iam.common.AmbiguousEmailException;
import com.iam.common.BusinessException;
import com.iam.common.EmailNormalizer;
import com.iam.domain.App;
import com.iam.domain.Credential;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.Role;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserRole;
import com.iam.domain.UserTypes;
import com.iam.dto.AssignAppRequest;
import com.iam.dto.AssignRoleRequest;
import com.iam.dto.AssignedAppResponse;
import com.iam.dto.PageResponse;
import com.iam.dto.UserCreateRequest;
import com.iam.dto.UserOrgUnitResponse;
import com.iam.dto.UserResponse;
import com.iam.dto.UserRoleBindingResponse;
import com.iam.dto.UserUpdateRequest;
import com.iam.mapper.CredentialMapper;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserAdminService {

	private final UserMapper userMapper;
	private final RoleMapper roleMapper;
	private final UserRoleMapper userRoleMapper;
	private final UserAppAssignmentMapper userAppAssignmentMapper;
	private final CredentialMapper credentialMapper;
	private final AppAdminService appAdminService;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final TenantService tenantService;
	private final PlatformAdminAuthorization authorization;
	private final AuditService auditService;
	private final PrincipalLiveCache principalLiveCache;
	private final PasswordEncoder passwordEncoder;
	private final AdminAuditService adminAuditService;
	private final OrgUnitMemberService orgUnitMemberService;
	private final FederatedIdentityMapper federatedIdentityMapper;
	private final PrivilegedAccountGuard privilegedAccountGuard;
	private final AppDefaultRoles appDefaultRoles;

	public List<UserResponse> list(UUID tenantId) {
		if (tenantId != null) {
			authorization.requireTenantAccess(tenantId);
		}
		else {
			authorization.requirePlatformAdmin();
		}
		List<UserResponse> items = userMapper.findAll(tenantId).stream()
				.map(u -> AuthService.toUserResponse(u,
						tenantId == null ? loadRoleCodes(u.getId()) : loadRoleCodes(u.getId(), tenantId)))
				.map(resp -> enrich(resp, resp.getId()))
				.map(resp -> {
					resp.setTenantCount(tenantMembershipMapper.countByUserId(resp.getId()));
					return resp;
				})
				.collect(Collectors.toList());
		attachLinkedProviders(items);
		return items;
	}

	/** 分页 + 关键字搜索（邮箱/用户名/姓名/手机）。 */
	public PageResponse<UserResponse> listPage(UUID tenantId, String keyword, int page, int size) {
		return listPage(tenantId, keyword, null, false, page, size);
	}

	/**
	 * 分页 + 关键字 + 部门筛选。orgUnitId 需配合 tenantId；includeSubOrgUnits 为 true 时含下级部门成员。
	 * 每个用户带 orgUnits（本租户内所属部门；不给 tenantId 时为所有租户）。
	 */
	public PageResponse<UserResponse> listPage(UUID tenantId, String keyword, UUID orgUnitId,
			boolean includeSubOrgUnits, int page, int size) {
		if (tenantId != null) {
			authorization.requireTenantAccess(tenantId);
		}
		else {
			authorization.requirePlatformAdmin();
		}
		OrgUnitMemberService.UserOrgFilter filter = orgUnitMemberService.resolveFilter(tenantId, orgUnitId, includeSubOrgUnits);
		int safePage = Math.max(page, 1);
		int safeSize = size <= 0 ? 20 : Math.min(size, 200);
		String kw = (keyword == null || keyword.isBlank()) ? null : keyword.trim();
		int offset = (safePage - 1) * safeSize;
		List<User> users = userMapper.searchFiltered(tenantId, kw, filter.orgUnitId(), filter.descendantPathPattern(),
				offset, safeSize);
		long total = userMapper.countFiltered(tenantId, kw, filter.orgUnitId(), filter.descendantPathPattern());
		Map<UUID, List<UserOrgUnitResponse>> orgUnits = orgUnitMemberService.orgUnitsByUser(tenantId,
				users.stream().map(User::getId).toList());
		List<UserResponse> items = users.stream()
				.map(u -> AuthService.toUserResponse(u,
						tenantId == null ? loadRoleCodes(u.getId()) : loadRoleCodes(u.getId(), tenantId)))
				.map(resp -> enrich(resp, resp.getId()))
				.map(resp -> {
					resp.setTenantCount(tenantMembershipMapper.countByUserId(resp.getId()));
					resp.setOrgUnits(orgUnits.getOrDefault(resp.getId(), List.of()));
					return resp;
				})
				.collect(Collectors.toList());
		attachLinkedProviders(items);
		return PageResponse.of(items, total, safePage, safeSize);
	}

	public UserResponse get(UUID id) {
		User user = requireUser(id);
		requireWriteAccess(id);
		UserResponse response = enrich(AuthService.toUserResponse(user, loadRoleCodes(id)), id);
		response.setOrgUnits(orgUnitMemberService.orgUnitsByUser(null, List.of(id)).getOrDefault(id, List.of()));
		attachLinkedProviders(List.of(response));
		return response;
	}

	/**
	 * Internal gateway lookup for an already authenticated principal.
	 * The internal API key authenticates the caller; tenant and app checks keep
	 * stale or forged identity headers from resolving to an unrelated account.
	 */
	public UserResponse getInternal(UUID id, UUID tenantId, String appCode) {
		User user = requireUser(id);
		if (!"ACTIVE".equals(user.getStatus())) {
			throw BusinessException.forbidden("User is disabled");
		}
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, id);
		if (membership == null || !"ACTIVE".equals(membership.getStatus())) {
			throw BusinessException.forbidden("User has no active tenant membership");
		}
		App app = appAdminService.requireEnabledAppByCode(tenantId, appCode);
		UserAppAssignment assignment = userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(
				tenantId, id, app.getId());
		if (assignment == null) {
			throw BusinessException.forbidden("User has no access to app: " + appCode);
		}
		List<String> roles = roleMapper.findByTenantIdAndUserIdForApp(tenantId, id, app.getId()).stream()
				.map(Role::getCode)
				.distinct()
				.toList();
		return AuthService.toUserResponse(user, tenantId, app.getCode(), roles, List.of());
	}

	@Transactional
	public UserResponse create(UserCreateRequest request) {
		UUID tenantId = request.getTenantId();
		if (tenantId != null) {
			authorization.requireTenantAccess(tenantId);
			tenantService.requireTenant(tenantId);
		}
		else {
			authorization.requirePlatformAdmin();
		}
		String email = EmailNormalizer.normalize(request.getEmail());
		List<User> sameEmail = userMapper.findAllByEmailIgnoreCase(email);
		if (sameEmail != null && !sameEmail.isEmpty()) {
			log.warn("Admin create user rejected: email {} (input {}) is already used case-insensitively by {} IAM "
					+ "user(s): {}; requested username={}, displayName={}, tenantId={}",
					email, request.getEmail(), sameEmail.size(), AmbiguousEmailException.describeUsers(sameEmail),
					request.getUsername(), request.getDisplayName(), tenantId);
			throw BusinessException.badRequest("Email already exists");
		}
		// IAM 原生账号默认使用邮箱作为用户名，也允许管理员显式指定其他用户名。
		String username = StringUtils.hasText(request.getUsername()) ? request.getUsername().trim() : email;
		if (userMapper.findByUsername(username) != null) {
			throw BusinessException.badRequest("Username already exists");
		}
		if (StringUtils.hasText(request.getInitialPassword())) {
			String passwordError = UserPasswordPolicy.validateIfPresent(request.getInitialPassword());
			if (passwordError != null) {
				throw BusinessException.badRequest(passwordError);
			}
		}
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setEmail(email);
		user.setDisplayName(request.getDisplayName().trim());
		user.setUsername(username);
		user.setPhone(request.getPhone());
		user.setStatus("ACTIVE");
		userMapper.insert(user);

		if (tenantId != null) {
			insertTenantMembership(user.getId(), tenantId, true);
			if (request.getRoleCodes() != null) {
				for (String roleCode : request.getRoleCodes()) {
					assignRoleInternal(user.getId(), tenantId, roleCode, null);
				}
			}
		}
		if (StringUtils.hasText(request.getInitialPassword())) {
			upsertPassword(user.getId(), request.getInitialPassword());
		}
		User created = userMapper.findById(user.getId());
		adminAuditService.record("users", created.getId(), AdminAuditService.CREATE, null,
				userSnapshot(created, tenantId, StringUtils.hasText(request.getInitialPassword())));
		return enrich(AuthService.toUserResponse(created, loadRoleCodes(created.getId())), created.getId());
	}

	@Transactional
	public UserResponse update(UUID id, UserUpdateRequest request) {
		User user = requireUser(id);
		requireWriteAccess(id);
		privilegedAccountGuard.checkProfileUpdate(user, isUsernameChange(user, request.getUsername()));
		Map<String, Object> before = userSnapshot(user, null, null);
		// 规范化后与库里的值忽略大小写相同（含仅首尾空白/大小写不同）视为未修改，不触发平台管理员校验，库里的值保持不动
		if (StringUtils.hasText(request.getEmail())
				&& !EmailNormalizer.normalize(request.getEmail()).equalsIgnoreCase(user.getEmail())) {
			authorization.requirePlatformAdmin();
			String email = EmailNormalizer.normalize(request.getEmail());
			List<User> others = userMapper.findAllByEmailIgnoreCase(email).stream()
					.filter(other -> !other.getId().equals(id))
					.toList();
			if (!others.isEmpty()) {
				log.warn("Admin update user rejected: cannot change email of IAM user (userId={}, username={}, "
						+ "displayName={}, email={}) to {} (input {}) because it is already used case-insensitively by "
						+ "{} other IAM user(s): {}",
						id, user.getUsername(), user.getDisplayName(), user.getEmail(), email, request.getEmail(),
						others.size(), AmbiguousEmailException.describeUsers(others));
				throw BusinessException.badRequest("Email already exists");
			}
			user.setEmail(email);
		}
		if (request.getUsername() != null) {
			authorization.requirePlatformAdmin();
			String username = StringUtils.hasText(request.getUsername()) ? request.getUsername().trim() : null;
			if (username != null) {
				User byUsername = userMapper.findByUsername(username);
				if (byUsername != null && !byUsername.getId().equals(id)) {
					throw BusinessException.badRequest("Username already exists");
				}
			}
			user.setUsername(username);
		}
		if (StringUtils.hasText(request.getDisplayName())) {
			user.setDisplayName(request.getDisplayName().trim());
		}
		if (request.getPhone() != null) {
			user.setPhone(request.getPhone());
		}
		userMapper.update(user);
		User updated = userMapper.findById(id);
		adminAuditService.record("users", id, AdminAuditService.UPDATE, before, userSnapshot(updated, null, null));
		return enrich(AuthService.toUserResponse(updated, loadRoleCodes(id)), id);
	}

	@Transactional
	public UserResponse updateStatus(UUID id, String status) {
		requireWriteAccess(id);
		TenantService.requireValidStatus(status);
		User user = requireUser(id);
		privilegedAccountGuard.checkStatusChange(user, status);
		Map<String, Object> before = userSnapshot(user, null, null);
		userMapper.updateStatus(id, status);
		principalLiveCache.invalidateUser(id);
		auditService.record(AuditService.USER_STATUS_CHANGED, null, id, true, "{\"status\":\"" + status + "\"}");
		User updated = userMapper.findById(id);
		adminAuditService.record("users", id, AdminAuditService.UPDATE, before, userSnapshot(updated, null, null));
		return enrich(AuthService.toUserResponse(updated, loadRoleCodes(id)), id);
	}

	@Transactional
	public UserResponse assignRole(UUID userId, AssignRoleRequest request) {
		authorization.requireTenantAccess(request.getTenantId());
		requireUser(userId);
		assignRoleInternal(userId, request.getTenantId(), request.getRoleCode(), request.getAppCode());
		return enrich(AuthService.toUserResponse(userMapper.findById(userId), loadRoleCodes(userId)), userId);
	}

	@Transactional
	public UserResponse removeRole(UUID userId, UUID tenantId, String roleCode, String appCode) {
		authorization.requireTenantAccess(tenantId);
		requireUser(userId);
		Role role = resolveRole(tenantId, roleCode, appCode);
		if (role == null) {
			throw BusinessException.notFound("Role not found");
		}
		if ("user".equals(role.getCode()) && role.getAppId() != null) {
			boolean hasOtherAppRoles = roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, role.getAppId())
					.stream()
					.anyMatch(r -> role.getAppId().equals(r.getAppId()) && !r.getId().equals(role.getId()));
			if (hasOtherAppRoles) {
				throw BusinessException.badRequest("Cannot remove base user role while other app roles remain");
			}
		}
		User target = userMapper.findById(userId);
		privilegedAccountGuard.checkRoleRemoval(target, tenantId, role);
		adminAuditService.record("user_roles", userId, AdminAuditService.DELETE,
				AdminAuditService.snapshot(
						"userId", userId,
						"username", displayNameOf(target),
						"tenantId", tenantId,
						"roleId", role.getId(),
						"roleCode", role.getCode(),
						"appId", role.getAppId()),
				null);
		userRoleMapper.delete(tenantId, userId, role.getId());
		return enrich(AuthService.toUserResponse(userMapper.findById(userId), loadRoleCodes(userId)), userId);
	}

	@Transactional
	public UserResponse assignApp(UUID userId, AssignAppRequest request) {
		authorization.requireTenantAccess(request.getTenantId());
		requireUser(userId);
		assignAppInternal(userId, request.getTenantId(), request.getAppCode());
		return enrich(AuthService.toUserResponse(userMapper.findById(userId), loadRoleCodes(userId)), userId);
	}

	@Transactional
	public UserResponse removeApp(UUID userId, UUID tenantId, String appCode) {
		authorization.requireTenantAccess(tenantId);
		requireUser(userId);
		App app = appAdminService.requireAppInTenantByCode(tenantId, appCode);
		User target = userMapper.findById(userId);
		adminAuditService.record("user_app_assignments", userId, AdminAuditService.DELETE,
				AdminAuditService.snapshot(
						"userId", userId,
						"username", displayNameOf(target),
						"tenantId", tenantId,
						"appId", app.getId(),
						"appCode", app.getCode()),
				null);
		userAppAssignmentMapper.delete(tenantId, userId, app.getId());
		principalLiveCache.invalidateProductAccess(tenantId, userId, app.getCode());
		return enrich(AuthService.toUserResponse(userMapper.findById(userId), loadRoleCodes(userId)), userId);
	}

	private void assignRoleInternal(UUID userId, UUID tenantId, String roleCode, String appCode) {
		Role role = resolveRole(tenantId, roleCode, appCode);
		if (role == null) {
			throw BusinessException.notFound("Role not found: " + roleCode);
		}
		authorization.assertCanAssignReservedRole(tenantId, role);
		ensureTenantMembership(userId, tenantId);
		if (userRoleMapper.findByTenantIdAndUserIdAndRoleId(tenantId, userId, role.getId()) == null) {
			UserRole userRole = new UserRole();
			userRole.setTenantId(tenantId);
			userRole.setUserId(userId);
			userRole.setRoleId(role.getId());
			userRoleMapper.insert(userRole);
			User target = userMapper.findById(userId);
			adminAuditService.record("user_roles", userId, AdminAuditService.CREATE, null,
					AdminAuditService.snapshot(
							"userId", userId,
							"username", displayNameOf(target),
							"tenantId", tenantId,
							"roleId", role.getId(),
							"roleCode", role.getCode(),
							"appId", role.getAppId()));
		}
	}

	private void assignAppInternal(UUID userId, UUID tenantId, String appCode) {
		App app = appAdminService.requireAppInTenantByCode(tenantId, appCode);
		ensureTenantMembership(userId, tenantId);
		boolean newlyAssigned = false;
		if (userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, app.getId()) == null) {
			newlyAssigned = true;
			UserAppAssignment assignment = new UserAppAssignment();
			assignment.setTenantId(tenantId);
			assignment.setUserId(userId);
			assignment.setAppId(app.getId());
			userAppAssignmentMapper.insert(assignment);
			principalLiveCache.invalidateProductAccess(tenantId, userId, app.getCode());
			User target = userMapper.findById(userId);
			adminAuditService.record("user_app_assignments", userId, AdminAuditService.CREATE, null,
					AdminAuditService.snapshot(
							"userId", userId,
							"username", displayNameOf(target),
							"tenantId", tenantId,
							"appId", app.getId(),
							"appCode", app.getCode()));
		}
		Role baseUser = roleMapper.findByTenantIdAndAppIdAndCode(tenantId, app.getId(), "user");
		if (baseUser != null) {
			assignRoleInternal(userId, tenantId, "user", app.getCode());
		}
		if (newlyAssigned) {
			grantConfiguredDefaultRoles(userId, tenantId, app);
		}
	}

	/** 第一次开通应用时授予 {@code iam.app-default-roles.<app>} 配置的默认角色；未配置时什么都不做（保持原行为）。 */
	private void grantConfiguredDefaultRoles(UUID userId, UUID tenantId, App app) {
		for (String roleCode : appDefaultRoles.configured(app.getCode())) {
			if (roleMapper.findByTenantIdAndAppIdAndCode(tenantId, app.getId(), roleCode) == null) {
				log.warn("Admin assign app: default role not granted to user (userId={}, tenantId={}, app={}) by "
						+ "operator={} because role code={} does not exist in this tenant/app; check "
						+ "IAM_APP_DEFAULT_ROLES_{}", userId, tenantId, app.getCode(), AuthContext.getUserId(), roleCode,
						app.getCode().toUpperCase(java.util.Locale.ROOT));
				continue;
			}
			assignRoleInternal(userId, tenantId, roleCode, app.getCode());
		}
	}

	private Role resolveRole(UUID tenantId, String roleCode, String appCode) {
		if (StringUtils.hasText(appCode)) {
			App app = appAdminService.requireAppInTenantByCode(tenantId, appCode);
			return roleMapper.findByTenantIdAndAppIdAndCode(tenantId, app.getId(), roleCode);
		}
		return roleMapper.findByTenantIdAndCode(tenantId, roleCode);
	}

	private void ensureTenantMembership(UUID userId, UUID tenantId) {
		if (tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId) != null) {
			return;
		}
		if (!authorization.isPlatformAdmin()) {
			throw BusinessException.forbidden("User is not a member of this tenant");
		}
		insertTenantMembership(userId, tenantId, false);
	}

	private void insertTenantMembership(UUID userId, UUID tenantId, boolean primary) {
		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenantId);
		membership.setUserId(userId);
		membership.setIsPrimary(primary);
		membership.setStatus("ACTIVE");
		tenantMembershipMapper.insert(membership);
		User target = userMapper.findById(userId);
		adminAuditService.record("tenant_memberships", userId, AdminAuditService.CREATE, null,
				AdminAuditService.snapshot(
						"userId", userId,
						"username", displayNameOf(target),
						"tenantId", tenantId,
						"isPrimary", primary,
						"status", "ACTIVE"));
	}

	private void requireWriteAccess(UUID userId) {
		if (authorization.isPlatformAdmin()) {
			return;
		}
		boolean allowed = tenantMembershipMapper.findByUserId(userId).stream()
				.anyMatch(m -> authorization.hasTenantAccess(m.getTenantId()));
		if (!allowed) {
			throw BusinessException.forbidden("Not allowed to operate on this user");
		}
	}

	public User requireUser(UUID id) {
		User user = userMapper.findById(id);
		if (user == null) {
			throw BusinessException.notFound("User not found");
		}
		return user;
	}

	private List<String> loadRoleCodes(UUID userId) {
		return roleMapper.findByUserId(userId).stream()
				.map(Role::getCode)
				.distinct()
				.collect(Collectors.toList());
	}

	private List<String> loadRoleCodes(UUID userId, UUID tenantId) {
		return roleMapper.findByTenantIdAndUserId(tenantId, userId).stream()
				.map(Role::getCode)
				.distinct()
				.toList();
	}

	/** 补钉钉、纷享销客是否已绑定。一次查出本页用户，不带 unionId / openUserId。 */
	private void attachLinkedProviders(List<UserResponse> items) {
		if (items == null || items.isEmpty()) {
			return;
		}
		List<UUID> ids = items.stream().map(UserResponse::getId).filter(id -> id != null).toList();
		List<FederatedIdentity> rows = ids.isEmpty() ? List.of() : federatedIdentityMapper.findProvidersByUserIds(ids);
		Map<UUID, List<String>> byUser = new HashMap<>();
		if (rows != null) {
			for (FederatedIdentity row : rows) {
				if (row.getUserId() == null || !StringUtils.hasText(row.getProvider())) {
					continue;
				}
				List<String> providers = byUser.computeIfAbsent(row.getUserId(), key -> new ArrayList<>());
				if (!providers.contains(row.getProvider())) {
					providers.add(row.getProvider());
				}
			}
		}
		for (UserResponse item : items) {
			item.setLinkedProviders(List.copyOf(byUser.getOrDefault(item.getId(), List.of())));
		}
	}

	/** 给 UserResponse 补「已开通应用」和「带 app 的角色绑定」，供管理台展示。 */
	private UserResponse enrich(UserResponse resp, UUID userId) {
		if (resp == null) {
			return null;
		}
		List<AssignedAppResponse> details = userAppAssignmentMapper.findAssignedAppDetailsByUserId(userId);
		resp.setAssignedAppDetails(details == null ? List.of() : List.copyOf(details));
		List<String> appCodes = details == null ? List.of()
				: details.stream().map(AssignedAppResponse::getAppCode).distinct().toList();
		resp.setAssignedApps(List.copyOf(appCodes));
		List<UserRoleBindingResponse> bindings = roleMapper.findBindingsByUserId(userId);
		resp.setRoleBindings(bindings == null ? List.of() : List.copyOf(bindings));
		return resp;
	}

	@Transactional
	public UserResponse setPassword(UUID userId, String password) {
		authorization.requirePlatformAdmin();
		User target = requireUser(userId);
		privilegedAccountGuard.checkPasswordReset(target);
		if (!StringUtils.hasText(password)) {
			throw BusinessException.badRequest("password is required");
		}
		boolean privileged = UserTypes.isSystem(target)
				|| authorization.isUserPlatformAdmin(target.getId())
				|| authorization.isUserConsoleAdmin(target.getId());
		String passwordError = privileged
				? SystemAdminPasswordPolicy.validate(password)
				: UserPasswordPolicy.validateRequired(password);
		if (passwordError != null) {
			throw BusinessException.badRequest(passwordError);
		}
		upsertPassword(userId, password);
		return enrich(AuthService.toUserResponse(userMapper.findById(userId), loadRoleCodes(userId)), userId);
	}

	/** 请求里的用户名（trim 后，空白视为清空）与库里不同才算改用户名；null 表示不改。 */
	private static boolean isUsernameChange(User user, String requestedUsername) {
		if (requestedUsername == null) {
			return false;
		}
		String next = StringUtils.hasText(requestedUsername) ? requestedUsername.trim() : null;
		return next == null ? user.getUsername() != null : !next.equals(user.getUsername());
	}

	private Map<String, Object> userSnapshot(User user, UUID tenantId, Boolean passwordSet) {
		return AdminAuditService.snapshot(
				"id", user.getId(),
				"email", user.getEmail(),
				"username", user.getUsername(),
				"displayName", user.getDisplayName(),
				"phone", user.getPhone(),
				"status", user.getStatus(),
				"userType", UserTypes.normalize(user.getUserType()),
				"tenantId", tenantId,
				"passwordSet", passwordSet);
	}

	private static String displayNameOf(User user) {
		if (user == null) {
			return null;
		}
		if (StringUtils.hasText(user.getUsername())) {
			return user.getUsername();
		}
		if (StringUtils.hasText(user.getEmail())) {
			return user.getEmail();
		}
		return user.getDisplayName();
	}

	private void upsertPassword(UUID userId, String rawPassword) {
		Credential existing = credentialMapper.findByUserIdAndType(userId, AuthService.CREDENTIAL_PASSWORD);
		String hash = passwordEncoder.encode(rawPassword);
		String action = existing == null ? AdminAuditService.CREATE : AdminAuditService.UPDATE;
		if (existing == null) {
			Credential credential = new Credential();
			credential.setUserId(userId);
			credential.setType(AuthService.CREDENTIAL_PASSWORD);
			credential.setSecretHash(hash);
			credentialMapper.insert(credential);
		}
		else {
			existing.setSecretHash(hash);
			credentialMapper.updateSecretHash(existing);
		}
		adminAuditService.record("credentials", userId, action,
				AdminAuditService.CREATE.equals(action) ? null
						: AdminAuditService.snapshot("userId", userId, "type", "PASSWORD"),
				AdminAuditService.snapshot("userId", userId, "type", "PASSWORD", "passwordChanged", true));
	}
}
