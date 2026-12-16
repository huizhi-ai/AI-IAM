package com.iam.service;

import com.iam.domain.Role;

import java.util.List;
import java.util.UUID;

/**
 * 委托成员管理中「负责人」比较：在 dataScope 之上增加本应用 admin 角色档位。
 * 持有本应用 {@code admin} 的人比同范围（例如都是 TENANT）的其他负责人高一档，
 * 因此可以改总负责人，总负责人改不了 admin，admin 之间仍算同级。
 * 不绑定具体用户；角色编码与 {@link AppDelegatedAdminService#HIDDEN_ADMIN_ROLE_CODE} 一致。
 */
public final class ManagerRanks {

	private ManagerRanks() {
	}

	/** 本应用管理员角色编码，与 {@link AppDelegatedAdminService#HIDDEN_ADMIN_ROLE_CODE} 相同。 */
	public static final String APP_ADMIN_ROLE_CODE = AppDelegatedAdminService.HIDDEN_ADMIN_ROLE_CODE;

	public static boolean holdsAppAdmin(List<Role> roles, UUID appId) {
		if (roles == null || appId == null) {
			return false;
		}
		return roles.stream().anyMatch(role -> role != null
				&& appId.equals(role.getAppId())
				&& APP_ADMIN_ROLE_CODE.equals(role.getCode()));
	}

	/** 持有本应用 admin 为 1，否则为 0。 */
	public static int tier(List<Role> roles, UUID appId) {
		return holdsAppAdmin(roles, appId) ? 1 : 0;
	}

	/**
	 * 目标是否同级或更高：先比 admin 档位，档位相同再比 dataScope。
	 * 未知范围按 {@link DataScopes#isAtLeastAsWide} 视为不成立。
	 */
	public static boolean isSameOrHigher(int targetTier, String targetScope, int operatorTier, String operatorScope) {
		if (targetTier != operatorTier) {
			return targetTier > operatorTier;
		}
		return DataScopes.isAtLeastAsWide(targetScope, operatorScope);
	}
}
