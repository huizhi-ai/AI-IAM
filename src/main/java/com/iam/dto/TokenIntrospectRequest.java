package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class TokenIntrospectRequest {
	@NotBlank(message = "token is required")
	private String token;
}
