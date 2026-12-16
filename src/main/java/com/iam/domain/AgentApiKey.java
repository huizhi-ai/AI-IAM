package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class AgentApiKey {

	private UUID id;
	private UUID tenantId;
	private UUID agentId;
	private UUID userId;
	private String name;
	private String keyPrefix;
	private String keyHash;
	private String audience;
	private String scopes;
	private Boolean enabled;
	private OffsetDateTime expiresAt;
	private OffsetDateTime lastUsedAt;
	private UUID createdBy;
	private OffsetDateTime createdAt;
	private OffsetDateTime revokedAt;
}
