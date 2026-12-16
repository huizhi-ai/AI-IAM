package com.iam.service;

import com.iam.common.ErrorCodes;
import com.iam.config.PostgresAdvisoryLock;
import com.iam.domain.Role;
import com.iam.domain.User;
import com.iam.domain.UserTypes;
import com.iam.mapper.UserRoleMapper;
import com.iam.security.AuthContext;
import com.iam.security.PlatformAdminAuthorization;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.UUID;

/**
 * 超管 / 系统账号保护规则，集中在一处，供用户管理、钉钉绑定等写接口在写库前调用：
 * <ol>
 *   <li>目标用户持有 platform.admin 时，停用 / 启用、改资料、移除其 platform.admin 都必须由平台超管操作
 *       （tenant.admin 不能再停用或修改超管）；</li>
 *   <li>不能移除或停用最后一个有效平台超管（加咨询锁串行化，防止两人同时互相降权）；</li>
 *   <li>不能自我降权（移除自己的 platform.admin / tenant.admin）或停用自己；</li>
 *   <li>非真人系统账号（user_type = SYSTEM）不能停用、不能移除其 platform.admin、不能改用户名、不能绑定钉钉身份、不能删除。</li>
 *   <li>测试用物理删除：只有平台超管能删，不能删自己、系统账号或最后一个有效平台超管。</li>
 * </ol>
 * 拒绝时统一经 {@link AdminRefusals} 打 warn 日志（谁、哪个租户、什么操作、哪一步、为什么）并返回可直接展示的中文原因。
 */
@Component
@RequiredArgsConstructor
public class PrivilegedAccountGuard {

	static final String OP_USER_STATUS = "user.status";
	static final String OP_USER_UPDATE = "user.update";
	static final String OP_USER_PASSWORD = "user.password";
	static final String OP_USER_ROLE_REMOVE = "user.role.remove";
	static final String OP_DINGTALK_BIND = "user.dingtalk.bind";
	static final String OP_USER_HARD_DELETE = "user.hardDelete";

	private final PlatformAdminAuthorization authorization;
	private final UserRoleMapper userRoleMapper;
	private final PostgresAdvisoryLock advisoryLock;

	/** 停用 / 启用用户前调用。newStatus 已校验合法。 */
	public void checkStatusChange(User target, String newStatus) {
		String targetDesc = describe(target);
		boolean disabling = !"ACTIVE".equals(newStatus);
		if (disabling && UserTypes.isSystem(target)) {
			throw AdminRefusals.refuse(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED, OP_USER_STATUS, "system-account-check", null,
					targetDesc, label(target) + " 是系统账号，不能停用");
		}
		if (disabling && isSelf(target)) {
			throw AdminRefusals.refuse(ErrorCodes.SELF_PROTECTION, OP_USER_STATUS, "self-check", null, targetDesc,
					"不能停用自己的账号");
		}
		boolean targetIsPlatformAdmin = authorization.isUserPlatformAdmin(target.getId());
		if (!targetIsPlatformAdmin) {
			return;
		}
		requirePlatformAdminOperator(OP_USER_STATUS, targetDesc,
				label(target) + " 是平台超级管理员，只有平台超级管理员才能停用或启用他");
		if (disabling && "ACTIVE".equals(target.getStatus())) {
			requireAnotherActivePlatformAdmin(OP_USER_STATUS, target, targetDesc,
					"不能停用最后一个有效的平台超级管理员 " + label(target) + "，请先为其他账号授予 platform.admin");
		}
	}

	/** 修改用户资料前调用。usernameChanging 为 true 表示请求会改用户名。 */
	public void checkProfileUpdate(User target, boolean usernameChanging) {
		String targetDesc = describe(target);
		if (usernameChanging && UserTypes.isSystem(target)) {
			throw AdminRefusals.refuse(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED, OP_USER_UPDATE, "system-account-check", null,
					targetDesc, label(target) + " 是系统账号，用户名由部署配置决定，不能在管理台修改");
		}
		if (authorization.isUserPlatformAdmin(target.getId())) {
			requirePlatformAdminOperator(OP_USER_UPDATE, targetDesc,
					label(target) + " 是平台超级管理员，只有平台超级管理员才能修改他的资料");
		}
	}

	/** 管理员重置他人密码前调用（接口本身已要求平台超管，这里再兜一次底）。 */
	public void checkPasswordReset(User target) {
		if (authorization.isUserPlatformAdmin(target.getId())) {
			requirePlatformAdminOperator(OP_USER_PASSWORD, describe(target),
					label(target) + " 是平台超级管理员，只有平台超级管理员才能重置他的密码");
		}
	}

