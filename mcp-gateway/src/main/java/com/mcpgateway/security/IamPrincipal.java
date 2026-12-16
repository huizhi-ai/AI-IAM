package com.mcpgateway.security;

import java.util.List;
import java.util.UUID;

public record IamPrincipal(
		UUID subject,
		UUID tenantId,
		String audience,
		List<String> scopes,
		String jti,
		UUID agentId,
		String agentCode,
		String delegationMode,
		String actorSubject) {

	public IamPrincipal(UUID subject, UUID tenantId, String audience, List<String> scopes, String jti) {
		this(subject, tenantId, audience, scopes, jti, null, null, null, null);
	}

	public boolean hasScope(String scope) {
		return scopes != null && scopes.contains(scope);
	}
}
