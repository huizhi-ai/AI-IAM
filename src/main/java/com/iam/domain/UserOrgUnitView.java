package com.iam.domain;

import lombok.Data;

import java.util.UUID;

/** 用户所属部门的查询行：user_org_memberships JOIN org_units。 */
@Data
public class UserOrgUnitView {

	private UUID userId;
	private UUID tenantId;
	private UUID orgUnitId;
	private String code;
	private String name;
	private String path;
	private String status;
	private Boolean isPrimary;
}
