package com.iam.dto;

import lombok.Data;

@Data
public class AgentApiKeyIntrospectRequest {

	/** 可空：也可从 Authorization: Bearer sk_live_... 读取，方便 APISIX forward-auth。 */
	private String apiKey;
}
