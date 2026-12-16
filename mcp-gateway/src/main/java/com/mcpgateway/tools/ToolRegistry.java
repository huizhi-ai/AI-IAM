package com.mcpgateway.tools;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
public class ToolRegistry {

	private final Map<String, McpTool> tools = new LinkedHashMap<>();

	public ToolRegistry(List<McpTool> toolList) {
		for (McpTool tool : toolList) {
			tools.put(tool.name(), tool);
		}
	}

	public List<McpTool> list() {
		return List.copyOf(tools.values());
	}

	public McpTool require(String name) {
		McpTool tool = tools.get(name);
		if (tool == null) {
			throw com.mcpgateway.common.BusinessException.badRequest("Unknown tool: " + name);
		}
		return tool;
	}
}
