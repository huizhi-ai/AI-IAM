package com.mcpgateway.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mcpgateway.audit.ToolAuditService;
import com.mcpgateway.common.BusinessException;
import com.mcpgateway.security.IamAuthInterceptor;
import com.mcpgateway.security.IamPrincipal;
import com.mcpgateway.tools.McpInputSchemas;
import com.mcpgateway.tools.McpTool;
import com.mcpgateway.tools.ToolRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MCP 协议入口：
 * <ul>
 *   <li>Streamable HTTP（MCP 2025-03-26）：{@code POST /mcp} 直接 JSON-RPC 响应（通知返回 202）；{@code GET /mcp} 可建立持久 SSE 流。</li>
 *   <li>经典 HTTP+SSE（MCP 2024-11-05）：{@code GET /sse} 保持长连接并下发 {@code /mcp?sessionId=...}，{@code POST /mcp?sessionId=...} 经 SSE {@code event: message} 推送并返回 202。</li>
 *   <li>按调用方 Scope 过滤 {@code tools/list}，并处理 {@code notifications/*}。</li>
 * </ul>
 */
@RestController
public class McpController {

	private static final String PROTOCOL_2025 = "2025-03-26";
	private static final String PROTOCOL_2024 = "2024-11-05";
	private static final List<String> SUPPORTED_PROTOCOLS = List.of(PROTOCOL_2025, PROTOCOL_2024);

	private final ToolRegistry toolRegistry;
	private final ToolAuditService auditService;
	private final ObjectMapper objectMapper;
	private final McpSseSessionRegistry sessionRegistry;

	public McpController(ToolRegistry toolRegistry, ToolAuditService auditService, ObjectMapper objectMapper) {
		this(toolRegistry, auditService, objectMapper, new McpSseSessionRegistry());
	}

	@Autowired
	public McpController(ToolRegistry toolRegistry, ToolAuditService auditService,
			ObjectMapper objectMapper, McpSseSessionRegistry sessionRegistry) {
		this.toolRegistry = toolRegistry;
		this.auditService = auditService;
		this.objectMapper = objectMapper;
		this.sessionRegistry = sessionRegistry;
	}

	@GetMapping(value = "/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public SseEmitter sse(HttpServletRequest http) {
		IamPrincipal principal = IamAuthInterceptor.require(http);
		return sessionRegistry.open("/mcp", principal.tenantId(), principal.subject()).emitter();
	}

	@GetMapping(value = "/mcp", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public ResponseEntity<SseEmitter> streamableSse(HttpServletRequest http) {
		IamPrincipal principal = IamAuthInterceptor.require(http);
		var registered = sessionRegistry.open(null, principal.tenantId(), principal.subject());
		return ResponseEntity.ok()
				.header("Mcp-Session-Id", registered.sessionId())
				.body(registered.emitter());
	}

	@PostMapping("/mcp")
	public ResponseEntity<?> handleHttp(
			@RequestBody JsonNode body,
			@RequestParam(value = "sessionId", required = false) String sessionId,
			@RequestHeader(value = "Mcp-Session-Id", required = false) String headerSessionId,
			HttpServletRequest http) {
		IamPrincipal principal = IamAuthInterceptor.require(http);
		String querySessionId = StringUtils.hasText(sessionId) ? sessionId.trim() : null;
		String streamableHeaderSessionId = StringUtils.hasText(headerSessionId) ? headerSessionId.trim() : null;
		String validateSessionId = querySessionId != null ? querySessionId : streamableHeaderSessionId;
		// 先校验会话再执行工具调用，防止过期/越权 sessionId 重复触发有副作用的 tools/call。
		if (validateSessionId != null
				&& !sessionRegistry.exists(validateSessionId, principal.tenantId(), principal.subject())) {
			return ResponseEntity.status(HttpStatus.NOT_FOUND)
					.body(Map.of("error", "Unknown or expired MCP SSE sessionId"));
		}

		String method = body.path("method").asText("");
		JsonNode id = body.get("id");
		if (isNotification(method, id)) {
			if (streamableHeaderSessionId != null) {
				return ResponseEntity.accepted().header("Mcp-Session-Id", streamableHeaderSessionId).build();
			}
			return ResponseEntity.accepted().build();
		}

		Map<String, Object> rpcResponse = dispatch(principal, body, method, id);
		// 经典 2024-11-05 HTTP+SSE (?sessionId=...) 通过长连接推送响应并返回 202；
		// 2025-03-26 Streamable HTTP (Mcp-Session-Id 请求头或无会话) 直接同步返回 JSON 响应体。
		if (querySessionId != null) {
			boolean sent = sessionRegistry.sendMessage(
					querySessionId, principal.tenantId(), principal.subject(), rpcResponse, objectMapper);
			if (!sent) {
				return ResponseEntity.status(HttpStatus.GONE)
						.body(Map.of("error", "MCP SSE session closed"));
			}
			return ResponseEntity.accepted().header("Mcp-Session-Id", querySessionId).build();
		}
		if (streamableHeaderSessionId != null) {
			return ResponseEntity.ok().header("Mcp-Session-Id", streamableHeaderSessionId).body(rpcResponse);
		}
		return ResponseEntity.ok(rpcResponse);
	}

	/** 兼容直接调用的同步 JSON-RPC 入口（供单测与 Streamable HTTP 共用）。 */
	public Map<String, Object> handle(JsonNode body, HttpServletRequest http) {
		IamPrincipal principal = IamAuthInterceptor.require(http);
		String method = body.path("method").asText("");
		JsonNode id = body.get("id");
		if (isNotification(method, id)) {
			Map<String, Object> ack = new LinkedHashMap<>();
			ack.put("jsonrpc", "2.0");
			ack.put("acknowledged", true);
			return ack;
		}
		return dispatch(principal, body, method, id);
	}

	private Map<String, Object> dispatch(IamPrincipal principal, JsonNode body, String method, JsonNode id) {
		try {
			Object result = switch (method) {
				case "initialize" -> Map.of(
						"protocolVersion", negotiateProtocol(body.path("params").path("protocolVersion").asText("")),
						"serverInfo", Map.of("name", "mcp-gateway", "version", "0.2.0"),
						"capabilities", Map.of("tools", Map.of("listChanged", false)));
				case "ping" -> Map.of();
				case "tools/list" -> Map.of("tools", listTools(principal));
				case "tools/call" -> callTool(principal, body.path("params"));
				default -> throw BusinessException.badRequest("Unsupported method: " + method);
			};
			Map<String, Object> response = new LinkedHashMap<>();
			response.put("jsonrpc", "2.0");
			response.put("id", id);
			response.put("result", result);
			return response;
		}
		catch (BusinessException ex) {
			Map<String, Object> response = new LinkedHashMap<>();
			response.put("jsonrpc", "2.0");
			response.put("id", id);
			response.put("error", Map.of("code", ex.getCode(), "message", ex.getMessage()));
			return response;
		}
	}

	private static boolean isNotification(String method, JsonNode id) {
		if (!StringUtils.hasText(method)) {
			return false;
		}
		return method.startsWith("notifications/") || id == null || id.isNull();
	}

	private static String negotiateProtocol(String requested) {
		if (StringUtils.hasText(requested) && SUPPORTED_PROTOCOLS.contains(requested.trim())) {
			return requested.trim();
		}
		return PROTOCOL_2025;
	}

	private ArrayNode listTools(IamPrincipal principal) {
		ArrayNode array = objectMapper.createArrayNode();
		for (McpTool tool : toolRegistry.list()) {
			if (principal != null && StringUtils.hasText(tool.requiredScope())
					&& !principal.hasScope(tool.requiredScope())) {
				continue;
			}
			ObjectNode node = array.addObject();
			node.put("name", tool.name());
			node.put("description", tool.description());
			node.put("requiredScope", tool.requiredScope());
			node.set("inputSchema", McpInputSchemas.schema(tool.inputType(), objectMapper));
		}
		return array;
	}

	private JsonNode callTool(IamPrincipal principal, JsonNode params) {
		String name = params.path("name").asText();
		JsonNode arguments = params.path("arguments");
		McpTool tool = toolRegistry.require(name);
		if (!principal.hasScope(tool.requiredScope())) {
			auditService.record(principal, name, String.valueOf(arguments), false, "missing scope");
			throw BusinessException.forbidden("Missing scope: " + tool.requiredScope());
		}
		try {
			JsonNode result = tool.call(principal, arguments);
			auditService.record(principal, name, String.valueOf(arguments), true, null);
			return objectMapper.valueToTree(Map.of("content",
					List.of(Map.of("type", "text", "text", result.toString()))));
		}
		catch (RuntimeException ex) {
			auditService.record(principal, name, String.valueOf(arguments), false, ex.getMessage());
			throw ex;
		}
	}
}
