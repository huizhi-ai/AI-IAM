package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.UUID;

@Data
public class AssignAppRequest {
	@NotNull(message = "tenantId is required")
	private UUID tenantId;
	@NotBlank(message = "appCode is required")
	private String appCode;
}
