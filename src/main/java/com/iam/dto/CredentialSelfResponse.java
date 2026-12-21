package com.iam.dto;

import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** 调用方用自己的 {@code sk_live_} 或 {@code aud=ai|mcp} 票查询当前凭证，不含其他密钥。 */
@Data
public class CredentialSelfResponse {

	private boolean active;
	private String audience;
	private List<String> scopes;
	private UUID tenantId;
	private UUID userId;
	private UUID agentId;
	private String agentCode;
	private String delegationMode;
	private Instant expiresAt;

	public static CredentialSelfResponse inactive() {
		CredentialSelfResponse response = new CredentialSelfResponse();
		response.setActive(false);
		return response;
	}

	public static CredentialSelfResponse from(TokenIntrospectResponse data) {
		if (data == null || !data.isActive()) {
			return inactive();
		}
		String aud = data.getAud();
		if (!"ai".equals(aud) && !"mcp".equals(aud)) {
			return inactive();
		}
		CredentialSelfResponse response = new CredentialSelfResponse();
		response.setActive(true);
		response.setAudience(aud);
		response.setScopes(data.getScope() != null ? data.getScope() : data.getPermissions());
		response.setTenantId(data.getTenantId());
		response.setUserId(data.getUserId());
		response.setAgentId(data.getAgentId());
		response.setAgentCode(data.getAgentCode());
		response.setDelegationMode(data.getDelegationMode());
		response.setExpiresAt(data.getExpiresAt());
		return response;
	}
}
