package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class FederatedIdentity {

	private UUID id;
	private UUID userId;
	private String provider;
	private String subject;
	private String email;
	/** JSON text; mapped as String for phase-1 simplicity. */
	private String profileSnapshot;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
