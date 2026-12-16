package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;

@Data
public class EmailVerificationCode {

	private String email;
	private String purpose;
	private String codeHash;
	private int failedAttempts;
	private OffsetDateTime expiresAt;
	private OffsetDateTime sentAt;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
