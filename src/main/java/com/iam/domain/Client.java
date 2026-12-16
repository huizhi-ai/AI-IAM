package com.iam.domain;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
public class Client {

	private UUID id;
	private UUID tenantId;
	private UUID appId;
	private String clientId;
	private String clientSecretHash;
	private String clientType;
	private String name;
	private String description;
	private String grantTypes;
	private Boolean requirePkce;
	private Boolean enabled;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