	/** 从用户身上移除角色前调用（role 已解析，属于 tenantId）。 */
	public void checkRoleRemoval(User target, UUID tenantId, Role role) {
		if (role == null || role.getAppId() != null) {
			return;
		}
		String targetDesc = describe(target) + " role=" + role.getCode();
		if (PlatformAdminAuthorization.isPlatformAdminCode(role.getCode())) {
			requirePlatformAdminOperator(OP_USER_ROLE_REMOVE, targetDesc,
					"只有平台超级管理员才能移除 platform.admin");
			if (UserTypes.isSystem(target)) {
				throw AdminRefusals.refuse(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED, OP_USER_ROLE_REMOVE,
						"system-account-check", tenantId, targetDesc,
						label(target) + " 是系统账号，不能移除它的 platform.admin");
			}
			if (isSelf(target)) {
				throw AdminRefusals.refuse(ErrorCodes.SELF_PROTECTION, OP_USER_ROLE_REMOVE, "self-check", tenantId,
						targetDesc, "不能移除自己的 platform.admin，请让其他平台超级管理员操作");
			}
			if (authorization.isUserPlatformAdmin(target.getId()) && "ACTIVE".equals(target.getStatus())) {
				requireAnotherActivePlatformAdmin(OP_USER_ROLE_REMOVE, target, targetDesc,
						"不能移除最后一个有效平台超级管理员 " + label(target) + " 的 platform.admin，请先为其他账号授予");
			}
			return;
		}
		if (PlatformAdminAuthorization.isTenantAdminCode(role.getCode()) && isSelf(target)) {
			throw AdminRefusals.refuse(ErrorCodes.SELF_PROTECTION, OP_USER_ROLE_REMOVE, "self-check", tenantId,
					targetDesc, "不能移除自己的 tenant.admin，请让其他管理员操作");
		}
	}

	/**
	 * 测试用物理删除用户前调用：只有平台超管能删；不能删系统账号、不能删自己、不能删最后一个有效平台超管。
	 */
	public void checkHardDelete(User target) {
		String targetDesc = describe(target);
		requirePlatformAdminOperator(OP_USER_HARD_DELETE, targetDesc, "只有平台超级管理员才能删除用户");
		if (UserTypes.isSystem(target)) {
			throw AdminRefusals.refuse(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED, OP_USER_HARD_DELETE, "system-account-check",
					null, targetDesc, label(target) + " 是系统账号，不能删除");
		}
		if (isSelf(target)) {
			throw AdminRefusals.refuse(ErrorCodes.SELF_PROTECTION, OP_USER_HARD_DELETE, "self-check", null, targetDesc,
					"不能删除自己的账号");
		}
		if (authorization.isUserPlatformAdmin(target.getId())) {
			requireAnotherActivePlatformAdmin(OP_USER_HARD_DELETE, target, targetDesc,
					"不能删除最后一个有效的平台超级管理员 " + label(target) + "，请先为其他账号授予 platform.admin");
		}
	}

	/** 系统账号不允许绑定钉钉身份等外部身份。 */
	public void checkExternalIdentityBinding(User target, String provider) {
		if (UserTypes.isSystem(target)) {
			throw AdminRefusals.refuse(ErrorCodes.SYSTEM_ACCOUNT_PROTECTED, OP_DINGTALK_BIND, "system-account-check",
					null, describe(target) + " provider=" + provider,
					label(target) + " 是系统账号，只能用用户名和密码登录，不能绑定" + provider + "身份");
		}
	}

	private void requirePlatformAdminOperator(String op, String targetDesc, String reason) {
		if (!authorization.isPlatformAdmin()) {
			throw AdminRefusals.refuse(ErrorCodes.FORBIDDEN, op, "platform-admin-check", null, targetDesc, reason);
		}
	}

	private void requireAnotherActivePlatformAdmin(String op, User target, String targetDesc, String reason) {
		advisoryLock.lockXact(PostgresAdvisoryLock.LOCK_PLATFORM_ADMIN_GUARD);
		long others = userRoleMapper.countActivePlatformAdminsExcluding(
				PlatformAdminAuthorization.PLATFORM_TENANT_CODE, PlatformAdminAuthorization.ROLE_PLATFORM_ADMIN,
				target.getId());
		if (others <= 0) {
			throw AdminRefusals.refuse(ErrorCodes.LAST_PLATFORM_ADMIN, op, "last-platform-admin-check", null,
					targetDesc, reason);
		}
	}

	private static boolean isSelf(User target) {
		UUID operator = AuthContext.getUserId();
		return operator != null && target != null && operator.equals(target.getId());
	}

	static String describe(User user) {
		if (user == null) {
			return "user:<null>";
		}
		return "user:" + user.getId() + " username=" + user.getUsername() + " email=" + user.getEmail()
				+ " userType=" + UserTypes.normalize(user.getUserType());
	}

	static String label(User user) {
		if (user == null) {
			return "该用户";
		}
		if (StringUtils.hasText(user.getDisplayName())) {
			return "「" + user.getDisplayName() + "」";
		}
		if (StringUtils.hasText(user.getUsername())) {
			return "「" + user.getUsername() + "」";
		}
		return "「" + user.getEmail() + "」";
	}
}
