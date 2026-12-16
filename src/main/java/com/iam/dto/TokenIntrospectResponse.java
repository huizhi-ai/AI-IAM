package com.iam.dto;

import lombok.Data;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Data
public class TokenIntrospectResponse {
	private boolean active;
	private UUID userId;
	private UUID tenantId;
	private UUID agentId;
	private String agentCode;
	private String delegationMode;
	private String actorSubject;
	private String app;
	private String aud;
	private String iss;
	private String jti;
	private List<String> roles;
	private List<String> permissions;
	/** 与 permissions 相同，供网关按 OAuth 字段读取。 */
	private List<String> scope;
	/** OAuth/OIDC amr：pwd、dingtalk、fxiaoke 或 oauth。 */
	private List<String> amr;
	/** 行级范围提示：SELF/DEPT/TENANT；业务 PEP 仍由各应用执行。 */
	private String dataScope;
	private List<UUID> orgUnitIds;
	private Instant expiresAt;
}
