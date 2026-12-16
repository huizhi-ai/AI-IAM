package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class DingTalkIdentityBindingRequest {

	@NotBlank(message = "subject is required")
	@Size(max = 255)
	private String subject;

	@Size(max = 255)
	private String email;
}
