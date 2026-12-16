package com.iam.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.iam.common.ApiResponse;
import com.iam.common.RequestIds;
import com.iam.config.IamProperties;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.RequireConsoleAdmin;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 代理查询 mcp-gateway 的工具调用审计（{@code mcp_gateway.tool_calls}），打通「发 Key → 看调用 → 吊销」可观测闭环。
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/mcp-audit")
@RequireConsoleAdmin
@RequiredArgsConstructor
public class McpToolCallAuditController {

	private final IamProperties iamProperties;
	private final PlatformAdminAuthorization authorization;

	@GetMapping("/tool-calls")
	public ApiResponse<Map<String, Object>> listToolCalls(
			@RequestParam(required = false) UUID tenantId,
			@RequestParam(required = false) String toolName,
			@RequestParam(required = false) String jti,
			@RequestParam(required = false) Boolean success,
			@RequestParam(defaultValue = "50") int limit,
			@RequestParam(defaultValue = "0") int offset) {
		if (!authorization.isPlatformAdmin()) {
			authorization.requireTenantAccess(tenantId);
		}
		IamProperties.McpGatewayClient cfg = iamProperties.getMcpGateway();
		if (cfg == null || !StringUtils.hasText(cfg.getBaseUrl())) {
			return ApiResponse.ok(Map.of(
					"configured", false,
					"items", List.of(),
					"total", 0L));
		}
		String base = cfg.getBaseUrl().trim();
		if (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(base + "/api/v1/internal/tool-calls")
				.queryParam("limit", Math.max(1, Math.min(limit, 200)))
				.queryParam("offset", Math.max(0, offset));
		if (tenantId != null) {
			uri.queryParam("tenantId", tenantId);
		}
		if (StringUtils.hasText(toolName)) {
			uri.queryParam("toolName", toolName.trim());
		}
		if (StringUtils.hasText(jti)) {
			uri.queryParam("jti", jti.trim());
		}
		if (success != null) {
			uri.queryParam("success", success);
		}
		String apiKey = StringUtils.hasText(cfg.getInternalApiKey())
				? cfg.getInternalApiKey()
				: iamProperties.getInternalApiKey();
		int timeoutMs = Math.max(500, cfg.getTimeoutMs());
		SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
		rf.setConnectTimeout(Duration.ofMillis(timeoutMs));
		rf.setReadTimeout(Duration.ofMillis(timeoutMs));
		try {
			JsonNode root = RestClient.builder().requestFactory(rf).build()
					.get()
					.uri(uri.build().toUri())
					.header("X-Internal-Api-Key", apiKey == null ? "" : apiKey)
					.header(RequestIds.HEADER, RequestIds.currentOrEmpty())
					.retrieve()
					.body(JsonNode.class);
			Map<String, Object> result = new LinkedHashMap<>();
			result.put("configured", true);
			result.put("items", root != null && root.has("data") ? root.get("data") : List.of());
			result.put("total", root != null && root.has("total") ? root.get("total").asLong(0L) : 0L);
			return ApiResponse.ok(result);
		}
		catch (RuntimeException ex) {
			log.warn("mcp-gateway tool-calls query failed: {}", ex.getMessage());
			Map<String, Object> result = new LinkedHashMap<>();
			result.put("configured", true);
			result.put("error", "无法连接 mcp-gateway 审计接口，请检查内网连通性或查看 IAM 服务端日志");
			result.put("items", List.of());
			result.put("total", 0L);
			return ApiResponse.ok(result);
		}
	}
}
