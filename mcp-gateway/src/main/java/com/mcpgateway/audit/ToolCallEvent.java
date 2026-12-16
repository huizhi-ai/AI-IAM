package com.mcpgateway.audit;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class ToolCallEvent {

	private Long id;
	private UUID tenantId;
	private UUID userId;
	private UUID agentId;
	private String agentCode;
	private String delegationMode;
	private String toolName;
	private String argumentsJson;
	private boolean success;
	private String errorMessage;
	private String jti;
	private OffsetDateTime createdAt;
}
