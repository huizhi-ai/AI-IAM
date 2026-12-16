package com.iam.service;

import com.iam.security.PlatformAdminAuthorization;

/**
 * 系统保留角色。只有租户级 {@code platform.admin} 和 {@code tenant.admin} 由代码保护。
 * 应用角色由管理员创建；需要锁定时把 {@code roles.source} 写成 {@code SYSTEM}。
 */
public final class BuiltinRoles {

	private BuiltinRoles() {
	}

	/**
	 * @param appCode 角色所属 app 的 code；租户级角色传 null
	 * @param roleCode 角色 code
	 */
	public static boolean isBuiltin(String appCode, String roleCode) {
		if (roleCode == null) {
			return false;
		}
		if (appCode == null) {
			return PlatformAdminAuthorization.isReservedRoleCode(roleCode);
		}
		return false;
	}
}
