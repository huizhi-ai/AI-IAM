package com.iam.service;

import com.iam.common.AmbiguousEmailException;
import com.iam.common.BusinessException;
import com.iam.common.EmailNormalizer;
import com.iam.common.ErrorCodes;
import com.iam.common.TokenHashes;
import com.iam.config.IamProperties;
import com.iam.domain.App;
import com.iam.domain.Credential;
import com.iam.domain.Permission;
import com.iam.domain.RefreshToken;
import com.iam.domain.RevokedJti;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserOrgMembership;
import com.iam.domain.UserTypes;
import com.iam.dto.AccountLookupResponse;
import com.iam.dto.AppResponse;
import com.iam.dto.ChangeMyPasswordRequest;
import com.iam.dto.ConfirmPasswordRequest;
import com.iam.dto.LoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.MyAccessResponse;
import com.iam.dto.RefreshRequest;
import com.iam.dto.SendCodeResponse;
import com.iam.dto.SwitchContextRequest;
import com.iam.dto.TokenExchangeRequest;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.dto.UpdateMeRequest;
import com.iam.dto.UserResponse;
import com.iam.mail.VerificationEmailSender;
import com.iam.mapper.AppMapper;
import com.iam.mapper.CredentialMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RefreshTokenMapper;
import com.iam.mapper.RevokedJtiMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.security.AuthContext;
import com.iam.security.LoginAttemptGuard;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import com.iam.security.PrivilegedScopes;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthService {

	public static final String CREDENTIAL_PASSWORD = "PASSWORD";
	public static final String AUTH_METHOD_PASSWORD = "pwd";
	public static final String AUTH_METHOD_DINGTALK = "dingtalk";
	public static final String AUTH_METHOD_FXIAOKE = "fxiaoke";
	public static final String AUTH_METHOD_OAUTH = "oauth";

	private final UserMapper userMapper;
	private final CredentialMapper credentialMapper;
	private final RoleMapper roleMapper;
	private final PermissionMapper permissionMapper;
	private final AppMapper appMapper;
	private final UserAppAssignmentMapper userAppAssignmentMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final AppAdminService appAdminService;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;
	private final EmailVerificationStore verificationStore;
	private final VerificationEmailSender verificationEmailSender;
	private final IamProperties iamProperties;
	private final AuditService auditService;
	private final RefreshTokenMapper refreshTokenMapper;
	private final RevokedJtiMapper revokedJtiMapper;
	private final TenantMapper tenantMapper;
	private final UserOrgMembershipMapper userOrgMembershipMapper;
	private final PrincipalLiveCache principalLiveCache;
	private final PlatformAdminAuthorization platformAdminAuthorization;
	private final SecureRandom secureRandom = new SecureRandom();
	@Autowired(required = false)
	private LoginAttemptGuard loginAttemptGuard;
	@Autowired(required = false)
	private RefreshTokenFamilyRevoker refreshTokenFamilyRevoker;

	public LoginResponse login(LoginRequest request) {
		String accountKey = StringUtils.hasText(request.getEmail()) ? request.getEmail() : request.getUsername();
		if (loginAttemptGuard != null) {
			loginAttemptGuard.checkLoginAllowed(accountKey);
		}
		try {
			User user = authenticateForPasswordLogin(request);
			LoginResponse response = issueLoginForUser(
					user, request.getTenantId(), request.getApp(), AUTH_METHOD_PASSWORD);
			if (loginAttemptGuard != null) {
				loginAttemptGuard.clearLoginFailures(accountKey);
			}
			auditService.record(AuditService.LOGIN_SUCCESS, response.getUser().getTenantId(), user.getId(), true, null);
			return response;
		}
		catch (BusinessException ex) {
			if (loginAttemptGuard != null && ex.getCode() == ErrorCodes.UNAUTHORIZED) {
				loginAttemptGuard.recordLoginFailure(accountKey);
			}
			auditService.record(AuditService.LOGIN_FAILURE, request.getTenantId(), null, false,
					"{\"reason\":\"" + ex.getCode() + "\"}");
			throw ex;
		}
	}

	public LoginResponse issueLoginForUser(User user, UUID requestedTenantId, String appCode) {
		return issueLoginForUser(user, requestedTenantId, appCode, AUTH_METHOD_OAUTH);
	}

	public LoginResponse issueLoginForUser(
			User user, UUID requestedTenantId, String appCode, String authMethod) {
		return issueLoginForUser(user, requestedTenantId, appCode, null, authMethod);
	}

	/** oauthClientId 非空时 refresh 绑定该 OAuth client（authorization_code）。 */
	public LoginResponse issueLoginForUser(User user, UUID requestedTenantId, String appCode, UUID oauthClientId) {
		return issueLoginForUser(user, requestedTenantId, appCode, oauthClientId, AUTH_METHOD_OAUTH, null);
	}

	/** OAuth authorization_code 指定 scope 时按请求 scope 实际收窄 JWT 与 Refresh Token 权限声明。 */
	public LoginResponse issueLoginForUser(
			User user, UUID requestedTenantId, String appCode, UUID oauthClientId, List<String> scopeFilter) {
		return issueLoginForUser(user, requestedTenantId, appCode, oauthClientId, AUTH_METHOD_OAUTH, scopeFilter);
	}

	private LoginResponse issueLoginForUser(
			User user, UUID requestedTenantId, String appCode, UUID oauthClientId, String authMethod) {
		return issueLoginForUser(user, requestedTenantId, appCode, oauthClientId, authMethod, null);
	}

	private LoginResponse issueLoginForUser(
			User user, UUID requestedTenantId, String appCode, UUID oauthClientId, String authMethod,
			List<String> scopeFilter) {
		if (!"ACTIVE".equals(user.getStatus())) {
			throw BusinessException.badRequest("User is disabled");
		}
		requirePasswordOnlyForSystemAccount(user, requestedTenantId, appCode, authMethod);
		UUID tenantId = resolveTenantId(user.getId(), requestedTenantId, appCode);
		requireActiveTenantMembership(user.getId(), tenantId);
		App app = resolveAppOrNull(tenantId, appCode);
		SessionContext context = buildSessionContext(user.getId(), tenantId, app);
		List<String> persistedRefreshScopes = null;
		if (scopeFilter != null && !scopeFilter.isEmpty()) {
			Set<String> allowed = new LinkedHashSet<>(scopeFilter);
			List<String> narrowedPerms = context.permissions().stream()
					.filter(allowed::contains)
					.toList();
			context = new SessionContext(
					context.tenantId(), context.appCode(), context.roles(),
					narrowedPerms, context.dataScope(), context.orgUnitIds());
			persistedRefreshScopes = List.copyOf(allowed);
		}
		return issueLoginResponse(user, context, iamProperties.getDefaultAudience(), oauthClientId, authMethod,
				null, null, true, persistedRefreshScopes);
	}

	public LoginResponse switchContext(UUID userId, SwitchContextRequest request) {
		User user = requireActiveUser(userId);
		UUID tenantId = resolveTenantId(userId, request.getTenantId());
		requireActiveTenantMembership(userId, tenantId);
		App app = appAdminService.requireEnabledAppByCode(tenantId, request.getApp());
		requireAppAssignment(userId, tenantId, app.getId());
		SessionContext context = buildSessionContext(userId, tenantId, app);
		if (context.roles().isEmpty() && context.permissions().isEmpty()) {
			throw BusinessException.forbidden("No access to app: " + app.getCode());
		}
		return issueLoginResponse(user, context);
	}

	public List<AppResponse> listApps(UUID userId, UUID requestedTenantId) {
		requireActiveUser(userId);
		UUID tenantId = resolveTenantId(userId, requestedTenantId);
		requireActiveTenantMembership(userId, tenantId);
		return userAppAssignmentMapper.findAssignedAppsByTenantIdAndUserId(tenantId, userId).stream()
				.map(this::toPortalAppResponse)
				.collect(Collectors.toList());
	}

	/** 当前用户跨所有 membership 可进入的 (租户 × 应用)，供「切换上下文」。 */
	public List<MyAccessResponse> listMyAccess(UUID userId) {
		requireActiveUser(userId);
		List<TenantMembership> memberships = tenantMembershipMapper.findByUserId(userId).stream()
				.filter(m -> "ACTIVE".equals(m.getStatus()))
				.toList();
		List<MyAccessResponse> result = new ArrayList<>();
		for (TenantMembership m : memberships) {
			Tenant tenant = tenantMapper.findById(m.getTenantId());
			if (tenant == null || !"ACTIVE".equals(tenant.getStatus())) {
				continue;
			}
			List<AppResponse> apps = userAppAssignmentMapper
					.findAssignedAppsByTenantIdAndUserId(m.getTenantId(), userId).stream()
					.map(this::toPortalAppResponse)
					.collect(Collectors.toList());
			result.add(new MyAccessResponse(tenant.getId(), tenant.getCode(), tenant.getName(), apps));
		}
		return result;
	}

	public TokenIntrospectResponse introspectToken(String token) {
		TokenIntrospectResponse inactive = new TokenIntrospectResponse();
		inactive.setActive(false);
		Claims claims;
		try {
			claims = jwtService.parseAndValidate(token);
		}
		catch (BusinessException ex) {
			log.warn("introspect inactive: invalid/expired token ({}): {}", ex.getCode(), ex.getMessage());
			return inactive;
		}
		String jti = jwtService.resolveJti(claims);
		if (StringUtils.hasText(jti) && revokedJtiMapper.findByJti(jti) != null) {
			log.warn("introspect inactive: jti revoked, jti={}", jti);
			return inactive;
		}
		UUID userId = jwtService.resolveUserId(claims);
		String userStatus = principalLiveCache.userStatus(userId, () -> {
			User user = userMapper.findById(userId);
			return user == null ? null : user.getStatus();
		});
		if (!"ACTIVE".equals(userStatus)) {
			log.warn("introspect inactive: user missing/disabled, userId={}, status={}", userId,
					userStatus == null ? "null" : userStatus);
			return inactive;
		}
		UUID tenantId = jwtService.resolveTenantId(claims);
		if (tenantId != null) {
			String tenantStatus = principalLiveCache.tenantStatus(tenantId, () -> {
				Tenant tenant = tenantMapper.findById(tenantId);
				return tenant == null ? null : tenant.getStatus();
			});
			if (!"ACTIVE".equals(tenantStatus)) {
				log.warn("introspect inactive: tenant missing/disabled, tenantId={}, status={}", tenantId,
						tenantStatus == null ? "null" : tenantStatus);
				return inactive;
			}
			String membershipStatus = principalLiveCache.membershipStatus(tenantId, userId, () -> {
				TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId);
				return membership == null ? null : membership.getStatus();
			});
			if (!"ACTIVE".equals(membershipStatus)) {
				log.warn("introspect inactive: membership missing/disabled, userId={}, tenantId={}, status={}", userId,
						tenantId, membershipStatus == null ? "null" : membershipStatus);
				return inactive;
			}
		}
		TokenIntrospectResponse response = new TokenIntrospectResponse();
		response.setActive(true);
		response.setUserId(userId);
		response.setTenantId(tenantId);
		response.setApp(jwtService.resolveApp(claims));
		response.setAud(jwtService.resolveAudience(claims));
		response.setIss(jwtService.resolveIssuer(claims));
		response.setJti(jti);
		response.setActorSubject(jwtService.resolveActorSubject(claims));
		response.setRoles(jwtService.resolveRoles(claims));
		response.setPermissions(jwtService.resolvePermissions(claims));
		response.setScope(jwtService.resolvePermissions(claims));
		response.setAmr(jwtService.resolveAuthenticationMethods(claims));
		response.setDataScope(jwtService.resolveDataScope(claims));
		response.setOrgUnitIds(jwtService.resolveOrgUnitIds(claims));
		response.setExpiresAt(jwtService.resolveExpiresAt(claims));
		log.debug("introspect active: jti={}, aud={}, app={}, userId={}, tenantId={}", jti,
				response.getAud(), response.getApp(), userId, tenantId);
		return response;
	}

	public UserResponse me(UUID userId) {
		User user = userMapper.findById(userId);
		if (user == null) {
			throw BusinessException.notFound("User not found");
		}
		List<String> roles = AuthContext.getRoles();
		List<String> permissions = AuthContext.getPermissions();
		UUID tenantId = AuthContext.getTenantId();
		String app = AuthContext.getApp();
		if (roles.isEmpty() && permissions.isEmpty()) {
			tenantId = resolveTenantId(userId, null);
			roles = loadTenantRoleCodes(userId, tenantId);
			permissions = loadTenantPermissionCodes(userId, tenantId);
		}
		UserResponse response = toUserResponse(user, tenantId, app, roles, permissions, AuthContext.getDataScope());
		boolean platformAdmin = platformAdminAuthorization.isPlatformAdmin();
		response.setPlatformAdmin(platformAdmin);
		response.setTenantAdmin(platformAdmin
				|| (tenantId != null && platformAdminAuthorization.hasTenantAccess(tenantId)));
		response.setConsoleAccess(platformAdmin || platformAdminAuthorization.isUserConsoleAdmin(userId));
		response.setUserHardDeleteEnabled(platformAdmin && iamProperties.isUserHardDeleteEnabled());
		return response;
	}

	/** 自助修改个人资料（展示名/手机号）。邮箱、用户名不改。 */
	@Transactional
	public UserResponse updateMe(UUID userId, UpdateMeRequest request) {
		User user = userMapper.findById(userId);
		if (user == null) {
			throw BusinessException.notFound("User not found");
		}
		if (request != null && StringUtils.hasText(request.getDisplayName())) {
			user.setDisplayName(request.getDisplayName().trim());
		}
		if (request != null && request.getPhone() != null) {
			user.setPhone(request.getPhone().trim());
		}
		userMapper.update(user);
		principalLiveCache.invalidateUser(userId);
		auditService.record(AuditService.PROFILE_UPDATED, null, userId, true, null);
		User updated = userMapper.findById(userId);
		return me(updated.getId());
	}

	/** 自助修改密码：需校验当前密码。 */
	@Transactional
	public void changeMyPassword(UUID userId, ChangeMyPasswordRequest request) {
		User user = userMapper.findById(userId);
		if (user == null) {
			throw BusinessException.notFound("User not found");
		}
		Credential credential = credentialMapper.findByUserIdAndType(user.getId(), CREDENTIAL_PASSWORD);
		if (credential == null) {
			throw BusinessException.badRequest("Account is not activated; please complete activation first");
		}
		if (!passwordEncoder.matches(request.getCurrentPassword(), credential.getSecretHash())) {
			throw BusinessException.badRequest("Current password is incorrect");
		}
		validatePasswordPairForUser(user, request.getNewPassword(), request.getConfirmPassword());
		credential.setSecretHash(passwordEncoder.encode(request.getNewPassword()));
		credentialMapper.updateSecretHash(credential);
		refreshTokenMapper.revokeByUserAndTenant(user.getId(), null);
		principalLiveCache.invalidateUser(userId);
		auditService.record(AuditService.PASSWORD_RESET, null, user.getId(), true, null);
	}

	/** 登录失败后辅助判断是否为未激活员工；对不存在/停用/系统账号返回中性结果并做频控，防止枚举。 */
	public AccountLookupResponse lookupAccountStatus(String emailOrUsername) {
		if (loginAttemptGuard != null) {
			loginAttemptGuard.checkAccountStatusRateLimit();
		}
		if (!StringUtils.hasText(emailOrUsername)) {
			throw BusinessException.badRequest("email is required");
		}
		User user;
		try {
			String trimmed = emailOrUsername.trim();
			user = trimmed.contains("@")
					? userMapper.findByEmail(normalizeEmail(trimmed))
					: userMapper.findByUsername(trimmed);
			if (user == null && !trimmed.contains("@")) {
				user = userMapper.findByEmail(normalizeEmail(trimmed));
			}
		}
		catch (AmbiguousEmailException ex) {
			return new AccountLookupResponse(true);
		}
		if (user == null || !"ACTIVE".equals(user.getStatus()) || UserTypes.isSystem(user)) {
			return new AccountLookupResponse(true);
		}
		Credential credential = credentialMapper.findByUserIdAndType(user.getId(), CREDENTIAL_PASSWORD);
		return new AccountLookupResponse(credential != null);
	}

	@Transactional
	public SendCodeResponse sendActivationCode(String rawEmail) {
		User user = requireActiveUserByEmail(rawEmail);
		refuseEmailVerificationForSystemAccount(user, "send-activation-code");
		String email = normalizeEmail(user.getEmail());
		Credential credential = credentialMapper.findByUserIdAndType(user.getId(), CREDENTIAL_PASSWORD);
		if (credential != null) {
			throw BusinessException.badRequest("Account already activated; please sign in or reset password");
		}
		return sendCode(email, VerificationPurpose.ACTIVATION);
	}

	@Transactional
	public void confirmActivation(ConfirmPasswordRequest request) {
		String email = resolveVerificationEmail(request.getEmail());
		validatePasswordPair(request.getNewPassword(), request.getConfirmPassword());
		verifyCode(email, VerificationPurpose.ACTIVATION, request.getCode());

		User user = requireActiveUserByEmail(email);
		refuseEmailVerificationForSystemAccount(user, "confirm-activation");
		validatePasswordPairForUser(user, request.getNewPassword(), request.getConfirmPassword());
		Credential existing = credentialMapper.findByUserIdAndType(user.getId(), CREDENTIAL_PASSWORD);
		if (existing != null) {
			throw BusinessException.badRequest("Account already activated");
		}
		Credential credential = new Credential();
		credential.setId(UUID.randomUUID());
		credential.setUserId(user.getId());
		credential.setType(CREDENTIAL_PASSWORD);
		credential.setSecretHash(passwordEncoder.encode(request.getNewPassword()));
		credentialMapper.insert(credential);
		verificationStore.remove(email, VerificationPurpose.ACTIVATION);
		auditService.record(AuditService.USER_ACTIVATED, null, user.getId(), true, null);
	}

	@Transactional
	public SendCodeResponse sendPasswordResetCode(String rawEmail) {
		User user = requireActiveUserByEmail(rawEmail);
		refuseEmailVerificationForSystemAccount(user, "send-password-reset-code");
		String email = normalizeEmail(user.getEmail());
		Credential credential = credentialMapper.findByUserIdAndType(user.getId(), CREDENTIAL_PASSWORD);
		if (credential == null) {
			throw BusinessException.badRequest("Account is not activated; please complete activation first");
		}
		return sendCode(email, VerificationPurpose.PASSWORD_RESET);
	}

	@Transactional
	public void confirmPasswordReset(ConfirmPasswordRequest request) {
		String email = resolveVerificationEmail(request.getEmail());
		validatePasswordPair(request.getNewPassword(), request.getConfirmPassword());
		verifyCode(email, VerificationPurpose.PASSWORD_RESET, request.getCode());

		User user = requireActiveUserByEmail(email);
		refuseEmailVerificationForSystemAccount(user, "confirm-password-reset");
		validatePasswordPairForUser(user, request.getNewPassword(), request.getConfirmPassword());
		Credential credential = credentialMapper.findByUserIdAndType(user.getId(), CREDENTIAL_PASSWORD);
		if (credential == null) {
			throw BusinessException.badRequest("Account is not activated; please complete activation first");
		}
		credential.setSecretHash(passwordEncoder.encode(request.getNewPassword()));
		credentialMapper.updateSecretHash(credential);
		verificationStore.remove(email, VerificationPurpose.PASSWORD_RESET);
		refreshTokenMapper.revokeByUserAndTenant(user.getId(), null);
		auditService.record(AuditService.PASSWORD_RESET, null, user.getId(), true, null);
	}

	/**
	 * 非真人系统账号（user_type = SYSTEM）只能用用户名 + 密码登录（及其后续的 OAuth / 换票），
	 * 钉钉、纷享销客等 SSO 即使意外绑定了身份也一律拒绝。
	 */
	private void requirePasswordOnlyForSystemAccount(User user, UUID requestedTenantId, String appCode,
			String authMethod) {
		if (!UserTypes.isSystem(user)) {
			return;
		}
		if (AUTH_METHOD_DINGTALK.equals(authMethod) || AUTH_METHOD_FXIAOKE.equals(authMethod)) {
			log.warn("Login refused: system account (userId={}, username={}) can only sign in with username and "
					+ "password, but authMethod={} was used; requestedTenantId={}, app={}",
					user.getId(), user.getUsername(), authMethod, requestedTenantId, appCode);
			throw BusinessException.forbidden("系统账号只能用用户名和密码登录");
		}
	}

	/** 系统账号没有可收信的真人邮箱：不发激活 / 找回密码邮件，也不接受验证码改密；改密码请平台超管在管理台操作。 */
	private void refuseEmailVerificationForSystemAccount(User user, String step) {
		if (!UserTypes.isSystem(user)) {
			return;
		}
		log.warn("Email verification flow refused: step={} target is a system account (userId={}, username={}); "
				+ "system accounts cannot be activated or reset by email", step, user.getId(), user.getUsername());
		throw BusinessException.badRequest(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED,
				"系统账号不支持邮件激活或找回密码，请联系平台超级管理员在管理台重置密码");
	}

	private User authenticateForPasswordLogin(LoginRequest request) {
		User user = resolveLoginUser(request);
		if (user == null || !"ACTIVE".equals(user.getStatus())) {
			throw BusinessException.unauthorized("用户名或密码错误");
		}
		Credential credential = credentialMapper.findByUserIdAndType(user.getId(), CREDENTIAL_PASSWORD);
		if (credential == null || !passwordEncoder.matches(request.getPassword(), credential.getSecretHash())) {
			throw BusinessException.unauthorized("用户名或密码错误");
		}
		return user;
	}

	private LoginResponse issueLoginResponse(User user, SessionContext context) {
		return issueLoginResponse(
				user, context, iamProperties.getDefaultAudience(), null, currentAuthenticationMethod());
	}

	private LoginResponse issueLoginResponse(User user, SessionContext context, String audience) {
		return issueLoginResponse(user, context, audience, null, currentAuthenticationMethod());
	}

	private LoginResponse issueLoginResponse(
			User user, SessionContext context, String audience, UUID oauthClientId, String authMethod) {
		return issueLoginResponse(user, context, audience, oauthClientId, authMethod, null, null, true, null);
	}

	private LoginResponse issueLoginResponse(
			User user, SessionContext context, String audience, UUID oauthClientId, String authMethod,
			UUID parentTokenId, UUID familyId, boolean includeRefresh, List<String> persistedRefreshScopes) {
		String jti = UUID.randomUUID().toString();
		String token = jwtService.createAccessToken(new AccessTokenClaims(
				user.getId(),
				context.tenantId(),
				context.roles(),
				context.permissions(),
				context.appCode(),
				audience,
				jti,
				context.dataScope(),
				context.orgUnitIds(),
				authMethod));
		String refreshToken = includeRefresh
				? issueRefreshToken(user.getId(), context.tenantId(), persistedRefreshScopes, parentTokenId,
						familyId, oauthClientId, audience, context.appCode(), authMethod)
				: null;
		auditService.record(AuditService.TOKEN_ISSUED, context.tenantId(), user.getId(), true,
				"{\"aud\":\"" + audience + "\"}");
		log.info("token issued: jti={}, aud={}, app={}, userId={}, tenantId={}, expiresIn={}s, amr={}, hasRefresh={}",
				jti, audience, context.appCode(), user.getId(), context.tenantId(),
				jwtService.accessTokenExpiresInSeconds(), authMethod, refreshToken != null);
		return new LoginResponse(
				token,
				refreshToken,
				jwtService.accessTokenExpiresInSeconds(),
				toUserResponse(user, context.tenantId(), context.appCode(), context.roles(), context.permissions(),
						context.dataScope()));
	}

	@Transactional
	public LoginResponse refresh(RefreshRequest request) {
		if (request == null || !StringUtils.hasText(request.getRefreshToken())) {
			throw BusinessException.unauthorized("Refresh token is invalid or expired");
		}
		RefreshToken stored = refreshTokenMapper.findByTokenHash(TokenHashes.sha256Hex(request.getRefreshToken()));
		if (stored == null || stored.getExpiresAt().isBefore(OffsetDateTime.now())) {
			throw BusinessException.unauthorized("Refresh token is invalid or expired");
		}
		UUID familyId = stored.getFamilyId() != null ? stored.getFamilyId() : stored.getId();
		if (stored.getRevokedAt() != null) {
			if (isWithinRotationGrace(stored)) {
				throw new BusinessException(ErrorCodes.REFRESH_ROTATED_GRACE, "Refresh token was just rotated");
			}
			revokeFamilyOnReuse(familyId, stored.getTenantId(), stored.getUserId(), stored.getId());
			throw new BusinessException(ErrorCodes.TOKEN_REUSE_DETECTED, "Refresh token is invalid or expired");
		}
		User user = requireActiveUser(stored.getUserId());
		requireActiveTenantMembership(user.getId(), stored.getTenantId());
		int revoked = refreshTokenMapper.revoke(stored.getId());
		if (revoked != 1) {
			if (isWithinRotationGrace(stored)) {
				throw new BusinessException(ErrorCodes.REFRESH_ROTATED_GRACE, "Refresh token was just rotated");
			}
			revokeFamilyOnReuse(familyId, stored.getTenantId(), stored.getUserId(), stored.getId());
			throw new BusinessException(ErrorCodes.TOKEN_REUSE_DETECTED, "Refresh token is invalid or expired");
		}
		// 续期必须还原 aud/app，避免把 ai/mcp 短票刷回 portal。
		App app = resolveAppOrNull(stored.getTenantId(), stored.getApp());
		SessionContext context = buildSessionContext(user.getId(), stored.getTenantId(), app);
		String audience = StringUtils.hasText(stored.getAudience())
				? stored.getAudience()
				: iamProperties.getDefaultAudience();
		List<String> persistedRefreshScopes = null;
		boolean keepScopeRestriction = (stored.getClientId() != null || !"portal".equals(audience))
				&& StringUtils.hasText(stored.getScopes());
		if (keepScopeRestriction) {
			List<String> grantedScopes = parseScope(stored.getScopes());
			if (!grantedScopes.isEmpty()) {
				Set<String> allowed = new LinkedHashSet<>(grantedScopes);
				List<String> narrowedPerms = context.permissions().stream()
						.filter(allowed::contains)
						.toList();
				context = new SessionContext(
						context.tenantId(), context.appCode(), context.roles(),
						narrowedPerms, context.dataScope(), context.orgUnitIds());
				persistedRefreshScopes = List.copyOf(allowed);
			}
		}
		return issueLoginResponse(user, context, audience, stored.getClientId(), stored.getAuthMethod(),
				stored.getId(), familyId, true, persistedRefreshScopes);
	}

	private boolean isWithinRotationGrace(RefreshToken stored) {
		int graceSeconds = iamProperties != null ? iamProperties.getRefreshReplayGraceSeconds() : 0;
		if (graceSeconds <= 0 || stored == null || stored.getId() == null) {
			return false;
		}
		RefreshToken activeChild = refreshTokenMapper.findActiveChildByParentId(stored.getId());
		if (activeChild == null || activeChild.getCreatedAt() == null) {
			return false;
		}
		return activeChild.getCreatedAt().isAfter(OffsetDateTime.now().minusSeconds(graceSeconds));
	}

	private void revokeFamilyOnReuse(UUID familyId, UUID tenantId, UUID userId, UUID tokenId) {
		if (refreshTokenFamilyRevoker != null) {
			refreshTokenFamilyRevoker.revokeFamilyOnReuse(familyId, tenantId, userId, tokenId);
		}
		else if (familyId != null) {
			refreshTokenMapper.revokeByFamilyId(familyId);
			auditService.record(AuditService.TOKEN_REUSE_DETECTED, tenantId, userId, false,
					"{\"familyId\":\"" + familyId + "\"}");
		}
	}

	public void logout(UUID userId, String authorizationHeader) {
		User user = requireActiveUser(userId);
		UUID tenantId = AuthContext.getTenantId();
		refreshTokenMapper.revokeByUserAndTenant(userId, tenantId);
		revokeAccessJti(authorizationHeader);
		auditService.record(AuditService.TOKEN_REVOKED, tenantId, user.getId(), true, null);
	}

	/** 阶段 B：人票换成指定 aud 的短票。granted = 用户权限 ∩ 派生 SCOPE ∩ client 上限 ∩ 请求 scope。 */
	public LoginResponse exchange(UUID userId, TokenExchangeRequest request) {
		User user = requireActiveUser(userId);
		String audience = request.getAudience().trim();
		if (!jwtService.isAllowedAudience(audience)) {
			throw BusinessException.badRequest("Unsupported audience: " + audience);
		}
		UUID tenantId = request.getTenantId() != null ? request.getTenantId() : AuthContext.getTenantId();
		requireActiveTenantMembership(userId, tenantId);
		App app = resolveAppForAudience(tenantId, audience, request.getApp());
		SessionContext context = buildSessionContext(userId, tenantId, app);
		List<Permission> gatewayCatalog = safeGatewayScopeCatalog();
		Set<String> privilegedCodes = gatewayCatalog.stream()
				.filter(p -> Boolean.TRUE.equals(p.getPrivilegedMachineOnly()))
				.map(Permission::getCode)
				.collect(Collectors.toSet());
		List<String> available = mergePermissions(context.permissions(), deriveGatewayScopes(userId, tenantId, gatewayCatalog))
				.stream()
				.filter(code -> PrivilegedScopes.isHumanGrantable(code) && !privilegedCodes.contains(code))
				.toList();
		List<String> cap = parseScope(request.getAllowedScope());
		if (!cap.isEmpty()) {
			available = available.stream().filter(cap::contains).toList();
		}
		List<String> requested = parseScope(request.getScope());
		List<String> granted;
		if (requested.isEmpty()) {
			granted = scopesForAudience(available, audience, gatewayCatalog);
		}
		else {
			granted = requested.stream().filter(available::contains).sorted().toList();
			if (granted.size() != requested.size()) {
				throw BusinessException.forbidden("Requested scope exceeds granted permissions");
			}
		}
		if (("ai".equals(audience) || "mcp".equals(audience)) && granted.isEmpty()) {
			throw BusinessException.forbidden("No grantable scope for audience " + audience);
		}
		boolean gatewayTicket = "ai".equals(audience) || "mcp".equals(audience);
		boolean issueRefresh = !gatewayTicket
				|| (iamProperties.getOauth() != null && iamProperties.getOauth().isIssueRefreshOnGatewayExchange());
		SessionContext narrowed = new SessionContext(
				context.tenantId(),
				context.appCode(),
				gatewayTicket ? List.of() : context.roles(),
				granted,
				gatewayTicket ? null : context.dataScope(),
				gatewayTicket ? List.of() : context.orgUnitIds());
		LoginResponse response = issueLoginResponse(
				user, narrowed, audience, null, currentAuthenticationMethod(), null, null, issueRefresh,
				issueRefresh ? granted : null);
		auditService.record(AuditService.TOKEN_EXCHANGED, tenantId, userId, true, "{\"aud\":\"" + audience + "\"}");
		return response;
	}

	/** 解析 access、拒黑名单、校验用户/租户仍有效。供 /oauth/authorize 与拦截器共用。 */
	public UsableAccess requireUsableAccessToken(String rawToken) {
		Claims claims = jwtService.parseAndValidate(rawToken);
		if (isAccessRevoked(jwtService.resolveJti(claims))) {
			throw BusinessException.unauthorized("Token has been revoked");
		}
		UUID userId = jwtService.resolveUserId(claims);
		UUID tenantId = jwtService.resolveTenantId(claims);
		assertLivePrincipal(userId, tenantId);
		return new UsableAccess(userId, tenantId, jwtService.resolveAudience(claims));
	}

	/** 管理面 / OAuth authorize：只接受 portal 人票。 */
	public UsableAccess requirePortalAccessToken(String rawToken) {
		UsableAccess live = requireUsableAccessToken(rawToken);
		String portal = iamProperties.getDefaultAudience();
		if (!StringUtils.hasText(live.audience()) || !portal.equals(live.audience())) {
			throw BusinessException.forbidden("portal audience required");
		}
		return live;
	}

	public record UsableAccess(UUID userId, UUID tenantId, String audience) {
	}

	public boolean isAccessRevoked(String jti) {
		return StringUtils.hasText(jti) && revokedJtiMapper.findByJti(jti) != null;
	}

	/** 网关/拦截器验票：用户、租户、membership 任一停用都当 403（已认证但禁止访问），401 只留给"未认证/凭据无效"。 */
	public void assertLivePrincipal(UUID userId, UUID tenantId) {
		String userStatus = principalLiveCache.userStatus(userId, () -> {
			User user = userMapper.findById(userId);
			return user == null ? null : user.getStatus();
		});
		if (!"ACTIVE".equals(userStatus)) {
			throw BusinessException.forbidden("User is disabled");
		}
		if (tenantId != null) {
			String tenantStatus = principalLiveCache.tenantStatus(tenantId, () -> {
				Tenant tenant = tenantMapper.findById(tenantId);
				return tenant == null ? null : tenant.getStatus();
			});
			if (!"ACTIVE".equals(tenantStatus)) {
				throw BusinessException.forbidden("Tenant is disabled");
			}
			String membershipStatus = principalLiveCache.membershipStatus(tenantId, userId, () -> {
				TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId);
				return membership == null ? null : membership.getStatus();
			});
			if (!"ACTIVE".equals(membershipStatus)) {
				throw BusinessException.forbidden("Access to this tenant is denied");
			}
		}
	}

	private SessionContext buildSessionContext(UUID userId, UUID tenantId, App app) {
		List<Role> roleRows;
		List<String> permissions;
		if (app != null) {
			requireAppAssignment(userId, tenantId, app.getId());
			roleRows = roleMapper.findByTenantIdAndUserIdForApp(tenantId, userId, app.getId());
			permissions = permissionMapper.findByTenantIdAndUserIdForApp(tenantId, userId, app.getId()).stream()
					.map(Permission::getCode)
					.distinct()
					.sorted()
					.collect(Collectors.toList());
		}
		else {
			roleRows = tenantId == null ? List.of() : roleMapper.findByTenantIdAndUserId(tenantId, userId);
			permissions = loadTenantPermissionCodes(userId, tenantId);
		}
		List<String> roles = roleRows.stream().map(Role::getCode).distinct().sorted().collect(Collectors.toList());
		String dataScope = widestDataScope(roleRows);
		List<UUID> orgUnitIds = tenantId == null
				? List.of()
				: userOrgMembershipMapper.findByTenantIdAndUserId(tenantId, userId).stream()
						.map(UserOrgMembership::getOrgUnitId)
						.toList();
		return new SessionContext(tenantId, app == null ? null : app.getCode(), roles, permissions, dataScope, orgUnitIds);
	}

	private App resolveAppOrNull(UUID tenantId, String appCode) {
		if (!StringUtils.hasText(appCode)) {
			return null;
		}
		if (tenantId == null) {
			throw BusinessException.badRequest("tenantId is required when app is specified");
		}
		App app = appAdminService.requireEnabledAppByCode(tenantId, appCode);
		return app;
	}

	private void requireAppAssignment(UUID userId, UUID tenantId, UUID appId) {
		if (userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, appId) == null) {
			throw BusinessException.forbidden("没有开通该应用权限");
		}
	}

	private List<String> loadTenantRoleCodes(UUID userId, UUID tenantId) {
		if (tenantId == null) {
			return List.of();
		}
		return roleMapper.findByTenantIdAndUserId(tenantId, userId).stream()
				.map(Role::getCode)
				.distinct()
				.sorted()
				.collect(Collectors.toList());
	}

	private List<String> loadTenantPermissionCodes(UUID userId, UUID tenantId) {
		if (tenantId == null) {
			return List.of();
		}
		return permissionMapper.findByTenantIdAndUserId(tenantId, userId).stream()
				.map(Permission::getCode)
				.distinct()
				.sorted()
				.collect(Collectors.toList());
	}

	private AppResponse toPortalAppResponse(App app) {
		AppResponse response = new AppResponse();
		response.setId(app.getId());
		response.setTenantId(app.getTenantId());
		response.setCode(app.getCode());
		response.setName(app.getName());
		response.setIconUrl(app.getIconUrl());
		response.setSortOrder(app.getSortOrder());
		return response;
	}

	private UUID resolveTenantId(UUID userId, UUID requestedTenantId) {
		return resolveTenantId(userId, requestedTenantId, null);
	}

	/**
	 * 未指定 tenantId 时：先走主租户；如果带了 app（例如登录页 app=desk），
	 * 主租户没有该应用就改用第一个开通了该应用的成员租户。
	 * 这样 platform 超管也能从示例应用网关页用账密登录，不必再传 tenantId。
	 */
	private UUID resolveTenantId(UUID userId, UUID requestedTenantId, String appCode) {
		if (requestedTenantId != null) {
			return requestedTenantId;
		}
		UUID primary = resolvePrimaryTenantId(userId);
		if (!StringUtils.hasText(appCode)) {
			return primary;
		}
		if (hasEnabledApp(primary, appCode)) {
			return primary;
		}
		return tenantMembershipMapper.findByUserId(userId).stream()
				.filter(membership -> membership != null && "ACTIVE".equals(membership.getStatus()))
				.map(TenantMembership::getTenantId)
				.filter(tenantId -> hasEnabledApp(tenantId, appCode))
				.findFirst()
				.orElse(primary);
	}

	private boolean hasEnabledApp(UUID tenantId, String appCode) {
		if (tenantId == null || !StringUtils.hasText(appCode)) {
			return false;
		}
		App app = appMapper.findByTenantIdAndCode(tenantId, appCode.trim());
		return app != null && Boolean.TRUE.equals(app.getEnabled());
	}

	private void requireActiveTenantMembership(UUID userId, UUID tenantId) {
		if (tenantId == null) {
			return;
		}
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, userId);
		if (membership == null || !"ACTIVE".equals(membership.getStatus())) {
			throw BusinessException.forbidden("Access to this tenant is denied");
		}
	}

	private User requireActiveUser(UUID userId) {
		User user = userMapper.findById(userId);
		if (user == null) {
			throw BusinessException.notFound("User not found");
		}
		if (!"ACTIVE".equals(user.getStatus())) {
			throw BusinessException.badRequest("User is disabled");
		}
		return user;
	}

	private SendCodeResponse sendCode(String email, String purpose) {
		OffsetDateTime now = OffsetDateTime.now();
		int interval = iamProperties.getVerification().getResendIntervalSeconds();
		if (verificationStore.wasSentRecently(email, purpose, now.minusSeconds(interval))) {
			throw BusinessException.badRequest(ErrorCodes.VERIFICATION_TOO_FREQUENT, "Too many requests; please try again later");
		}
		String code = generateNumericCode(6);
		String codeHash = passwordEncoder.encode(code);
		OffsetDateTime expiresAt = now.plusMinutes(iamProperties.getVerification().getCodeTtlMinutes());
		verificationStore.save(email, purpose, codeHash, expiresAt, now);
		verificationEmailSender.sendVerificationCode(email, code);
		return new SendCodeResponse(interval);
	}

	private void verifyCode(String email, String purpose, String code) {
		var stored = verificationStore.findValid(email, purpose, OffsetDateTime.now());
		if (stored.isEmpty()) {
			throw BusinessException.badRequest(ErrorCodes.VERIFICATION_INVALID, "Invalid or expired verification code");
		}
		if (!passwordEncoder.matches(code, stored.get().codeHash())) {
			verificationStore.recordFailure(email, purpose);
			throw BusinessException.badRequest(ErrorCodes.VERIFICATION_INVALID, "Invalid or expired verification code");
		}
	}

	private User resolveLoginUser(LoginRequest request) {
		if (StringUtils.hasText(request.getEmail())) {
			return findLoginUserByEmail(request.getEmail(), request);
		}
		if (StringUtils.hasText(request.getUsername())) {
			String username = request.getUsername().trim();
			User user = userMapper.findByUsername(username);
			return user != null || !username.contains("@")
					? user
					: findLoginUserByEmail(username, request);
		}
		throw BusinessException.badRequest("email or username is required");
	}

	/** 按邮箱忽略大小写找登录用户；命中多个用户时不任选，记日志后按普通的"用户名或密码错误"拒绝（不暴露账号情况）。 */
	private User findLoginUserByEmail(String rawEmail, LoginRequest request) {
		try {
			return userMapper.findByEmail(EmailNormalizer.normalize(rawEmail));
		}
		catch (AmbiguousEmailException ex) {
			log.warn("Password login rejected at user lookup: login email {} (input {}) matches {} IAM users "
					+ "case-insensitively: {}; refusing to pick one; requestedTenantId={}, app={}",
					ex.getNormalizedEmail(), rawEmail, ex.getMatches().size(), ex.describeMatches(),
					request.getTenantId(), request.getApp());
			throw BusinessException.unauthorized("用户名或密码错误");
		}
	}

	private String resolveVerificationEmail(String emailOrUsername) {
		if (!StringUtils.hasText(emailOrUsername)) {
			throw BusinessException.badRequest("email is required");
		}
		String trimmed = emailOrUsername.trim();
		if (trimmed.contains("@")) {
			return normalizeEmail(trimmed);
		}
		User byUsername = userMapper.findByUsername(trimmed);
		if (byUsername != null && StringUtils.hasText(byUsername.getEmail())) {
			return normalizeEmail(byUsername.getEmail());
		}
		return normalizeEmail(trimmed);
	}

	/** 邮箱或用户名找用户（验证码类流程）；邮箱命中多个用户时不任选，记日志后报错。 */
	private User requireActiveUserByEmail(String emailOrUsername) {
		if (!StringUtils.hasText(emailOrUsername)) {
			throw BusinessException.badRequest("email is required");
		}
		String trimmed = emailOrUsername.trim();
		User user;
		try {
			user = trimmed.contains("@")
					? userMapper.findByEmail(normalizeEmail(trimmed))
					: userMapper.findByUsername(trimmed);
			if (user == null && !trimmed.contains("@")) {
				user = userMapper.findByEmail(normalizeEmail(trimmed));
			}
		}
		catch (AmbiguousEmailException ex) {
			log.warn("Email verification flow rejected at user lookup: input {} (email {}) matches {} IAM users "
					+ "case-insensitively: {}; refusing to pick one",
					trimmed, ex.getNormalizedEmail(), ex.getMatches().size(), ex.describeMatches());
			throw ex;
		}
		if (user == null) {
			throw BusinessException.notFound("User not found");
		}
		if (!"ACTIVE".equals(user.getStatus())) {
			throw BusinessException.badRequest("User is disabled");
		}
		return user;
	}

	private UUID resolvePrimaryTenantId(UUID userId) {
		List<TenantMembership> memberships = tenantMembershipMapper.findByUserId(userId);
		return memberships.stream()
				.filter(m -> Boolean.TRUE.equals(m.getIsPrimary()) && "ACTIVE".equals(m.getStatus()))
				.map(TenantMembership::getTenantId)
				.findFirst()
				.orElseGet(() -> memberships.stream()
						.filter(m -> "ACTIVE".equals(m.getStatus()))
						.map(TenantMembership::getTenantId)
						.findFirst()
						.orElse(null));
	}

	private void validatePasswordPairForUser(User user, String newPassword, String confirmPassword) {
		boolean privileged = user != null && (UserTypes.isSystem(user)
				|| platformAdminAuthorization.isUserPlatformAdmin(user.getId())
				|| platformAdminAuthorization.isUserConsoleAdmin(user.getId()));
		String passwordError = privileged
				? SystemAdminPasswordPolicy.validate(newPassword)
				: UserPasswordPolicy.validateRequired(newPassword);
		if (passwordError != null) {
			throw BusinessException.badRequest(passwordError);
		}
		if (newPassword == null || !newPassword.equals(confirmPassword)) {
			throw BusinessException.badRequest("Passwords do not match");
		}
	}

	private void validatePasswordPair(String newPassword, String confirmPassword) {
		validatePasswordPairForUser(null, newPassword, confirmPassword);
	}

	private String generateNumericCode(int length) {
		StringBuilder sb = new StringBuilder(length);
		for (int i = 0; i < length; i++) {
			sb.append(secureRandom.nextInt(10));
		}
		return sb.toString();
	}

	private static String normalizeEmail(String email) {
		return EmailNormalizer.normalize(email);
	}

	public static UserResponse toUserResponse(User user, List<String> roles) {
		return toUserResponse(user, null, null, roles, List.of(), null);
	}

	public static UserResponse toUserResponse(User user, UUID tenantId, String app,
			List<String> roles, List<String> permissions) {
		return toUserResponse(user, tenantId, app, roles, permissions, null);
	}

	public static UserResponse toUserResponse(User user, UUID tenantId, String app,
			List<String> roles, List<String> permissions, String dataScope) {
		UserResponse response = new UserResponse();
		response.setId(user.getId());
		response.setUsername(user.getUsername());
		response.setDisplayName(user.getDisplayName());
		response.setEmail(user.getEmail());
		response.setPhone(user.getPhone());
		response.setStatus(user.getStatus());
		response.setUserType(UserTypes.normalize(user.getUserType()));
		response.setTenantId(tenantId);
		response.setApp(app);
		response.setDataScope(dataScope);
		response.setRoles(roles == null ? List.of() : List.copyOf(roles));
		response.setPermissions(permissions == null ? List.of() : List.copyOf(permissions));
		response.setCreatedAt(user.getCreatedAt());
		response.setUpdatedAt(user.getUpdatedAt());
		return response;
	}

	private String issueRefreshToken(UUID userId, UUID tenantId, List<String> scopes, UUID parentId, UUID familyId,
			UUID clientId, String audience, String app, String authMethod) {
		byte[] bytes = new byte[32];
		secureRandom.nextBytes(bytes);
		String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		UUID rowId = UUID.randomUUID();
		RefreshToken row = new RefreshToken();
		row.setId(rowId);
		row.setUserId(userId);
		row.setTenantId(tenantId);
		row.setClientId(clientId);
		row.setAudience(audience);
		row.setApp(app);
		row.setAuthMethod(authMethod);
		row.setTokenHash(TokenHashes.sha256Hex(raw));
		row.setScopes(scopes == null ? null : String.join(" ", scopes));
		row.setExpiresAt(OffsetDateTime.now().plusDays(iamProperties.getRefreshTokenExpireDays()));
		row.setParentId(parentId);
		row.setFamilyId(familyId != null ? familyId : rowId);
		row.setCreatedAt(OffsetDateTime.now());
		refreshTokenMapper.insert(row);
		return raw;
	}

	private static String currentAuthenticationMethod() {
		return StringUtils.hasText(AuthContext.getAuthenticationMethod())
				? AuthContext.getAuthenticationMethod()
				: AUTH_METHOD_OAUTH;
	}

	private void revokeAccessJti(String authorizationHeader) {
		if (!StringUtils.hasText(authorizationHeader) || !authorizationHeader.startsWith("Bearer ")) {
			return;
		}
		try {
			Claims claims = jwtService.parseAndValidate(authorizationHeader.substring("Bearer ".length()).trim());
			String jti = jwtService.resolveJti(claims);
			Instant exp = jwtService.resolveExpiresAt(claims);
			if (!StringUtils.hasText(jti) || exp == null) {
				return;
			}
			RevokedJti row = new RevokedJti();
			row.setJti(jti);
			row.setExpiresAt(OffsetDateTime.ofInstant(exp, OffsetDateTime.now().getOffset()));
			revokedJtiMapper.insert(row);
		}
		catch (RuntimeException ignored) {
			// 登出仍作废 refresh；access 最多存活到 TTL
		}
	}

	private App resolveAppForAudience(UUID tenantId, String audience, String appCode) {
		if (StringUtils.hasText(audience) && !"portal".equals(audience) && !"ai".equals(audience) && !"mcp".equals(audience)) {
			return appAdminService.requireEnabledAppByCode(tenantId, audience);
		}
		if (StringUtils.hasText(appCode)) {
			return resolveAppOrNull(tenantId, appCode);
		}
		return null;
	}

	private List<Permission> safeGatewayScopeCatalog() {
		if (principalLiveCache != null) {
			return principalLiveCache.gatewayScopes(() -> permissionMapper.findGatewayScopes());
		}
		List<Permission> rows = permissionMapper.findGatewayScopes();
		return rows == null ? List.of() : rows;
	}

	/**
	 * 从数据库 permissions 元数据（gateway_audience / auto_grant_on_app_access / app_code）动态派生网关 SCOPE；
	 * 若某业务应用下角色已显式分配 SCOPE 权限，则尊重角色级授权（精细权限不越权）；未分配显式 SCOPE 时兼容旧版按应用派生。
	 * 当单元测试未 stub findGatewayScopes() 返回空时，回落内置默认规则保持向后兼容。
	 */
	private List<String> deriveGatewayScopes(UUID userId, UUID tenantId, List<Permission> gatewayCatalog) {
		if (tenantId == null) {
			return List.of();
		}
		List<App> assignedApps = userAppAssignmentMapper.findAssignedAppsByTenantIdAndUserId(tenantId, userId);
		Set<String> appCodes = (assignedApps == null ? List.<App>of() : assignedApps).stream()
				.filter(app -> Boolean.TRUE.equals(app.getEnabled()))
				.map(App::getCode)
				.collect(Collectors.toCollection(LinkedHashSet::new));
		if (appCodes.isEmpty()) {
			return List.of();
		}
		if (gatewayCatalog == null || gatewayCatalog.isEmpty()) {
			List<String> extra = new ArrayList<>();
			for (String code : appCodes) {
				extra.add("agent." + code + ".read");
			}
			extra.add("ai.chat");
			return extra;
		}
		List<Permission> rolePermissions = permissionMapper.findByTenantIdAndUserId(tenantId, userId);
		Set<String> appsWithExplicitRoleScopes = (rolePermissions == null ? List.<Permission>of() : rolePermissions).stream()
				.filter(p -> "SCOPE".equals(p.getKind()) && StringUtils.hasText(p.getAppCode()))
				.map(Permission::getAppCode)
				.collect(Collectors.toSet());
		List<String> extra = new ArrayList<>();
		for (Permission scope : gatewayCatalog) {
			if (!Boolean.TRUE.equals(scope.getAutoGrantOnAppAccess())
					|| Boolean.TRUE.equals(scope.getPrivilegedMachineOnly())) {
				continue;
			}
			if (StringUtils.hasText(scope.getAppCode())) {
				if (appCodes.contains(scope.getAppCode()) && !appsWithExplicitRoleScopes.contains(scope.getAppCode())) {
					extra.add(scope.getCode());
				}
			}
			else {
				extra.add(scope.getCode());
			}
		}
		return extra;
	}

	private static List<String> mergePermissions(List<String> base, List<String> extra) {
		Set<String> merged = new LinkedHashSet<>();
		if (base != null) {
			merged.addAll(base);
		}
		if (extra != null) {
			merged.addAll(extra);
		}
		return List.copyOf(merged);
	}

	private static List<String> scopesForAudience(List<String> available, String audience,
			List<Permission> gatewayCatalog) {
		if (gatewayCatalog != null && !gatewayCatalog.isEmpty() && ("mcp".equals(audience) || "ai".equals(audience))) {
			Set<String> audienceCodes = gatewayCatalog.stream()
					.filter(p -> audience.equals(p.getGatewayAudience()))
					.map(Permission::getCode)
					.collect(Collectors.toSet());
			if (!audienceCodes.isEmpty()) {
				return available.stream().filter(audienceCodes::contains).sorted().toList();
			}
		}
		if ("mcp".equals(audience)) {
			return available.stream().filter(code -> code.startsWith("agent.")).sorted().toList();
		}
		if ("ai".equals(audience)) {
			return available.stream().filter(code -> code.startsWith("ai.")).sorted().toList();
		}
		return available.stream().sorted().toList();
	}

	private static List<String> parseScope(String scope) {
		if (!StringUtils.hasText(scope)) {
			return List.of();
		}
		return java.util.Arrays.stream(scope.trim().split("\\s+")).filter(StringUtils::hasText).distinct().toList();
	}

	private static String widestDataScope(List<Role> roles) {
		if (roles == null || roles.isEmpty()) {
			return "SELF";
		}
		List<String> order = List.of("SELF", "SUBORDINATES", "DEPT", "DEPT_AND_CHILDREN", "TENANT");
		return roles.stream()
				.map(Role::getDataScope)
				.filter(StringUtils::hasText)
				.max(Comparator.comparingInt(order::indexOf))
				.orElse("SELF");
	}

	private record SessionContext(UUID tenantId, String appCode, List<String> roles, List<String> permissions,
			String dataScope, List<UUID> orgUnitIds) {
		private SessionContext {
			roles = roles == null ? List.of() : List.copyOf(roles);
			permissions = permissions == null ? List.of() : List.copyOf(permissions);
			orgUnitIds = orgUnitIds == null ? List.of() : List.copyOf(orgUnitIds);
		}
	}
}
