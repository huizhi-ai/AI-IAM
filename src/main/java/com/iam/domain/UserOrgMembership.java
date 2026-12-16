package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class UserOrgMembership {

	private UUID tenantId;
	private UUID userId;
	private UUID orgUnitId;
	private Boolean isPrimary;
	private OffsetDateTime joinedAt;
}
