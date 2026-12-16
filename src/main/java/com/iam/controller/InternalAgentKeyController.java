package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.common.BusinessException;
import com.iam.dto.AgentApiKeyIntrospectRequest;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.security.InternalApiAuth;
import com.iam.security.RequireInternalScope;
import com.iam.service.AgentApiKeyService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 内部 Agent Key 自省接口；{@code X-Internal-Api-Key} 由 {@link com.iam.security.InternalApiKeyInterceptor} 统一校验。 */
@RestController
@RequestMapping("/api/v1/internal")
@RequireInternalScope(InternalApiAuth.SCOPE_AUTH_VERIFY)
@RequiredArgsConstructor
public class InternalAgentKeyController {

	private final AgentApiKeyService agentApiKeyService;

	@PostMapping("/agent-keys/introspect")
	public ApiResponse<TokenIntrospectResponse> introspect(
			HttpServletRequest http,
			@Valid @RequestBody(required = false) AgentApiKeyIntrospectRequest request) {
		String raw = request != null ? request.getApiKey() : null;
		if (!StringUtils.hasText(raw)) {
			raw = InternalForwardAuthController.extractBearer(http.getHeader(HttpHeaders.AUTHORIZATION));
		}
		if (!StringUtils.hasText(raw)) {
			throw BusinessException.badRequest("apiKey or Authorization Bearer is required");
		}
		return ApiResponse.ok(agentApiKeyService.introspect(raw));
	}
}
