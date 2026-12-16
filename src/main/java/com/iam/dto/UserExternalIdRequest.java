package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.UUID;

@Data
public class UserExternalIdRequest {
	@NotNull
	private UUID tenantId;
	@NotBlank
	private String system;
	@NotBlank
	private String externalId;
}
