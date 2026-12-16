package com.iam.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Data
public class AgentApiKeyCreateRequest {

	@NotBlank
	@Size(max = 128)
	private String name;
	/** ai 或 mcp；一把钥匙只进一个网关。 */
	@NotBlank
	private String audience;
	/** 空则按 audience 给该网关全部允许的 SCOPE。 */
	private List<String> scopes;
	/** 可选：关联的一等公民 Agent ID；指定后会继承委托人并受允许网关与 maxScopes 约束。 */
	private UUID agentId;
	/** 可选：绑定员工，供 MCP 按应用查询外部 ID。 */
	private UUID userId;
	private OffsetDateTime expiresAt;
}
