package com.iam.dto;

import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
public class ClientResponse {
	private UUID id;
	private UUID tenantId;
	private UUID appId;
	private String appCode;
	private String clientId;
	private String clientType;
	private String name;
	private String description;
	private String grantTypes;
	private Boolean requirePkce;
	private Boolean enabled;
	private List<String> redirectUris;
	private List<String> scopeCodes;
	private OffsetDateTime createdAt;
	private OffsetDateTime updatedAt;
}
