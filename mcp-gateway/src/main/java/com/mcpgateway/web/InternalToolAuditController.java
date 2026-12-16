package com.mcpgateway.web;

import com.mcpgateway.audit.ToolCallEvent;
import com.mcpgateway.audit.ToolCallEventMapper;
import com.mcpgateway.common.BusinessException;
import com.mcpgateway.config.McpProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 内部 MCP 工具调用审计查询接口（供 IAM 管理台展示），校验 {@code X-Internal-Api-Key}。
 */
@RestController
@RequestMapping("/api/v1/internal")
@RequiredArgsConstructor
public class InternalToolAuditController {

	private final ToolCallEventMapper mapper;
	private final McpProperties properties;

	@GetMapping("/tool-calls")
	public Map<String, Object> listToolCalls(
			@RequestHeader(value = "X-Internal-Api-Key", required = false) String apiKey,
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(required = false) String toolName,
			@RequestParam(required = false) String jti,
			@RequestParam(required = false) Boolean success,
			@RequestParam(defaultValue = "50") int limit,
			@RequestParam(defaultValue = "0") int offset) {
		requireInternalKey(apiKey);
		int boundedLimit = Math.max(1, Math.min(limit, 200));
		int boundedOffset = Math.max(0, offset);
		String normalizedTool = StringUtils.hasText(toolName) ? toolName.trim() : null;
		String normalizedJti = StringUtils.hasText(jti) ? jti.trim() : null;
		List<ToolCallEvent> rows = mapper.findRecent(tenantId, normalizedTool, normalizedJti, success, boundedLimit, boundedOffset);
		long total = mapper.countRecent(tenantId, normalizedTool, normalizedJti, success);
		Map<String, Object> resp = new LinkedHashMap<>();
		resp.put("code", 0);
		resp.put("message", "success");
		resp.put("data", rows);
		resp.put("total", total);
		return resp;
	}

	private void requireInternalKey(String apiKey) {
		String expected = properties.getIam() != null ? properties.getIam().getInternalApiKey() : null;
		if (!StringUtils.hasText(expected)) {
			throw BusinessException.forbidden("IAM_INTERNAL_API_KEY is not configured");
		}
		if (!StringUtils.hasText(apiKey) || !MessageDigest.isEqual(
				expected.getBytes(StandardCharsets.UTF_8),
				apiKey.getBytes(StandardCharsets.UTF_8))) {
			throw BusinessException.forbidden("Invalid internal API key");
		}
	}
}
