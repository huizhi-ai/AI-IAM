package com.iam.service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 按模块计算数据范围：对每个模块，取用户角色里「至少带一个该模块权限码」的角色的最宽 data_scope；
 * 没有任何角色带该模块的码时为 null。不带模块码的角色（如租户级 tenant.admin、只有 desk.app.access 的 user）不参与。
 */
public final class ModuleDataScopes {

	private ModuleDataScopes() {
	}

	/**
	 * @param appCode 应用 code
	 * @param roleScopes 每个角色的 data_scope 与该角色生效的全部权限码（含继承、权限组）
	 * @return 模块 key → 最宽范围或 null，按 {@link AppPermissionModules#moduleKeys} 顺序；未登记模块的应用返回空 map
	 */
	public static Map<String, String> widestByModule(String appCode, Collection<RoleCodes> roleScopes) {
		Map<String, String> result = new LinkedHashMap<>();
		for (String module : AppPermissionModules.moduleKeys(appCode)) {
			result.put(module, null);
		}
		if (roleScopes == null) {
			return result;
		}
		for (RoleCodes role : roleScopes) {
			if (role == null || role.codes() == null || role.dataScope() == null
					|| !DataScopes.ORDER.contains(role.dataScope())) {
				continue;
			}
			for (String code : role.codes()) {
				for (String module : AppPermissionModules.modulesOf(appCode, code)) {
					String current = result.get(module);
					if (current == null || DataScopes.ORDER.indexOf(role.dataScope()) > DataScopes.ORDER.indexOf(current)) {
						result.put(module, role.dataScope());
					}
				}
			}
		}
		return result;
	}

	/** 一个角色的数据范围与其生效权限码。 */
	public record RoleCodes(String dataScope, Collection<String> codes) {
	}
}
