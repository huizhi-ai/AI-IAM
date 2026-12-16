package com.iam.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginResponse {
	private String accessToken;
	/** 阶段 A：用 refresh 续期，access 默认 30 分钟。 */
	private String refreshToken;
	private long expiresIn;
	private UserResponse user;
	/** true 表示服务端已写入 HttpOnly refresh Cookie，管理台前端不应再将 refreshToken 存入 Web Storage。 */
	private boolean refreshCookieIssued;

	public LoginResponse(String accessToken, long expiresIn, UserResponse user) {
		this(accessToken, null, expiresIn, user, false);
	}

	public LoginResponse(String accessToken, String refreshToken, long expiresIn, UserResponse user) {
		this(accessToken, refreshToken, expiresIn, user, false);
	}
}
