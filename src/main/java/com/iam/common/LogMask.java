package com.iam.common;

import org.springframework.util.StringUtils;

/**
 * 常规业务/登录日志的 PII 脱敏工具。
 */
public final class LogMask {

	private LogMask() {
	}

	public static String maskEmail(String email) {
		if (!StringUtils.hasText(email)) {
			return "<empty>";
		}
		String trimmed = email.trim();
		int at = trimmed.indexOf('@');
		if (at <= 0) {
			return maskOpaque(trimmed);
		}
		String local = trimmed.substring(0, at);
		String domain = trimmed.substring(at);
		if (local.length() == 1) {
			return "*" + domain;
		}
		if (local.length() == 2) {
			return local.charAt(0) + "*" + domain;
		}
		return local.charAt(0) + "***" + local.charAt(local.length() - 1) + domain;
	}

	public static String maskPhone(String phone) {
		if (!StringUtils.hasText(phone)) {
			return "<empty>";
		}
		String trimmed = phone.trim();
		if (trimmed.length() <= 4) {
			return "****";
		}
		if (trimmed.length() <= 7) {
			return trimmed.substring(0, 2) + "***" + trimmed.substring(trimmed.length() - 2);
		}
		return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4);
	}

	public static String maskOpaque(String value) {
		if (!StringUtils.hasText(value)) {
			return "<empty>";
		}
		String trimmed = value.trim();
		if (trimmed.length() <= 4) {
			return "****";
		}
		return trimmed.substring(0, 2) + "***" + trimmed.substring(trimmed.length() - 2);
	}
}
