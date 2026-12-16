package com.iam.service;

import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 权限码到业务模块的登记表，用来按模块计算 {@code dataScopes}。
 * 公开版不预置任何应用。未登记的应用没有模块，数据范围按角色上的 {@code dataScope} 计算。
 */
public final class AppPermissionModules {

	private record ModuleDef(String key, List<String> prefixes, Set<String> exactCodes) {

		boolean matches(String code) {
			if (exactCodes.contains(code)) {
				return true;
			}
			for (String prefix : prefixes) {
				if (code.startsWith(prefix)) {
					return true;
				}
			}
			return false;
		}
	}

	private static final Map<String, List<ModuleDef>> APP_MODULES = Map.of();

	private AppPermissionModules() {
	}

	/** 应用登记的模块 key（有序）；未登记的应用返回空列表。 */
	public static List<String> moduleKeys(String appCode) {
		List<String> keys = new ArrayList<>();
		for (ModuleDef def : defs(appCode)) {
			keys.add(def.key());
		}
		return keys;
	}

	public static boolean isModule(String appCode, String module) {
		return module != null && moduleKeys(appCode).contains(module.trim().toLowerCase(Locale.ROOT));
	}

	/** 权限码所属的模块（共享码、未登记应用返回空集合）。 */
	public static Set<String> modulesOf(String appCode, String permissionCode) {
		Set<String> modules = new LinkedHashSet<>();
		if (!StringUtils.hasText(permissionCode)) {
			return modules;
		}
		for (ModuleDef def : defs(appCode)) {
			if (def.matches(permissionCode)) {
				modules.add(def.key());
			}
		}
		return modules;
	}

	private static List<ModuleDef> defs(String appCode) {
		if (!StringUtils.hasText(appCode)) {
			return List.of();
		}
		return APP_MODULES.getOrDefault(appCode.trim().toLowerCase(Locale.ROOT), List.of());
	}
}
