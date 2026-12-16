package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.util.UUID;

@Data
public class TokenExchangeRequest {
	/** 目标 aud：应用编码，或 ai / mcp。 */
	@NotBlank
	private String audience;
	/** 空格分隔的请求 scope；空则按 aud 从用户已有权限里取交集，而不是要求 client 全量 scope。 */
	private String scope;
	/** RFC 8693：OAuth client_scopes 上限；公开 /auth/token/exchange 可空。 */
	private String allowedScope;
	private UUID tenantId;
	private String app;
}
