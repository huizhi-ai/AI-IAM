package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

/** 自助修改密码：需校验当前密码。 */
@Data
public class ChangeMyPasswordRequest {
	@NotBlank(message = "currentPassword is required")
	private String currentPassword;
	@NotBlank(message = "newPassword is required")
	@Size(min = 6, max = 20, message = "password must be 6-20 characters")
	private String newPassword;
	@NotBlank(message = "confirmPassword is required")
	private String confirmPassword;
}
