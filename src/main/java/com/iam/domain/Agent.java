package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class Agent {

	private UUID id;
	private UUID tenantId;
	private String code;
	private String name;
	private String description;
	private UUID ownerUserId;
	/** ON_BEHALF_OF | AUTONOMOUS */
	private String delegationMode;
	private UUID actingUserId;
	/** 逗号分隔：ai,mcp */
	private String allowedAudiences;
	/** 空格分隔允许上限；空表示不额外裁剪。 */
	private String maxScopes;
	private String status;
	private UUID createdBy;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
