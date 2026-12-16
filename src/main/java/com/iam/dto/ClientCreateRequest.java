package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class ClientCreateRequest {
	@NotNull(message = "appId is required")
	private UUID appId;
	@NotBlank(message = "clientId is required")
	private String clientId;
	private String clientSecret;
	@NotBlank(message = "clientType is required")
	private String clientType;
	@NotBlank(message = "name is required")
	private String name;
	private String description;
	@NotBlank(message = "grantTypes is required")
	private String grantTypes;
	private Boolean requirePkce;
	private Boolean enabled;
	private List<String> redirectUris;
	private List<String> scopeCodes;
}
