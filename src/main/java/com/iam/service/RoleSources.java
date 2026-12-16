package com.iam.service;

import com.iam.domain.Role;

/**
 * 角色来源（{@code roles.source}）：
 * <ul>
 *   <li>{@link #SYSTEM}：系统内置，迁移预置、被代码按 code 引用；管理台只有平台超级管理员能改，委托接口只读</li>
 *   <li>{@link #ADMIN}：IAM 管理台创建（默认值；灰度期旧实例新建的角色也落这个值）</li>
 *   <li>{@link #USER}：业务系统用户经委托接口自建</li>
 * </ul>
 */
public final class RoleSources {

	public static final String SYSTEM = "SYSTEM";
	public static final String ADMIN = "ADMIN";
	public static final String USER = "USER";

	private RoleSources() {
	}

	/**
	 * 是否系统内置角色：{@code source = SYSTEM}，或 code 已登记在 {@link BuiltinRoles}
	 * （兜底：迁移回填前写入、或旧实例写成 ADMIN 的内置角色仍按内置保护）。
	 */
	public static boolean isSystem(Role role, String appCode) {
		if (role == null) {
			return false;
		}
		return SYSTEM.equals(role.getSource()) || BuiltinRoles.isBuiltin(appCode, role.getCode());
	}
}
