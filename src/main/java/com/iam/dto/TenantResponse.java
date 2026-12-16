package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class TenantResponse {
	private UUID id;
	private String code;
	private String name;
	private String status;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
