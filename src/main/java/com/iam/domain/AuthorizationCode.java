package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class AuthorizationCode {

	private UUID id;
	private UUID tenantId;
	private UUID userId;
	private UUID clientId;
	private String codeHash;
	private String redirectUri;
	private String scopes;
	private String nonce;
	private String codeChallenge;
	private String codeChallengeMethod;
	private OffsetDateTime expiresAt;
	private OffsetDateTime consumedAt;
	private OffsetDateTime createdAt;
}
