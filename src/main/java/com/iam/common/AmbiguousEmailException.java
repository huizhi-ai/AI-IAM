package com.iam.common;

import com.iam.domain.User;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 按邮箱（忽略大小写）查唯一用户时命中多于一个 IAM 用户：历史数据里存在仅大小写不同的邮箱
 * （uk_users_email 区分大小写）。绝不任选一个，抛出此异常由调用方记录上下文后拒绝。
 * <p>
 * 返回给客户端的 message 不含其他用户信息；完整的匹配用户列表见 {@link #describeMatches()}，只用于日志。
 */
public class AmbiguousEmailException extends BusinessException {

	public static final String DEFAULT_MESSAGE = "该邮箱对应多个账号，请联系管理员";

	private final String normalizedEmail;
	private final List<User> matches;

	public AmbiguousEmailException(String normalizedEmail, List<User> matches) {
		super(ErrorCodes.BAD_REQUEST, DEFAULT_MESSAGE);
		this.normalizedEmail = normalizedEmail;
		this.matches = matches == null ? List.of() : List.copyOf(matches);
	}

	public String getNormalizedEmail() {
		return normalizedEmail;
	}

	public List<User> getMatches() {
		return matches;
	}

	/** 日志用：每个匹配用户的 id / username / displayName / email / status。 */
	public String describeMatches() {
		return describeUsers(matches);
	}

	public static String describeUsers(List<User> users) {
		if (users == null || users.isEmpty()) {
			return "[]";
		}
		return users.stream()
				.map(u -> "user(id=" + u.getId() + ", username=" + u.getUsername() + ", displayName="
						+ u.getDisplayName() + ", email=" + u.getEmail() + ", status=" + u.getStatus() + ")")
				.collect(Collectors.joining(", ", "[", "]"));
	}
}
