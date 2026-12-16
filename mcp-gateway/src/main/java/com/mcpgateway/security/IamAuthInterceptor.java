package com.mcpgateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mcpgateway.common.ApiResponse;
import com.mcpgateway.common.BusinessException;
import com.mcpgateway.common.ErrorCodes;
import com.mcpgateway.config.McpProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class IamAuthInterceptor implements HandlerInterceptor {

	public static final String PRINCIPAL_ATTR = "iam.principal";

	private final IamTokenVerifier verifier;
	private final McpProperties properties;
	private final ObjectMapper objectMapper;

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
			throws Exception {
		if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
			return true;
		}
		try {
			IamPrincipal trusted = tryTrustedGatewayPrincipal(request);
			if (trusted != null) {
				request.setAttribute(PRINCIPAL_ATTR, trusted);
				return true;
			}
			String authorization = request.getHeader("Authorization");
			if (!StringUtils.hasText(authorization) || !authorization.startsWith("Bearer ")) {
				throw BusinessException.unauthorized("Not authenticated or token expired");
			}
			IamPrincipal principal = verifier.verify(authorization.substring(7).trim(), properties.getIam().getAudience());
			request.setAttribute(PRINCIPAL_ATTR, principal);
			return true;
		}
		catch (BusinessException ex) {
			response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			response.setCharacterEncoding(StandardCharsets.UTF_8.name());
			response.setContentType(MediaType.APPLICATION_JSON_VALUE);
			objectMapper.writeValue(response.getWriter(), ApiResponse.fail(ErrorCodes.UNAUTHORIZED, ex.getMessage()));
			return false;
		}
	}

	/** 当配置 trustGatewayHeaders=true 且内部密钥匹配时，直接消费 APISIX forward-auth 头，避免二次 introspect。 */
	private IamPrincipal tryTrustedGatewayPrincipal(HttpServletRequest request) {
		McpProperties.Iam iam = properties.getIam();
		if (iam == null || !iam.isTrustGatewayHeaders()) {
			return null;
		}
		String expectedKey = StringUtils.hasText(iam.getGatewayInternalApiKey())
				? iam.getGatewayInternalApiKey()
				: iam.getInternalApiKey();
		if (!StringUtils.hasText(expectedKey)) {
			return null;
		}
		String key = request.getHeader("X-Internal-Api-Key");
		if (!StringUtils.hasText(key) || !MessageDigest.isEqual(
				expectedKey.getBytes(StandardCharsets.UTF_8),
				key.getBytes(StandardCharsets.UTF_8))) {
			return null;
		}
		String aud = request.getHeader("X-IAM-Aud");
		String userStr = request.getHeader("X-User-Id");
		if (!StringUtils.hasText(aud) || !StringUtils.hasText(userStr)) {
			return null;
		}
		if (!iam.getAudience().equals(aud.trim())) {
			throw BusinessException.unauthorized("Invalid audience");
		}
		List<String> scopes = parseList(request.getHeader("X-IAM-Scope"));
		return new IamPrincipal(
				parseUuid(userStr),
				parseUuid(request.getHeader("X-Tenant-Id")),
				aud.trim(),
				scopes,
				trimToNull(request.getHeader("X-IAM-Jti")),
				parseUuid(request.getHeader("X-Agent-Id")),
				trimToNull(request.getHeader("X-Agent-Code")),
				trimToNull(request.getHeader("X-Delegation-Mode")),
				trimToNull(request.getHeader("X-IAM-Actor")));
	}

	private static String trimToNull(String raw) {
		return StringUtils.hasText(raw) ? raw.trim() : null;
	}

	private static List<String> parseList(String raw) {
		if (!StringUtils.hasText(raw)) {
			return List.of();
		}
		return Arrays.stream(raw.trim().split("\\s+")).filter(StringUtils::hasText).toList();
	}

	private static UUID parseUuid(String raw) {
		if (!StringUtils.hasText(raw)) {
			return null;
		}
		try {
			return UUID.fromString(raw.trim());
		}
		catch (IllegalArgumentException ex) {
			return null;
		}
	}

	public static IamPrincipal require(HttpServletRequest request) {
		Object value = request.getAttribute(PRINCIPAL_ATTR);
		if (value instanceof IamPrincipal principal) {
			return principal;
		}
		throw BusinessException.unauthorized("Not authenticated or token expired");
	}
}
