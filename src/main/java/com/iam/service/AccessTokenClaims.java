package com.iam.service;

import java.util.List;
import java.util.UUID;

public record AccessTokenClaims(
		UUID userId,
		UUID tenantId,
		List<String> roles,
		List<String> permissions,
		String app,
		String audience,
		String jti,
		String dataScope,
		List<UUID> orgUnitIds,
		String authMethod,
		String actorSubject) {

	public AccessTokenClaims {
		roles = roles == null ? List.of() : List.copyOf(roles);
		permissions = permissions == null ? List.of() : List.copyOf(permissions);
		orgUnitIds = orgUnitIds == null ? List.of() : List.copyOf(orgUnitIds);
	}

	/** 兼容旧调用：默认 aud=portal，自动生成 jti。 */
	public AccessTokenClaims(UUID userId, UUID tenantId, List<String> roles, List<String> permissions, String app) {
		this(userId, tenantId, roles, permissions, app, "portal", UUID.randomUUID().toString(), null, List.of(), null, null);
	}

	/** 兼容不带认证方式的内部调用。 */
	public AccessTokenClaims(UUID userId, UUID tenantId, List<String> roles, List<String> permissions,
			String app, String audience, String jti, String dataScope, List<UUID> orgUnitIds) {
		this(userId, tenantId, roles, permissions, app, audience, jti, dataScope, orgUnitIds, null, null);
	}

	/** 兼容不带 actorSubject (RFC 8693 act) 的调用。 */
	public AccessTokenClaims(UUID userId, UUID tenantId, List<String> roles, List<String> permissions,
			String app, String audience, String jti, String dataScope, List<UUID> orgUnitIds, String authMethod) {
		this(userId, tenantId, roles, permissions, app, audience, jti, dataScope, orgUnitIds, authMethod, null);
	}
}
