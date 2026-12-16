package com.iam.controller;

import com.iam.dto.TokenIntrospectResponse;
import com.iam.security.InternalApiAuth;
import com.iam.security.RequireInternalScope;
import com.iam.service.AgentApiKeyService;
import com.iam.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * APISIX forward-auth：只看状态码和响应头，不包 ApiResponse。
 * {@code X-Internal-Api-Key} 由 {@link com.iam.security.InternalApiKeyInterceptor} 统一校验。
 * GET 即可，Authorization 里带 JWT 或 sk_live_。
 * 可选 query：audience、scope。工作流路由必须带 scope=ai.workflow.invoke。
 * LiteLLM：x-litellm-customer-id=租户，x-litellm-end-user-id=用户（无用户时回落到租户）。
 */
@RestController
@RequestMapping("/api/v1/internal")
@RequireInternalScope(InternalApiAuth.SCOPE_AUTH_VERIFY)
@RequiredArgsConstructor
public class InternalForwardAuthController {

	private final AgentApiKeyService agentApiKeyService;
	private final AuthService authService;

	@RequestMapping(value = "/forward-auth", method = {RequestMethod.GET, RequestMethod.POST})
	public ResponseEntity<Void> forwardAuth(
			HttpServletRequest request,
			@RequestParam(value = "audience", required = false) String expectedAudience,
			@RequestParam(value = "app", required = false) String expectedApp,
			@RequestParam(value = "scope", required = false) String requiredScope) {
		String token = extractBearer(request.getHeader(HttpHeaders.AUTHORIZATION));
		if (!StringUtils.hasText(token)) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		TokenIntrospectResponse data = token.startsWith(AgentApiKeyService.PREFIX)
				? agentApiKeyService.introspect(token)
				: authService.introspectToken(token);
		if (data == null || !data.isActive()) {
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		if (StringUtils.hasText(expectedAudience) && !expectedAudience.equals(data.getAud())) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		if (StringUtils.hasText(expectedApp) && !expectedApp.equals(data.getApp())) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		if (StringUtils.hasText(requiredScope) && !hasScope(data, requiredScope)) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		String tenant = data.getTenantId() == null ? "" : data.getTenantId().toString();
		String user = data.getUserId() == null ? "" : data.getUserId().toString();
		String agentId = data.getAgentId() == null ? "" : data.getAgentId().toString();
		String agentCode = data.getAgentCode() == null ? "" : data.getAgentCode();
		String delegationMode = StringUtils.hasText(data.getDelegationMode())
				? data.getDelegationMode()
				: (token.startsWith(AgentApiKeyService.PREFIX) ? "ON_BEHALF_OF" : "HUMAN");
		String actorSubject = data.getActorSubject() == null ? "" : data.getActorSubject();
		String endUser = StringUtils.hasText(user) ? user : tenant;
		String scope = data.getScope() == null ? "" : String.join(" ", data.getScope());
		String amr = data.getAmr() == null ? "" : String.join(" ", data.getAmr());
		String jti = data.getJti() == null ? "" : data.getJti();
		return ResponseEntity.ok()
				.header("X-Tenant-Id", tenant)
				.header("X-User-Id", user)
				.header("X-Agent-Id", agentId)
				.header("X-Agent-Code", agentCode)
				.header("X-Delegation-Mode", delegationMode)
				.header("X-IAM-Actor", actorSubject)
				.header("X-IAM-Jti", jti)
				.header("X-IAM-Aud", data.getAud() == null ? "" : data.getAud())
				.header("X-IAM-Scope", scope)
				.header("X-IAM-AMR", amr)
				.header("X-LiteLLM-User", tenant)
				.header("x-litellm-customer-id", tenant)
				.header("x-litellm-end-user-id", endUser)
				.build();
	}

	private static boolean hasScope(TokenIntrospectResponse data, String requiredScope) {
		if (data.getScope() != null && data.getScope().contains(requiredScope)) {
			return true;
		}
		return data.getPermissions() != null && data.getPermissions().contains(requiredScope);
	}

	static String extractBearer(String authorization) {
		if (!StringUtils.hasText(authorization)) {
			return null;
		}
		String value = authorization.trim();
		if (value.regionMatches(true, 0, "Bearer ", 0, 7)) {
			return value.substring(7).trim();
		}
		return value;
	}
}
