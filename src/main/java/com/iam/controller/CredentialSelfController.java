package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.common.BusinessException;
import com.iam.dto.CredentialSelfResponse;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.service.AgentApiKeyService;
import com.iam.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 智能体用自己的执行凭证查询受众和 Scope。不走管理面 portal 票，也不要求内部 API 密钥。
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class CredentialSelfController {

	private final AgentApiKeyService agentApiKeyService;
	private final AuthService authService;

	@GetMapping("/credential")
	public ApiResponse<CredentialSelfResponse> credential(HttpServletRequest request) {
		String token = InternalForwardAuthController.extractBearer(request.getHeader(HttpHeaders.AUTHORIZATION));
		if (!StringUtils.hasText(token)) {
			throw BusinessException.unauthorized("Missing access token");
		}
		TokenIntrospectResponse data = token.startsWith(AgentApiKeyService.PREFIX)
				? agentApiKeyService.introspect(token)
				: authService.introspectToken(token);
		return ApiResponse.ok(CredentialSelfResponse.from(data));
	}
}
