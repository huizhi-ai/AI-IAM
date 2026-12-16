package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.UUID;

@Data
public class DingTalkSsoLoginRequest {

	@NotBlank(message = "authCode is required")
	@Size(max = 512)
	private String authCode;
	@NotBlank(message = "state is required")
	@Size(max = 128)
	private String state;
	private UUID tenantId;
	private String app;
}
