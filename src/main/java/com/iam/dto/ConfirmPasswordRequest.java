package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Data
public class ConfirmPasswordRequest {
	/** 支持邮箱或用户名（传入用户名时自动解析其绑定的邮箱）。 */
	@NotBlank(message = "email is required")
	private String email;
	@NotBlank(message = "code is required")
	private String code;
	@NotBlank(message = "newPassword is required")
	@Size(min = 6, max = 20, message = "password must be 6-20 characters")
	private String newPassword;
	@NotBlank(message = "confirmPassword is required")
	private String confirmPassword;
}
