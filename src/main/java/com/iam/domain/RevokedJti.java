package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;

@Data
public class RevokedJti {

	private String jti;
	private OffsetDateTime expiresAt;
	private OffsetDateTime revokedAt;
}
