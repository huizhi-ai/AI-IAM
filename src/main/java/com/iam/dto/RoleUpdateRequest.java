package com.iam.dto;

import lombok.Data;

import java.util.UUID;

@Data
public class RoleUpdateRequest {
	private UUID appId;
	private String code;
	private String name;
	private String description;
	private String dataScope;
	private UUID includesRoleId;
}
