package com.iam.common;

import java.util.Locale;

/**
 * 邮箱规范化的唯一入口：trim + {@code toLowerCase(Locale.ROOT)}，null / 空白返回 null。
 * <p>
 * 所有写 {@code users.email} / {@code federated_identities.email} 的代码路径、以及所有按邮箱查用户的入参都必须
 * 经过这里；SQL 侧按 {@code LOWER(email) = #{normalized}} 比较。表里的历史大小写数据不在这里处理（无迁移），
 * 因此按邮箱忽略大小写查询可能命中多行，调用方必须显式处理（见 {@link AmbiguousEmailException}）。
 */
public final class EmailNormalizer {

	private EmailNormalizer() {
	}

	public static String normalize(String email) {
		if (email == null) {
			return null;
		}
		String trimmed = email.trim();
		return trimmed.isEmpty() ? null : trimmed.toLowerCase(Locale.ROOT);
	}
}
