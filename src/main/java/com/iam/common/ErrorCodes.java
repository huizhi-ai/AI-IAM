package com.iam.common;

public final class ErrorCodes {

	private ErrorCodes() {
	}

	public static final int BAD_REQUEST = 40000;
	public static final int VALIDATION_FAILED = 40001;
	public static final int UNAUTHORIZED = 40100;
	public static final int SSO_LOGIN_FAILED = 40101;
	public static final int TOKEN_REUSE_DETECTED = 40102;
	/** 并发刷新宽限期内遇到了刚刚被正常轮换的旧 refresh token：返回 401，但不吊销全族或清 Cookie。 */
	public static final int REFRESH_ROTATED_GRACE = 40103;
	public static final int FORBIDDEN = 40300;
	public static final int NOT_FOUND = 40400;
	public static final int TOO_MANY_REQUESTS = 42900;
	public static final int INTERNAL = 50000;
	public static final int MAIL_NOT_CONFIGURED = 40040;
	public static final int VERIFICATION_INVALID = 40041;
	public static final int VERIFICATION_TOO_FREQUENT = 40042;
	/** 资源仍被引用（如角色仍分配给用户、权限码仍挂在角色上），拒绝删除。HTTP 409。 */
	public static final int RESOURCE_IN_USE = 40900;
	/** 系统内置资源（如预置角色），拒绝删除。HTTP 409。 */
	public static final int BUILTIN_PROTECTED = 40901;
	/** 唯一约束冲突（如委托新建角色时生成的 code 已存在）。HTTP 409。 */
	public static final int CONFLICT = 40902;
	/** 内部回写遇到已有且不同的外部 id 映射，拒绝覆盖。HTTP 409。 */
	public static final int EXTERNAL_ID_MAPPING_CONFLICT = 40903;
	/** 非真人系统账号（users.user_type = SYSTEM）受保护：不能停用、不能移除其平台超管、不能走 SSO / 邮件找回等。HTTP 409。 */
	public static final int SYSTEM_ACCOUNT_PROTECTED = 40910;
	/** 操作会让系统里不再有任何有效的平台超管（platform.admin），拒绝。HTTP 409。 */
	public static final int LAST_PLATFORM_ADMIN = 40911;
	/** 不能对自己降权或停用自己（移除自己的 platform.admin / tenant.admin、停用自己的账号）。HTTP 409。 */
	public static final int SELF_PROTECTION = 40912;
	/** 系统内置角色（roles.source = SYSTEM）只能由平台超级管理员修改，租户管理员只读。HTTP 409。 */
	public static final int SYSTEM_ROLE_PROTECTED = 40913;
}
