package com.iam.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.List;
import java.util.UUID;

@Data
public class UserCreateRequest {
	@NotBlank(message = "email is required")
	@Email(message = "email format is invalid")
	private String email;
	@NotBlank(message = "displayName is required")
	private String displayName;
	private String username;
	private String phone;
	private UUID tenantId;
	private List<String> roleCodes;
	private String initialPassword;
}
