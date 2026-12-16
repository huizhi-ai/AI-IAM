package com.iam.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class PermissionCatalogLink {

	private UUID permissionId;
	private UUID tenantId;
	private String tenantCode;
	private String tenantName;
	private String code;
}
