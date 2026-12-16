package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
public class PermissionGroupResponse {
	private UUID id;
	private String code;
	private String name;
	private String description;
	private List<String> permissionCodes;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
