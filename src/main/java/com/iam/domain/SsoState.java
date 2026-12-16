package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;

@Data
public class SsoState {

	private String state;
	private String provider;
	private OffsetDateTime expiresAt;
	private OffsetDateTime consumedAt;
	private OffsetDateTime createdAt;
}
