package com.iam.service;

import org.springframework.util.StringUtils;

/**
 * 普通用户密码策略（适用于所有普通用户密码入口：激活、重置、自助改密、管理员建人/设密、钉钉导入初始密码）。
 * 规则：6–20 位，不限制字符类别/复杂度，允许空格，仅拒绝 ISO 控制字符。
 * 系统管理员启动密码 {@link SystemAdminPasswordPolicy} 仍保持原高强度规则。
 */
public final class UserPasswordPolicy {

	public static final int MIN_LENGTH = 6;
	public static final int MAX_LENGTH = 20;

	private UserPasswordPolicy() {
	}

	/** 必填场景（设密/改密/激活/重置）：留空或全空白报错。绝不在返回值里带出密码本身。 */
	public static String validateRequired(String password) {
		if (!StringUtils.hasText(password)) {
			return "密码不能为空";
		}
		return validateContent(password);
	}

	/** 可选场景（钉钉导入初始密码、管理员新建用户可选初始密码）：留空或全空白返回 null。绝不在返回值里带出密码本身。 */
	public static String validateIfPresent(String password) {
		if (!StringUtils.hasText(password)) {
			return null;
		}
		return validateContent(password);
	}

	/** 等价于 {@link #validateIfPresent(String)}。 */
	public static String validate(String password) {
		return validateIfPresent(password);
	}

	private static String validateContent(String password) {
		if (password.length() < MIN_LENGTH) {
			return "密码至少 " + MIN_LENGTH + " 位";
		}
		if (password.length() > MAX_LENGTH) {
			return "密码不能超过 " + MAX_LENGTH + " 位";
		}
		for (int i = 0; i < password.length(); i++) {
			if (Character.isISOControl(password.charAt(i))) {
				return "密码不能包含控制字符";
			}
		}
		return null;
	}
}
