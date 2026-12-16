package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class Credential {

	private UUID id;
	private UUID userId;
	private String type;
	private String secretHash;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
