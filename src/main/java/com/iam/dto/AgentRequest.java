package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class AgentRequest {

	@NotBlank
	@Size(max = 64)
	private String code;

	@NotBlank
	@Size(max = 128)
	private String name;

	@Size(max = 512)
	private String description;

	private UUID ownerUserId;
	/** ON_BEHALF_OF | AUTONOMOUS */
	private String delegationMode;
	private UUID actingUserId;
	private List<String> allowedAudiences;
	private List<String> maxScopes;
}
