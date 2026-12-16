package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class UserExternalIdResponse {
	private UUID userId;
	private UUID tenantId;
	private String system;
	private String externalId;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
