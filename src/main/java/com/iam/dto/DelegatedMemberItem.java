package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Data
public class DelegatedMemberItem {

	private UUID userId;
	private String email;
	private String displayName;
	private String status;
	private String externalUserId;
	private List<String> roleCodes;
	private boolean privileged;
	/** 当前操作人能否对该成员做写操作（有成员管理权限、对方不是负责人/管理员、不是自己）。 */
	private boolean manageable;
	/** 同 manageable；为 false 时 uneditableReason 给出原因码。 */
	private boolean editable;
	/**
	 * NO_MEMBER_MANAGE_PERMISSION / MEMBER_IS_SELF / MEMBER_HAS_HIDDEN_ADMIN_ROLE（持有本应用 admin 或租户级管理员角色）
	 * / MEMBER_IS_PRIVILEGED（负责人）；可编辑时为 null。
	 */
	private String uneditableReason;
	/** 本租户内所属的所有 ACTIVE 部门名称，主部门在前。 */
	private List<String> departmentNames;
	/** 最早获得本应用任一角色的时间（user_roles.granted_at）。 */
	private OffsetDateTime assignedAt;
	/** 本应用每个角色 code 的授予时间（user_roles.granted_at），用于角色「成员」页的「添加时间」。 */
	private Map<String, OffsetDateTime> roleAssignedAt;
}
