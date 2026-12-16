package com.mcpgateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Data
@ConfigurationProperties(prefix = "gateway")
public class McpProperties {

	private int httpConnectTimeoutMs = 3000;
	private int httpReadTimeoutMs = 15000;
	private Iam iam = new Iam();

	@Data
	public static class Iam {
		private String issuer = "http://localhost:8010";
		private String audience = "mcp";
		private String jwtSecret = "";
		private String jwtPublicKeyPem = "";
		private String jwtPreviousPublicKeyPem = "";
		private String introspectUrl = "http://localhost:8010/api/v1/internal/token/introspect";
		private String agentKeyIntrospectUrl = "http://localhost:8010/api/v1/internal/agent-keys/introspect";
		private String internalApiKey = "";
		/** APISIX 网关注入的 X-Internal-Api-Key（分域后与 IAM_INTERNAL_KEY_GATEWAY 对齐）；空则回落 internalApiKey。 */
		private String gatewayInternalApiKey = "";
		private String externalIdsUrl = "http://localhost:8010/api/v1/internal/users/{userId}/external-ids";
		private int introspectCacheSeconds = 10;
		private int externalIdCacheSeconds = 60;
		/** 仅当确认只接受内网 APISIX 清洗后转发且携带 X-Internal-Api-Key 时可开启，省去二次 introspect。 */
		private boolean trustGatewayHeaders = false;
	}
}
