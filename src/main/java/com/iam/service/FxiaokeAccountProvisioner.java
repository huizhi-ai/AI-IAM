package com.iam.service;

import com.iam.client.fxiaoke.FxiaokeConstants;
import com.iam.common.BusinessException;
import com.iam.common.EmailNormalizer;
import com.iam.config.FxiaokeProperties;
import com.iam.domain.App;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.Role;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.domain.UserRole;
import com.iam.domain.UserTypes;
import com.iam.mapper.AppMapper;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.PrincipalLiveCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class FxiaokeAccountProvisioner {

	private static final int MAX_NAME_LEN = 128;
	/** users.phone 是 VARCHAR(32)（V1__baseline.sql），无唯一约束。 */
	static final int MAX_PHONE_LEN = 32;
	static final String PLACEHOLDER_EMAIL_SUFFIX = "@fxiaoke.local";

	private final FxiaokeProperties fxiaokeProperties;
	private final FederatedIdentityMapper federatedIdentityMapper;
	private final UserMapper userMapper;
	private final TenantMapper tenantMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final RoleMapper roleMapper;
	private final UserRoleMapper userRoleMapper;
	private final AppMapper appMapper;
	private final UserAppAssignmentMapper userAppAssignmentMapper;
	private final AppDefaultRoles appDefaultRoles;
	private final PrincipalLiveCache principalLiveCache;

	public FederatedIdentity findByOpenUserId(String openUserId) {
		return federatedIdentityMapper.findByProviderAndSubject(FxiaokeConstants.PROVIDER, openUserId);
	}

	/**
	 * 首登建号时实际写入 users.email 的值：纷享邮箱（{@link EmailNormalizer}：trim + 小写），没有邮箱时用 openUserId 生成的占位邮箱。
	 * 供调用方在邮箱冲突时按同一个值只读查找已有用户、写日志。
	 */
	static String resolveProvisionEmail(String openUserId, String email) {
		String normalized = EmailNormalizer.normalize(email);
		return normalized != null ? normalized : placeholderEmail(openUserId);
	}

	/**
	 * 纷享手机号写入 users.phone 时的取值：只去掉首尾空白，不做任何格式规范化（例如 {@code +86-13800000000} 原样保存，
	 * 由业务系统自行处理）；null / 空白返回 null。
	 */
	static String phoneForStorage(String phone) {
		return StringUtils.hasText(phone) ? phone.trim() : null;
	}

	/** 是否放得进 users.phone（Postgres VARCHAR 按字符计数）。null 视为放得下。 */
	static boolean phoneFitsColumn(String phone) {
		return phone == null || phone.codePointCount(0, phone.length()) <= MAX_PHONE_LEN;
	}

	static int phoneLength(String phone) {
		return phone == null ? 0 : phone.codePointCount(0, phone.length());
	}

	@Transactional
	public FederatedIdentity createForOpenUserId(String openUserId, String displayName, String email, String phone) {
		Tenant tenant = requireDefaultTenant(openUserId, displayName, email);
		OffsetDateTime now = OffsetDateTime.now();
		String resolvedEmail = resolveProvisionEmail(openUserId, email);

		User user = new User();
		user.setId(UUID.randomUUID());
		user.setDisplayName(fitName(StringUtils.hasText(displayName)
				? displayName.trim() : placeholderDisplayName(openUserId)));
		user.setEmail(resolvedEmail);
		String storedPhone = phoneForStorage(phone);
		if (!phoneFitsColumn(storedPhone)) {
			// 超长手机号不能让建号失败（VARCHAR(32) 会直接报错回滚）：不写手机号，照常建号
			log.warn("Fxiaoke SSO first login: phone not stored at auto-provision for fxiaoke employee (openUserId={}, "
					+ "name={}, email={}): fxiaoke phone {} has {} characters, longer than users.phone VARCHAR({}); "
					+ "creating the IAM user without a phone; tenant (code={}, id={})",
					openUserId, displayName, email, storedPhone, phoneLength(storedPhone), MAX_PHONE_LEN,
					tenant.getCode(), tenant.getId());
			storedPhone = null;
		}
		user.setPhone(storedPhone);
		user.setStatus("ACTIVE");
		user.setCreatedAt(now);
		user.setUpdatedAt(now);
		userMapper.insert(user);

		TenantMembership membership = new TenantMembership();
		membership.setTenantId(tenant.getId());
		membership.setUserId(user.getId());
		membership.setIsPrimary(true);
		membership.setStatus("ACTIVE");
		membership.setJoinedAt(now);
		tenantMembershipMapper.insert(membership);

		List<String> grantedRoles = assignDefaultRoles(tenant, user, openUserId);
		List<String> grantedApps = assignDefaultApps(tenant, user, openUserId);

		FederatedIdentity identity = new FederatedIdentity();
		identity.setId(UUID.randomUUID());
		identity.setUserId(user.getId());
		identity.setProvider(FxiaokeConstants.PROVIDER);
		identity.setSubject(openUserId);
		identity.setEmail(resolvedEmail);
		identity.setCreatedAt(now);
		identity.setUpdatedAt(now);
		federatedIdentityMapper.insert(identity);

		log.info("Fxiaoke SSO first login: auto-provision succeeded for fxiaoke employee (openUserId={}, name={}, "
				+ "email={}, phone={}): created IAM user (userId={}, displayName={}, email={}{}, phone={}) and "
				+ "identityId={} in tenant (code={}, id={}), grantedRoles={}, grantedApps={}",
				openUserId, displayName, email, phone, user.getId(), user.getDisplayName(), resolvedEmail,
				StringUtils.hasText(email) ? "" : " [placeholder, fxiaoke has no email]", user.getPhone(),
				identity.getId(), tenant.getCode(), tenant.getId(), grantedRoles, grantedApps);
		return identity;
	}

	/**
	 * 首登绑定已有用户（{@code iam.fxiaoke.link-existing-by-email}）：纷享员工有真实邮箱，且 IAM 恰有一个
	 * 同邮箱（trim + 小写后比较，与新建用户时的规范化一致）的 ACTIVE 用户时，给该用户补一条 FXIAOKE 身份，
	 * 并幂等地补齐默认租户成员、默认角色和默认应用。
	 * <p>
	 * 所有拒绝条件都在任何写入之前判断并以 {@link LinkResult} 返回（不抛异常），结果里带上匹配到的 IAM 用户、
	 * 租户等上下文，由调用方（知道请求的 tenant/app）统一写带全量上下文的日志、记审计再报错；
	 * 并发首登时 (provider, subject) 或成员主键冲突会抛 {@link org.springframework.dao.DuplicateKeyException}，
	 * 本事务整体回滚，由调用方重查身份。
	 */
	@Transactional
	public LinkResult linkExistingUserByEmail(String openUserId, String email) {
		return linkExistingUserByEmail(openUserId, null, email, null);
	}

	/** 同 {@link #linkExistingUserByEmail(String, String)}，额外带纷享员工姓名/手机，仅用于日志。 */
	@Transactional
	public LinkResult linkExistingUserByEmail(String openUserId, String displayName, String email, String phone) {
		if (!isRealEmail(email)) {
			return LinkResult.noMatch(null);
		}
		String normalized = EmailNormalizer.normalize(email);
		List<User> matches = userMapper.findAllByEmailIgnoreCase(normalized);
		if (matches == null || matches.isEmpty()) {
			return LinkResult.noMatch(normalized);
		}
		if (matches.size() > 1) {
			return LinkResult.rejected(LinkRejectReason.AMBIGUOUS_EMAIL,
					"该纷享账号的邮箱对应多个 IAM 账号，请联系管理员", normalized, null, matches, null, null, null);
		}
		User user = matches.get(0);
		if (UserTypes.isSystem(user)) {
			// 系统账号只能密码登录：绝不把纷享身份挂到它上面，也不给它加默认租户 / 角色 / 应用
			return LinkResult.rejected(LinkRejectReason.SYSTEM_ACCOUNT,
					"该纷享账号的邮箱对应 IAM 系统账号，不能用纷享销客登录，请联系管理员",
					normalized, user, matches, null, null, null);
		}
		if (!"ACTIVE".equals(user.getStatus())) {
			return LinkResult.rejected(LinkRejectReason.USER_DISABLED, "账号已停用，请联系管理员",
					normalized, user, matches, null, null, null);
		}
		List<FederatedIdentity> existing = federatedIdentityMapper.findByUserId(user.getId());
		if (existing != null) {
			for (FederatedIdentity other : existing) {
				if (FxiaokeConstants.PROVIDER.equals(other.getProvider()) && !openUserId.equals(other.getSubject())) {
					return LinkResult.rejected(LinkRejectReason.OTHER_IDENTITY,
							"该邮箱对应的 IAM 账号已绑定其他纷享账号，请联系管理员",
							normalized, user, matches, null, null, other.getSubject());
				}
			}
		}
		Tenant tenant = requireDefaultTenant(openUserId, displayName, email, "link-existing-by-email",
				"cannot link existing IAM user (userId=" + user.getId() + ", username=" + user.getUsername()
						+ ", email=" + user.getEmail() + ", status=" + user.getStatus() + ")");
		TenantMembership membership = tenantMembershipMapper.findByTenantIdAndUserId(tenant.getId(), user.getId());
		if (membership != null && !"ACTIVE".equals(membership.getStatus())) {
			return LinkResult.rejected(LinkRejectReason.MEMBERSHIP_DISABLED, "账号在默认租户已停用，请联系管理员",
					normalized, user, matches, tenant, membership.getStatus(), null);
		}

		OffsetDateTime now = OffsetDateTime.now();
		if (membership == null) {
			TenantMembership created = new TenantMembership();
			created.setTenantId(tenant.getId());
			created.setUserId(user.getId());
			// 已有其他租户成员身份时不抢主租户
			created.setIsPrimary(tenantMembershipMapper.countByUserId(user.getId()) == 0);
			created.setStatus("ACTIVE");
			created.setJoinedAt(now);
			tenantMembershipMapper.insert(created);
		}
		List<String> grantedRoles = assignDefaultRoles(tenant, user, openUserId);
		List<String> grantedApps = assignDefaultApps(tenant, user, openUserId);

		FederatedIdentity identity = new FederatedIdentity();
		identity.setId(UUID.randomUUID());
		identity.setUserId(user.getId());
		identity.setProvider(FxiaokeConstants.PROVIDER);
		identity.setSubject(openUserId);
		identity.setEmail(normalized);
		identity.setCreatedAt(now);
		identity.setUpdatedAt(now);
		federatedIdentityMapper.insert(identity);

		return LinkResult.linked(identity, normalized, user, tenant, membership == null, grantedRoles, grantedApps);
	}

	/** 真实邮箱：非空、含 @，且不是新建用户时生成的占位邮箱（…@fxiaoke.local）。 */
	static boolean isRealEmail(String email) {
		String normalized = EmailNormalizer.normalize(email);
		if (normalized == null) {
			return false;
		}
		int at = normalized.indexOf('@');
		return at > 0 && at < normalized.length() - 1 && !normalized.endsWith(PLACEHOLDER_EMAIL_SUFFIX);
	}

	public enum LinkOutcome { LINKED, NO_MATCH, REJECTED }

	public enum LinkRejectReason { AMBIGUOUS_EMAIL, USER_DISABLED, OTHER_IDENTITY, MEMBERSHIP_DISABLED, SYSTEM_ACCOUNT }

	/**
	 * 绑定结果。除前 6 个字段外，其余字段只为日志服务：规范化后的邮箱、匹配到的 IAM 用户（多个时见 matches）、
	 * 默认租户、默认租户成员状态、是否新建成员、实际授予的默认角色/应用、已绑定的其他纷享 openUserId。
	 */
	public record LinkResult(LinkOutcome outcome, FederatedIdentity identity, UUID tenantId, UUID userId,
			LinkRejectReason reason, String message, String normalizedEmail, User matchedUser, List<User> matches,
			Tenant tenant, String membershipStatus, boolean membershipCreated, List<String> grantedRoles,
			List<String> grantedApps, String otherFxiaokeSubject) {

		public LinkResult(LinkOutcome outcome, FederatedIdentity identity, UUID tenantId, UUID userId,
				LinkRejectReason reason, String message) {
			this(outcome, identity, tenantId, userId, reason, message, null, null, List.of(), null, null, false,
					List.of(), List.of(), null);
		}

		static LinkResult linked(FederatedIdentity identity, String normalizedEmail, User user, Tenant tenant,
				boolean membershipCreated, List<String> grantedRoles, List<String> grantedApps) {
			return new LinkResult(LinkOutcome.LINKED, identity, tenant.getId(), identity.getUserId(), null, null,
					normalizedEmail, user, List.of(user), tenant, "ACTIVE", membershipCreated, grantedRoles,
					grantedApps, null);
		}

		static LinkResult noMatch(String normalizedEmail) {
			return new LinkResult(LinkOutcome.NO_MATCH, null, null, null, null, null, normalizedEmail, null,
					List.of(), null, null, false, List.of(), List.of(), null);
		}

		static LinkResult rejected(LinkRejectReason reason, String message, String normalizedEmail, User user,
				List<User> matches, Tenant tenant, String membershipStatus, String otherFxiaokeSubject) {
			return new LinkResult(LinkOutcome.REJECTED, null, tenant == null ? null : tenant.getId(),
					user == null ? null : user.getId(), reason, message, normalizedEmail, user,
					matches == null ? List.of() : List.copyOf(matches), tenant, membershipStatus, false,
					List.of(), List.of(), otherFxiaokeSubject);
		}
	}

	private Tenant requireDefaultTenant(String openUserId, String displayName, String email) {
		return requireDefaultTenant(openUserId, displayName, email, "auto-provision", "cannot create IAM user");
	}

	private Tenant requireDefaultTenant(String openUserId, String displayName, String email, String step,
			String consequence) {
		String tenantCode = fxiaokeProperties.getDefaultTenantCode();
		if (!StringUtils.hasText(tenantCode)) {
			log.warn("Fxiaoke SSO first login failed at {}: default tenant is not configured "
					+ "(IAM_FXIAOKE_DEFAULT_TENANT_CODE is empty), {} for fxiaoke employee "
					+ "(openUserId={}, name={}, email={})", step, consequence, openUserId, displayName, email);
			throw BusinessException.ssoFailed("未配置默认租户 IAM_FXIAOKE_DEFAULT_TENANT_CODE");
		}
		Tenant tenant = tenantMapper.findByCode(tenantCode.trim());
		if (tenant == null || !"ACTIVE".equals(tenant.getStatus())) {
			log.warn("Fxiaoke SSO first login failed at {}: default tenant code={} {} (tenantId={}, "
					+ "status={}), {} for fxiaoke employee (openUserId={}, name={}, email={})",
					step, tenantCode, tenant == null ? "does not exist" : "is not ACTIVE",
					tenant == null ? null : tenant.getId(), tenant == null ? null : tenant.getStatus(),
					consequence, openUserId, displayName, email);
			throw BusinessException.ssoFailed("默认租户不存在或已停用: " + tenantCode);
		}
		return tenant;
	}

	private List<String> assignDefaultRoles(Tenant tenant, User user, String openUserId) {
		UUID tenantId = tenant.getId();
		UUID userId = user.getId();
		List<String> granted = new ArrayList<>();
		for (String entry : fxiaokeProperties.resolveDefaultRoleCodes()) {
			// "appCode:roleCode" = 应用角色；不带冒号 = 租户级角色（原含义）
			int colon = entry.indexOf(':');
			String appCode = colon > 0 ? entry.substring(0, colon).trim() : null;
			String roleCode = colon > 0 ? entry.substring(colon + 1).trim() : entry;
			Role role;
			if (appCode == null) {
				role = roleMapper.findByTenantIdAndCode(tenantId, roleCode);
			}
			else {
				App app = appMapper.findByTenantIdAndCode(tenantId, appCode);
				role = app == null ? null : roleMapper.findByTenantIdAndAppIdAndCode(tenantId, app.getId(), roleCode);
			}
			if (role == null) {
				log.warn("Fxiaoke SSO first login: default role not granted to IAM user (userId={}, email={}, "
						+ "openUserId={}) because role {} does not exist in tenant (code={}, id={}); "
						+ "check IAM_FXIAOKE_DEFAULT_ROLE_CODES",
						userId, user.getEmail(), openUserId,
						appCode == null ? "code=" + roleCode : "app=" + appCode + " code=" + roleCode,
						tenant.getCode(), tenantId);
				continue;
			}
			grantIfAbsent(tenantId, userId, role);
			granted.add(entry);
		}
		return granted;
	}

	/** 已有同一绑定时不重复插入。 */
	private void grantIfAbsent(UUID tenantId, UUID userId, Role role) {
		if (userRoleMapper.findByTenantIdAndUserIdAndRoleId(tenantId, userId, role.getId()) != null) {
			return;
		}
		UserRole userRole = new UserRole();
		userRole.setTenantId(tenantId);
		userRole.setUserId(userId);
		userRole.setRoleId(role.getId());
		userRole.setGrantedAt(OffsetDateTime.now());
		userRoleMapper.insert(userRole);
	}

	/**
	 * 应用第一次开通时授予 {@code iam.app-default-roles.<app>}（入场券 user + 配置的角色）；未配置时不授予（保持原行为）。
	 * 返回实际授予的 {@code appCode:roleCode}。
	 */
	private List<String> grantAppDefaultRoles(Tenant tenant, User user, App app, String appCode, String openUserId) {
		List<String> granted = new ArrayList<>();
		for (String roleCode : appDefaultRoles.forNewAssignment(appCode)) {
			Role role = roleMapper.findByTenantIdAndAppIdAndCode(tenant.getId(), app.getId(), roleCode);
			if (role == null) {
				log.warn("Fxiaoke SSO first login: app default role not granted to IAM user (userId={}, email={}, "
						+ "openUserId={}) because role code={} does not exist in app={} of tenant (code={}, id={}); "
						+ "check IAM_APP_DEFAULT_ROLES_{}",
						user.getId(), user.getEmail(), openUserId, roleCode, appCode, tenant.getCode(),
						tenant.getId(), appCode.toUpperCase(java.util.Locale.ROOT));
				continue;
			}
			grantIfAbsent(tenant.getId(), user.getId(), role);
			granted.add(appCode + ":" + roleCode);
		}
		return granted;
	}

	private List<String> assignDefaultApps(Tenant tenant, User user, String openUserId) {
		UUID tenantId = tenant.getId();
		UUID userId = user.getId();
		List<String> granted = new ArrayList<>();
		for (String appCode : fxiaokeProperties.resolveDefaultAppCodes()) {
			App app = appMapper.findByTenantIdAndCode(tenantId, appCode);
			if (app == null || !Boolean.TRUE.equals(app.getEnabled())) {
				log.warn("Fxiaoke SSO first login: default app not assigned to IAM user (userId={}, email={}, "
						+ "openUserId={}) because app code={} {} in tenant (code={}, id={}); "
						+ "check IAM_FXIAOKE_DEFAULT_APP_CODES",
						userId, user.getEmail(), openUserId, appCode,
						app == null ? "does not exist" : "is disabled", tenant.getCode(), tenantId);
				continue;
			}
			if (userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(tenantId, userId, app.getId()) != null) {
				granted.add(appCode);
				continue;
			}
			UserAppAssignment assignment = new UserAppAssignment();
			assignment.setTenantId(tenantId);
			assignment.setUserId(userId);
			assignment.setAppId(app.getId());
			userAppAssignmentMapper.insert(assignment);
			principalLiveCache.invalidateProductAccess(tenantId, userId, appCode);
			granted.add(appCode);
			List<String> defaultRoles = grantAppDefaultRoles(tenant, user, app, appCode, openUserId);
			if (!defaultRoles.isEmpty()) {
				log.info("Fxiaoke SSO first login: app {} newly assigned to IAM user (userId={}, email={}, openUserId={}) "
						+ "with default roles {} in tenant (code={}, id={})",
						appCode, userId, user.getEmail(), openUserId, defaultRoles, tenant.getCode(), tenantId);
			}
		}
		return granted;
	}

	private static String fitName(String name) {
		return name.length() <= MAX_NAME_LEN ? name : name.substring(0, MAX_NAME_LEN);
	}

	private static String placeholderDisplayName(String openUserId) {
		String name = "纷享用户-" + openUserId;
		if (name.length() <= MAX_NAME_LEN) {
			return name;
		}
		return "纷享用户-" + sha256Hex(openUserId);
	}

	private static String placeholderEmail(String openUserId) {
		String suffix = PLACEHOLDER_EMAIL_SUFFIX;
		if (openUserId.length() + suffix.length() <= MAX_NAME_LEN) {
			return openUserId + suffix;
		}
		return sha256Hex(openUserId) + suffix;
	}

	private static String sha256Hex(String input) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
			StringBuilder sb = new StringBuilder(digest.length * 2);
			for (byte b : digest) {
				sb.append(Character.forDigit((b >> 4) & 0xF, 16));
				sb.append(Character.forDigit(b & 0xF, 16));
			}
			return sb.toString();
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 unavailable", ex);
		}
	}
}
