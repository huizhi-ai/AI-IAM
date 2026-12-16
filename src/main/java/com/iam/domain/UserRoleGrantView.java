package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 一批用户的角色绑定（user_roles JOIN roles），带授予时间，用于成员列表批量查询。 */
@Data
public class UserRoleGrantView {

	private UUID userId;
	private UUID roleId;
	private String roleCode;
	/** 角色所属 app；null = 租户级角色（platform.admin / tenant.admin）。 */
	private UUID roleAppId;
	private OffsetDateTime grantedAt;
}
