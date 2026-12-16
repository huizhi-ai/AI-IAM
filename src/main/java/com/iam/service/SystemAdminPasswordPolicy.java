package com.iam.service;

import org.springframework.util.StringUtils;

/**
 * 系统管理员启动密码（IAM_SYSTEM_ADMIN_PASSWORD）的严格强度校验。
 * 保持原有高强度规则（8–128 位、至少两类字符、禁止空白与控制字符），不随普通用户密码策略放宽。
 */
public final class SystemAdminPasswordPolicy {

	public static final int MIN_LENGTH = 8;
	public static final int MAX_LENGTH = 128;

	private SystemAdminPasswordPolicy() {
	}

	/** @return 不合格的中文原因；合格返回 null。绝不在返回值里带出密码本身。 */
	public static String validate(String password) {
		if (!StringUtils.hasText(password)) {
			return "系统管理员密码不能为空";
		}
		if (password.length() < MIN_LENGTH) {
			return "系统管理员密码至少 " + MIN_LENGTH + " 位";
		}
		if (password.length() > MAX_LENGTH) {
			return "系统管理员密码不能超过 " + MAX_LENGTH + " 位";
		}
		boolean upper = false, lower = false, digit = false, symbol = false;
		for (int i = 0; i < password.length(); i++) {
			char c = password.charAt(i);
			if (Character.isWhitespace(c) || Character.isISOControl(c)) {
				return "系统管理员密码不能包含空格或控制字符";
			}
			if (Character.isUpperCase(c)) {
				upper = true;
			}
			else if (Character.isLowerCase(c)) {
				lower = true;
			}
			else if (Character.isDigit(c)) {
				digit = true;
			}
			else {
				symbol = true;
			}
		}
		int classes = (upper ? 1 : 0) + (lower ? 1 : 0) + (digit ? 1 : 0) + (symbol ? 1 : 0);
		if (classes < 2) {
			return "系统管理员密码太简单：请至少包含大写字母、小写字母、数字、符号中的两类";
		}
		return null;
	}
}
