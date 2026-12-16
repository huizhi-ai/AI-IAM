package com.iam.service;

/**
 * 钉钉导入 / 应用「新成员」时管理员填写的统一初始密码校验（委托给 {@link UserPasswordPolicy}）。
 */
@Deprecated
public final class DingTalkOrgImportPasswordPolicy {

	public static final int MIN_LENGTH = UserPasswordPolicy.MIN_LENGTH;
	public static final int MAX_LENGTH = UserPasswordPolicy.MAX_LENGTH;

	private DingTalkOrgImportPasswordPolicy() {
	}

	/** @return 不合格的中文原因；合格或留空返回 null。绝不在返回值里带出密码本身。 */
	public static String validate(String password) {
		return UserPasswordPolicy.validateIfPresent(password);
	}
}
