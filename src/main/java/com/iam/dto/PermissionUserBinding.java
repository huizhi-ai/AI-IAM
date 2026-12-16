package com.iam.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class PermissionUserBinding {

	private UUID id;
	private String username;
	private String displayName;
	private String email;
	private UUID tenantId;
	private String tenantCode;
	private String viaRoleCodes;
	private boolean directGrant;
}
