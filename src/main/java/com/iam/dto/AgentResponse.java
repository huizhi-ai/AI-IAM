package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
public class AgentResponse {

	private UUID id;
	private UUID tenantId;
	private String code;
	private String name;
	private String description;
	private UUID ownerUserId;
	private String ownerDisplayName;
	private String delegationMode;
	private UUID actingUserId;
	private String actingUserDisplayName;
	private List<String> actingUserExternalSystems;
	private List<String> allowedAudiences;
	private List<String> maxScopes;
	private String status;
	private int activeKeyCount;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
