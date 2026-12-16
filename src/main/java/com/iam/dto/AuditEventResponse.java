package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class AuditEventResponse {

	private Long id;
	private UUID tenantId;
	private String tenantCode;
	private String eventType;
	private UUID actorUserId;
	private String actorDisplayName;
	private String actorUsername;
	private UUID clientId;
	private Boolean success;
	private String ipAddress;
	private String userAgent;
	private String detail;
	private OffsetDateTime createdAt;
}
