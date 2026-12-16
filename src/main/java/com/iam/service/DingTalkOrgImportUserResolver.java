package com.iam.service;

import com.iam.client.DingTalkClient;
import com.iam.common.EmailNormalizer;
import com.iam.domain.DingTalkMirrorUser;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserTypes;
import com.iam.dto.UserCreateRequest;
import com.iam.dto.UserResponse;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.AuthContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 钉钉员工 → IAM 用户：先按 unionId（federated_identities DINGTALK），再按邮箱 / 企业邮箱匹配已有用户；
 * 没有就用管理员给的初始密码新建（只开账号：不分配应用、不授予角色、不发任何邮件）。
 * 调用方须在事务内调用；本类不抛业务异常，匹配/新建失败都以 {@link Outcome#skipped} 返回原因，避免整批回滚。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DingTalkOrgImportUserResolver {

	public static final String LINKED = "LINKED";
	public static final String CREATED = "CREATED";
	public static final String SKIPPED = "SKIPPED";

	private final UserMapper userMapper;
	private final FederatedIdentityMapper federatedIdentityMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final UserAdminService userAdminService;
	private final AdminAuditService adminAuditService;

	/**
	 * @param initialPassword 为空时不新建用户（找不到已有用户则跳过）
	 */
	public Outcome resolve(UUID tenantId, String tenantCode, DingTalkMirrorUser ding, String initialPassword) {
		String who = describe(ding);
		User user = null;
		String via = null;
		if (StringUtils.hasText(ding.getUnionId())) {
			FederatedIdentity identity = federatedIdentityMapper.findByProviderAndSubject(DingTalkClient.PROVIDER,
					ding.getUnionId());
			if (identity != null) {
				user = userMapper.findById(identity.getUserId());
				via = "unionId";
			}
		}
		if (user == null) {
			for (String email : candidateEmails(ding)) {
				List<User> matches = userMapper.findAllByEmailIgnoreCase(email);
				if (matches != null && matches.size() > 1) {
					return fail(tenantId, tenantCode, who, "match-iam-user-by-email",
							"邮箱 " + email + " 对应多个 IAM 用户，请先在「用户与授权」处理重复账号");
				}
				if (matches != null && matches.size() == 1) {
					user = matches.get(0);
					via = "email=" + email;
					break;
				}
			}
		}
		if (user != null) {
			return linkExisting(tenantId, tenantCode, ding, user, via, who);
		}
		return createNew(tenantId, tenantCode, ding, initialPassword, who);
	}

	private Outcome linkExisting(UUID tenantId, String tenantCode, DingTalkMirrorUser ding, User user, String via,
			String who) {
		if (UserTypes.isSystem(user)) {
			return fail(tenantId, tenantCode, who, "check-iam-user-type",
					"IAM 用户 " + (user.getUsername() != null ? user.getUsername() : user.getEmail())
							+ " 是系统账号，不参与钉钉导入（不加租户成员、不绑定钉钉身份）");
		}
		if (!"ACTIVE".equals(user.getStatus())) {
			return fail(tenantId, tenantCode, who, "check-iam-user-status",
					"IAM 用户 " + user.getEmail() + " 状态为 " + user.getStatus() + "，不自动启用");
		}
		TenantMembership tm = tenantMembershipMapper.findByTenantIdAndUserId(tenantId, user.getId());
		if (tm != null && !"ACTIVE".equals(tm.getStatus())) {
			return fail(tenantId, tenantCode, who, "check-tenant-membership",
					"IAM 用户 " + user.getEmail() + " 在租户 " + tenantCode + " 的成员状态为 " + tm.getStatus() + "，不自动启用");
		}
		boolean tenantMembershipAdded = false;
		if (tm == null) {
			TenantMembership membership = new TenantMembership();
			membership.setTenantId(tenantId);
			membership.setUserId(user.getId());
			membership.setIsPrimary(tenantMembershipMapper.countByUserId(user.getId()) == 0);
			membership.setStatus("ACTIVE");
			tenantMembershipMapper.insert(membership);
			adminAuditService.record("tenant_memberships", user.getId(), AdminAuditService.CREATE, null,
					AdminAuditService.snapshot("userId", user.getId(), "username", user.getUsername(),
							"tenantId", tenantId, "isPrimary", membership.getIsPrimary(), "status", "ACTIVE",
							"source", "dingtalk-org-import"));
			tenantMembershipAdded = true;
		}
		boolean identityBound = bindIdentityIfFree(tenantId, tenantCode, ding, user.getId(), user.getEmail());
		log.info("DingTalk org import linked IAM user: operator={} tenant={}({}) dingUserid={} name={} iamUserId={} "
						+ "email={} via {} tenantMembershipAdded={} dingTalkIdentityBound={}",
				AuthContext.getUserId(), tenantCode, tenantId, ding.getDingUserid(), ding.getName(), user.getId(),
				user.getEmail(), via, tenantMembershipAdded, identityBound);
		return new Outcome(user.getId(), LINKED, null, user.getEmail(), user.getDisplayName());
	}

	private Outcome createNew(UUID tenantId, String tenantCode, DingTalkMirrorUser ding, String initialPassword,
			String who) {
		List<String> emails = candidateEmails(ding);
		if (emails.isEmpty()) {
			return fail(tenantId, tenantCode, who, "create-iam-user", "钉钉里没有邮箱，也没有已绑定的 IAM 账号，无法新建");
		}
		if (!StringUtils.hasText(initialPassword)) {
			return fail(tenantId, tenantCode, who, "create-iam-user", "IAM 里没有此人，且未填写初始密码，未新建");
		}
		String email = emails.get(0);
		if (userMapper.findByUsername(email) != null) {
			return fail(tenantId, tenantCode, who, "create-iam-user",
					"用户名 " + email + " 已被其他账号占用（邮箱不同），请人工处理");
		}
		UserCreateRequest request = new UserCreateRequest();
		request.setEmail(email);
		request.setDisplayName(StringUtils.hasText(ding.getName()) ? ding.getName().trim() : email);
		request.setTenantId(tenantId);
		request.setInitialPassword(initialPassword);
		request.setRoleCodes(null);
		UserResponse created = userAdminService.create(request);
		boolean identityBound = bindIdentityIfFree(tenantId, tenantCode, ding, created.getId(), email);
		// 不发激活/通知邮件：初始密码由管理员线下告知；非生产环境本来就禁止对外发信
		log.info("DingTalk org import created IAM user: operator={} tenant={}({}) dingUserid={} name={} iamUserId={} "
						+ "email={} initialPasswordSet=true emailSent=false apps=none roles=none dingTalkIdentityBound={}",
				AuthContext.getUserId(), tenantCode, tenantId, ding.getDingUserid(), ding.getName(), created.getId(),
				email, identityBound);
		return new Outcome(created.getId(), CREATED, null, email, request.getDisplayName());
	}

	/** unionId 没被别人占用、该用户也还没绑钉钉时补一条 DINGTALK 身份（便于钉钉扫码登录）；否则不动。 */
	private boolean bindIdentityIfFree(UUID tenantId, String tenantCode, DingTalkMirrorUser ding, UUID userId,
			String email) {
		if (!StringUtils.hasText(ding.getUnionId())) {
			return false;
		}
		FederatedIdentity occupied = federatedIdentityMapper.findByProviderAndSubject(DingTalkClient.PROVIDER,
				ding.getUnionId());
		if (occupied != null) {
			if (!userId.equals(occupied.getUserId())) {
				log.warn("DingTalk org import skipped identity binding: operator={} tenant={}({}) dingUserid={} name={} "
								+ "iamUserId={} step=bind-dingtalk-identity reason=unionId already bound to IAM user {}",
						AuthContext.getUserId(), tenantCode, tenantId, ding.getDingUserid(), ding.getName(), userId,
						occupied.getUserId());
			}
			return false;
		}
		boolean hasDingTalk = federatedIdentityMapper.findByUserId(userId).stream()
				.anyMatch(i -> DingTalkClient.PROVIDER.equals(i.getProvider()));
		if (hasDingTalk) {
			log.info("DingTalk org import kept existing DingTalk identity: tenant={}({}) iamUserId={} dingUserid={} "
							+ "(user already bound to another unionId)", tenantCode, tenantId, userId, ding.getDingUserid());
			return false;
		}
		FederatedIdentity identity = new FederatedIdentity();
		identity.setId(UUID.randomUUID());
		identity.setUserId(userId);
		identity.setProvider(DingTalkClient.PROVIDER);
		identity.setSubject(ding.getUnionId());
		identity.setEmail(EmailNormalizer.normalize(email));
		identity.setProfileSnapshot("{}");
		identity.setCreatedAt(OffsetDateTime.now());
		identity.setUpdatedAt(OffsetDateTime.now());
		federatedIdentityMapper.insert(identity);
		adminAuditService.record("federated_identities", identity.getId(), AdminAuditService.CREATE, null,
				AdminAuditService.snapshot("userId", userId, "provider", DingTalkClient.PROVIDER,
						"subject", ding.getUnionId(), "email", identity.getEmail(), "source", "dingtalk-org-import"));
		return true;
	}

	private Outcome fail(UUID tenantId, String tenantCode, String who, String step, String reason) {
		log.warn("DingTalk org import skipped user: operator={} tenant={}({}) {} step={} reason={}",
				AuthContext.getUserId(), tenantCode, tenantId, who, step, reason);
		return new Outcome(null, SKIPPED, reason, null, null);
	}

	static List<String> candidateEmails(DingTalkMirrorUser ding) {
		Set<String> out = new LinkedHashSet<>();
		for (String raw : new String[] { ding.getEmail(), ding.getOrgEmail() }) {
			if (StringUtils.hasText(raw) && raw.contains("@")) {
				out.add(EmailNormalizer.normalize(raw));
			}
		}
		return new ArrayList<>(out);
	}

	private static String describe(DingTalkMirrorUser ding) {
		return "dingUserid=" + ding.getDingUserid() + " name=" + ding.getName() + " unionId=" + ding.getUnionId()
				+ " email=" + ding.getEmail() + " orgEmail=" + ding.getOrgEmail();
	}

	/** userId 为空表示跳过，reason 为中文原因。 */
	public record Outcome(UUID userId, String action, String reason, String email, String displayName) {

		public boolean skipped() {
			return userId == null;
		}
	}
}
