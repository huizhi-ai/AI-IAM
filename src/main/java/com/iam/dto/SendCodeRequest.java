package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
public class SendCodeRequest {
	/** 支持邮箱或用户名（传入用户名时自动解析其绑定的邮箱）。 */
	@NotBlank(message = "email is required")
	private String email;
}
