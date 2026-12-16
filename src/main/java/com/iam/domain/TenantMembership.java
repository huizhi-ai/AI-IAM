package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class TenantMembership {

	private UUID tenantId;
	private UUID userId;
	private Boolean isPrimary;
	private String status;
	private OffsetDateTime joinedAt;
}
