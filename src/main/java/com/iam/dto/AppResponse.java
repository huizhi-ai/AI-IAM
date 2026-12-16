package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class AppResponse {
	private UUID id;
	private UUID tenantId;
	private String tenantCode;
	private String tenantName;
	private String code;
	private String name;
	private String description;
	private String iconUrl;
	private Integer sortOrder;
	private Boolean enabled;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
