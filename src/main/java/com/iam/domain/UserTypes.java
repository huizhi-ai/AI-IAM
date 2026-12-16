package com.iam.domain;

import org.springframework.util.StringUtils;

import java.util.Locale;

/**
 * users.user_type 取值（V21）：HUMAN 真人账号（默认），SYSTEM 非真人系统账号（如 iam-admin）。
 * 库里没有该列的旧数据 / 旧调用方传 null 一律按 HUMAN 处理，保持向后兼容。
 */
public final class UserTypes {

	public static final String HUMAN = "HUMAN";
	public static final String SYSTEM = "SYSTEM";

	private UserTypes() {
	}

	/** null / 空白 / 未知值 → HUMAN；只有明确的 SYSTEM 才算系统账号。 */
	public static String normalize(String userType) {
		if (!StringUtils.hasText(userType)) {
			return HUMAN;
		}
		String upper = userType.trim().toUpperCase(Locale.ROOT);
		return SYSTEM.equals(upper) ? SYSTEM : HUMAN;
	}

	public static boolean isSystem(User user) {
		return user != null && SYSTEM.equals(normalize(user.getUserType()));
	}
}
