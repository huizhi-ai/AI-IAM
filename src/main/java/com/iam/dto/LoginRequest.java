package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.UUID;

@Data
public class LoginRequest {
	/** 登录邮箱；IAM 用户默认以邮箱作为 username。 */
	private String email;
	/** 可选的独立用户名；未设置时直接使用邮箱登录。 */
	private String username;
	@NotBlank(message = "password is required")
	private String password;
	/** Optional tenant context; defaults to primary membership. */
	private UUID tenantId;
	/** Optional app code, e.g. desk or notes; filters roles and permissions in the token. */
	private String app;
}
