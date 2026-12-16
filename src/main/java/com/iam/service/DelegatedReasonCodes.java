package com.iam.service;

/**
 * 委托「角色权限」接口的机器可读原因码。写接口被拒时放在响应 {@code data.reasonCode}，
 * 详情 / 成员列表里放在 {@code uneditableReason} / {@code undeletableReason}。
 */
public final class DelegatedReasonCodes {

	/**
	 * 操作人没有对应的角色写权限：新建 / 编辑 / 删除分别要求 {@code <app>.sys.role.create / edit / delete}，
	 * 旧码 {@code <app>.sys.role.manage} 视为三者都有。
	 */
	public static final String NO_ROLE_MANAGE_PERMISSION = "NO_ROLE_MANAGE_PERMISSION";
	/** 内置角色（member / leader 等，source = SYSTEM）只读。 */
	public static final String BUILTIN_ROLE_LOCKED = "BUILTIN_ROLE_LOCKED";
	/** 操作人自己持有该角色（直接，或经 includes_role 继承间接持有）。 */
	public static final String OPERATOR_HOLDS_ROLE = "OPERATOR_HOLDS_ROLE";
	/** 角色（或继承了它的角色）的权限码超出操作人。 */
	public static final String ROLE_EXCEEDS_OPERATOR_PERMISSIONS = "ROLE_EXCEEDS_OPERATOR_PERMISSIONS";
	/** 角色（或继承了它的角色）的数据范围比操作人宽。 */
	public static final String ROLE_EXCEEDS_OPERATOR_SCOPE = "ROLE_EXCEEDS_OPERATOR_SCOPE";
	/** 仍有成员，不能删除；拒绝响应的 {@code data.memberCount} 为成员数。 */
	public static final String ROLE_HAS_MEMBERS = "ROLE_HAS_MEMBERS";
	/** 被其他角色继承，不能删除。 */
	public static final String ROLE_INHERITED_BY_OTHERS = "ROLE_INHERITED_BY_OTHERS";
	/** 权限码不存在、不是本应用的 MENU/BUTTON 码，或是 {@code <app>.sys.*} 管理码。 */
	public static final String PERMISSION_CODE_INVALID = "PERMISSION_CODE_INVALID";
	/** 生成的角色 code 与已有角色冲突。 */
	public static final String ROLE_CODE_CONFLICT = "ROLE_CODE_CONFLICT";

	/** 成员：操作人没有 {@code <app>.sys.member.manage}。 */
	public static final String NO_MEMBER_MANAGE_PERMISSION = "NO_MEMBER_MANAGE_PERMISSION";
	/** 成员：不能调整自己。 */
	public static final String MEMBER_IS_SELF = "MEMBER_IS_SELF";
	/** 成员：持有本应用 admin 或租户级管理员角色（委托接口看不到这些角色，不能改）。 */
	public static final String MEMBER_HAS_HIDDEN_ADMIN_ROLE = "MEMBER_HAS_HIDDEN_ADMIN_ROLE";
	/** 成员：是负责人（leader）。 */
	public static final String MEMBER_IS_PRIVILEGED = "MEMBER_IS_PRIVILEGED";
	/** 成员：持有成员管理或角色管理权限，且数据范围不低于操作人（同级或更高级负责人）。 */
	public static final String MEMBER_IS_SAME_OR_HIGHER_MANAGER = "MEMBER_IS_SAME_OR_HIGHER_MANAGER";

	private DelegatedReasonCodes() {
	}
}
