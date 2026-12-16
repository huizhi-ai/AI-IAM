package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
public class RoleResponse {
	private UUID id;
	private UUID tenantId;
	private UUID appId;
	private String appCode;
	private String code;
	private String name;
	private String description;
	private String dataScope;
	private UUID includesRoleId;
	private String includesRoleCode;
	private List<String> permissionCodes;
	private List<String> permissionGroupCodes;
	/** 系统内置角色（迁移预置，不可删除）；前端据此隐藏/禁用删除按钮。 */
	private boolean builtin;
	/** 持有该角色的用户数。仅列表接口填充。 */
	private Long assignedUserCount;
	/** 角色来源：SYSTEM 系统内置 / ADMIN 管理台创建 / USER 业务系统自建。 */
	private String source;
	/** 创建人 IAM 用户 id；预置或历史角色为 null。 */
	private UUID createdBy;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
