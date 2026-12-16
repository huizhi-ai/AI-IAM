package com.iam.dto;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Data
public class PermissionDetailResponse {

	private UUID id;
	private String code;
	private String name;
	private String kind;
	private String appCode;
	private String description;
	private String gatewayAudience;
	private Boolean autoGrantOnAppAccess;
	private Boolean privilegedMachineOnly;
	private String riskLevel;
	private List<GroupRef> groups = new ArrayList<>();
	private List<RoleRef> roles = new ArrayList<>();
	private List<UserRef> users = new ArrayList<>();

	@Data
	public static class GroupRef {
		private UUID id;
		private String code;
		private String name;
	}

	@Data
	public static class RoleRef {
		private UUID id;
		private UUID tenantId;
		private String tenantCode;
		private String tenantName;
		private String appCode;
		private String code;
		private String name;
		private String source;
	}

	@Data
	public static class UserRef {
		private UUID id;
		private String username;
		private String displayName;
		private String email;
		private UUID tenantId;
		private String tenantCode;
		private List<String> viaRoleCodes = new ArrayList<>();
		private boolean directGrant;
	}
}
