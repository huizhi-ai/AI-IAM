package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class ClientRedirectUri {

	private UUID id;
	private UUID clientId;
	private String redirectUri;
	private OffsetDateTime createdAt;
}
