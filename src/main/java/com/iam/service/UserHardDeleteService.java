package com.iam.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.common.BusinessException;
import com.iam.config.IamProperties;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserExternalId;
import com.iam.domain.UserTypes;
import com.iam.dto.UserRoleBindingResponse;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserExternalIdMapper;
import com.iam.mapper.UserHardDeleteMapper;
import com.iam.mapper.UserMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 测试用「物理删除用户」：把一个 IAM 用户及其在 IAM 里的全部记录删掉，便于重走「外部账号首登 → 自动建号 → 授权」流程。
 * <ul>
 *   <li>开关 {@code iam.user-hard-delete-enabled}（{@code IAM_USER_HARD_DELETE_ENABLED}），默认关闭；关闭时 404。</li>
 *   <li>只有平台超管；必须回填目标邮箱确认；不能删自己、系统账号、最后一个有效平台超管（见 {@link PrivilegedAccountGuard}）。</li>
 *   <li>删除：所有租户成员身份、所有应用的角色与开通、部门、钉钉/纷享绑定、外部 ID、密码、
 *       refresh token、授权码、本人的 Agent API Key、验证码，最后删 users 行。</li>
 *   <li>保留：审计（admin_audit_logs / audit_events）只把指向该用户的 user_id 置空；角色 created_by 由外键置空；
 *       Agent Key 的 created_by、部门负责人、钉钉导入记录里的 user_id 置空。</li>
 *   <li>只动 IAM 库，不碰其他业务库。</li>
 * </ul>
 * 与原有 service 分开，开关关掉即完全不生效；不改任何原有接口行为。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserHardDeleteService {

	static final String OP = "user.hardDelete";

	private final IamProperties iamProperties;
	private final PlatformAdminAuthorization authorization;
	private final PrivilegedAccountGuard privilegedAccountGuard;
	private final UserMapper userMapper;
	private final RoleMapper roleMapper;
	private final TenantMembershipMapper tenantMembershipMapper;
	private final UserAppAssignmentMapper userAppAssignmentMapper;
	private final UserExternalIdMapper userExternalIdMapper;
	private final FederatedIdentityMapper federatedIdentityMapper;
	private final UserHardDeleteMapper userHardDeleteMapper;
	private final AdminAuditService adminAuditService;
	private final AuditService auditService;
	private final PrincipalLiveCache principalLiveCache;
	private final ObjectMapper objectMapper;

	public boolean isEnabled() {
		return iamProperties.isUserHardDeleteEnabled();
	}

	/**
	 * @param userId       要删除的用户
	 * @param confirmEmail 操作人回填的目标邮箱（忽略首尾空格与大小写后必须一致）
	 * @return 各表删除 / 置空的行数
	 */
	@Transactional
	public Map<String, Integer> hardDelete(UUID userId, String confirmEmail) {
		UUID operator = AuthContext.getUserId();
		UUID operatorTenant = AuthContext.getTenantId();
		if (!isEnabled()) {
			fail(operator, operatorTenant, userId, null, "feature-flag", "IAM_USER_HARD_DELETE_ENABLED 未打开");
			throw BusinessException.notFound("Not found");
		}
		if (!authorization.isPlatformAdmin()) {
			fail(operator, operatorTenant, userId, null, "platform-admin-check", "操作人不是平台超级管理员");
			throw BusinessException.forbidden("只有平台超级管理员才能删除用户");
		}
		User target = userMapper.findById(userId);
		if (target == null) {
			fail(operator, operatorTenant, userId, null, "load-target", "用户不存在");
			throw BusinessException.notFound("User not found");
		}
		if (!emailMatches(target.getEmail(), confirmEmail)) {
			fail(operator, operatorTenant, userId, target.getEmail(), "confirm-email",
					"确认邮箱与目标用户邮箱不一致: input=" + confirmEmail);
			throw BusinessException.badRequest("确认邮箱与该用户邮箱不一致，未删除");
		}
		privilegedAccountGuard.checkHardDelete(target);

		Map<String, Object> before = snapshot(target);
		Map<String, Integer> counts = new LinkedHashMap<>();
		UUID id = target.getId();
		counts.put("user_roles", userHardDeleteMapper.deleteUserRoles(id));
		counts.put("user_app_assignments", userHardDeleteMapper.deleteUserAppAssignments(id));
		counts.put("user_org_memberships", userHardDeleteMapper.deleteUserOrgMemberships(id));
		counts.put("tenant_memberships", userHardDeleteMapper.deleteTenantMemberships(id));
		counts.put("credentials", userHardDeleteMapper.deleteCredentials(id));
		counts.put("federated_identities", userHardDeleteMapper.deleteFederatedIdentities(id));
		counts.put("user_external_ids", userHardDeleteMapper.deleteUserExternalIds(id));
		counts.put("refresh_tokens", userHardDeleteMapper.deleteRefreshTokens(id));
		counts.put("authorization_codes", userHardDeleteMapper.deleteAuthorizationCodes(id));
		counts.put("agent_api_keys", userHardDeleteMapper.deleteAgentApiKeysOwnedBy(id));
		counts.put("agent_api_keys.created_by_cleared", userHardDeleteMapper.clearAgentApiKeysCreatedBy(id));
		counts.put("agents.user_refs_cleared", userHardDeleteMapper.clearAgentsUserRefs(id));
		counts.put("org_units.leader_cleared", userHardDeleteMapper.clearOrgUnitLeader(id));
		counts.put("dingtalk_org_import_members.user_cleared", userHardDeleteMapper.clearDingTalkImportMemberUser(id));
		counts.put("email_verification_codes", StringUtils.hasText(target.getEmail())
				? userHardDeleteMapper.deleteEmailVerificationCodes(target.getEmail()) : 0);
		counts.put("admin_audit_logs.actor_cleared", userHardDeleteMapper.clearAdminAuditLogActor(id));
		counts.put("audit_events.actor_cleared", userHardDeleteMapper.clearAuditEventActor(id));
		int deleted = userHardDeleteMapper.deleteUser(id);
		counts.put("users", deleted);
		if (deleted != 1) {
			fail(operator, operatorTenant, id, target.getEmail(), "delete-user-row", "users 行删除数为 " + deleted);
			throw BusinessException.notFound("User not found");
		}
		principalLiveCache.invalidateUser(id);

		Map<String, Object> after = AdminAuditService.snapshot("deleted", true, "rows", counts);
		adminAuditService.record("users", id, AdminAuditService.DELETE, before, after);
		auditService.record(AuditService.USER_HARD_DELETED, operatorTenant, operator, true,
				toJson(Map.of("userId", id.toString(), "email", Objects.toString(target.getEmail(), ""),
						"username", Objects.toString(target.getUsername(), ""), "rows", counts)));
		log.info("user hard deleted: op={} operator={} tenantId={} targetUserId={} targetEmail={} targetUsername={} "
				+ "targetTenants={} result=success rows={}", OP, operator, operatorTenant, id, target.getEmail(),
				target.getUsername(), before.get("tenantIds"), counts);
		return counts;
	}

	private Map<String, Object> snapshot(User target) {
		UUID id = target.getId();
		List<UUID> tenantIds = tenantMembershipMapper.findByUserId(id).stream()
				.map(TenantMembership::getTenantId).toList();
		List<String> roles = safe(roleMapper.findBindingsByUserId(id)).stream()
				.map(UserHardDeleteService::describeBinding).toList();
		List<String> apps = safe(userAppAssignmentMapper.findAssignedAppDetailsByUserId(id)).stream()
				.map(a -> a.getAppCode()).distinct().toList();
		List<String> external = safe(userExternalIdMapper.findByUserId(id)).stream()
				.map(UserExternalId::getSystem).toList();
		List<String> federated = safe(federatedIdentityMapper.findByUserId(id)).stream()
				.map(FederatedIdentity::getProvider).toList();
		return AdminAuditService.snapshot(
				"id", id,
				"email", target.getEmail(),
				"username", target.getUsername(),
				"displayName", target.getDisplayName(),
				"phone", target.getPhone(),
				"status", target.getStatus(),
				"userType", UserTypes.normalize(target.getUserType()),
				"tenantIds", tenantIds,
				"roles", roles,
				"apps", apps,
				"externalIds", external,
				"federatedIdentities", federated);
	}

	private static String describeBinding(UserRoleBindingResponse b) {
		return b.getTenantId() + ":" + (b.getAppCode() == null ? "-" : b.getAppCode()) + ":" + b.getRoleCode();
	}

	private static <T> List<T> safe(List<T> list) {
		return list == null ? List.of() : list;
	}

	static boolean emailMatches(String actual, String confirm) {
		if (!StringUtils.hasText(actual) || !StringUtils.hasText(confirm)) {
			return false;
		}
		return actual.trim().toLowerCase(Locale.ROOT).equals(confirm.trim().toLowerCase(Locale.ROOT));
	}

	private void fail(UUID operator, UUID tenantId, UUID targetId, String targetEmail, String step, String reason) {
		log.warn("user hard delete refused: op={} step={} operator={} tenantId={} targetUserId={} targetEmail={} reason={}",
				OP, step, operator, tenantId, targetId, targetEmail, reason);
	}

	private String toJson(Object value) {
		try {
			return objectMapper.writeValueAsString(value);
		}
		catch (JsonProcessingException ex) {
			return null;
		}
	}
}
