package com.mcpgateway.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.mcpgateway.security.IamPrincipal;

public interface McpTool {

	String name();

	String description();

	String requiredScope();

	/** 入参 record；无参工具默认 {@link EmptyArgs}。 */
	default Class<?> inputType() {
		return EmptyArgs.class;
	}

	JsonNode call(IamPrincipal principal, JsonNode arguments);
}
