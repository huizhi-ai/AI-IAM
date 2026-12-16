package com.iam.dto;

import lombok.Data;

import java.util.List;
import java.util.UUID;

/**
 * 委托「角色权限」页的角色详情（{@code GET /roles/{roleId}}、{@code GET /roles?view=manage}、增改接口的返回）。
 * <ul>
 *   <li>{@code directPermissionCodes}：直接挂在本角色上的本应用 MENU/BUTTON 码，PUT 时只提交这一层</li>
 *   <li>{@code inheritedPermissionCodes}：经 includes_role 继承来的本应用 MENU/BUTTON 码（不含已直接授予的）</li>
 *   <li>{@code effectivePermissionCodes}：本角色最终生效的本应用 MENU/BUTTON 码（直接 + 权限组 + 继承）</li>
 * </ul>
 */
@Data
public class DelegatedRoleDetail {

	private UUID id;
	private String code;
	private String name;
	private String description;
	private String dataScope;
	private boolean builtin;
	/** 角色来源：SYSTEM 系统内置 / ADMIN 管理台创建 / USER 业务系统自建（新增字段）。 */
	private String source;
	/** 创建人 IAM 用户 id；预置或历史角色为 null（新增字段）。 */
	private UUID createdBy;
	private UUID includesRoleId;
	private String includesRoleCode;
	private List<String> directPermissionCodes;
	private List<String> inheritedPermissionCodes;
	private List<String> effectivePermissionCodes;
	private long assignedUserCount;
	private boolean editable;
	private String uneditableReason;
	private boolean deletable;
	private String undeletableReason;
}
