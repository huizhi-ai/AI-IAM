package com.iam.dto;

import lombok.Data;

@Data
public class RefreshRequest {
	/** 兼容 Body 传入或空 Body 读取 HttpOnly Cookie。 */
	private String refreshToken;
}
