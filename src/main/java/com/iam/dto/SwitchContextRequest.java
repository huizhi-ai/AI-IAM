package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.UUID;

@Data
public class SwitchContextRequest {
	@NotBlank(message = "app is required")
	private String app;
	private UUID tenantId;
}
