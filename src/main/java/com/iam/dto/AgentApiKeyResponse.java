package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
public class AgentApiKeyResponse {

	private UUID id;
	private UUID tenantId;
	private UUID agentId;
	private String agentCode;
	private String agentName;
	private String delegationMode;
	private UUID userId;
	private String userDisplayName;
	private String name;
	private String keyPrefix;
	/** 仅创建接口返回一次明文。 */
	private String apiKey;
	private String audience;
	private List<String> scopes;
	private boolean enabled;
	private OffsetDateTime expiresAt;
	private OffsetDateTime lastUsedAt;
	private OffsetDateTime createdAt;
	private OffsetDateTime revokedAt;
}
