package com.iam.dto;

import lombok.Data;

import java.util.List;

@Data
public class ClientUpdateRequest {
	private String clientSecret;
	private String clientType;
	private String name;
	private String description;
	private String grantTypes;
	private Boolean requirePkce;
	private Boolean enabled;
	private List<String> redirectUris;
	private List<String> scopeCodes;
}
