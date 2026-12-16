package com.iam.dto;

import lombok.Data;

import java.util.UUID;

/** 用户列表/详情里的「所属部门」。 */
@Data
public class UserOrgUnitResponse {
	private UUID tenantId;
	private UUID orgUnitId;
	private String code;
	private String name;
	private String path;
	private String status;
	private boolean primary;
}
