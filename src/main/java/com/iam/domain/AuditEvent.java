package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class AuditEvent {

	private Long id;
	private UUID tenantId;
	private String eventType;
	private UUID actorUserId;
	private UUID clientId;
	private Boolean success;
	private String ipAddress;
	private String userAgent;
	/** JSON text; mapped as String for phase-1 simplicity. */
	private String detail;
	private OffsetDateTime createdAt;
}
