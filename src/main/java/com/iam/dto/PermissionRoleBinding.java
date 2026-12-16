package com.iam.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class PermissionRoleBinding {

	private UUID id;
	private UUID tenantId;
	private String tenantCode;
	private String tenantName;
	private String appCode;
	private String code;
	private String name;
	private String source;
}
