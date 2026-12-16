package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class RefreshToken {

	private UUID id;
	private UUID tenantId;
	private UUID userId;
	private UUID clientId;
	/** 阶段 A：refresh 绑定的 access aud，续期时原样还原。 */
	private String audience;
	/** 登录时的 app code；空表示租户级 portal 会话。 */
	private String app;
	/** 原始登录方式：pwd/dingtalk/fxiaoke/oauth。 */
	private String authMethod;
	private String tokenHash;
	private String scopes;
	private OffsetDateTime expiresAt;
	private OffsetDateTime revokedAt;
	private UUID parentId;
	private UUID familyId;
	private OffsetDateTime createdAt;
}
