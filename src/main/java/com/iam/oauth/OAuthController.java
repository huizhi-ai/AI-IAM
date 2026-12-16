package com.iam.oauth;

import com.iam.common.ApiResponse;
import com.iam.common.BusinessException;
import com.iam.config.IamProperties;
import com.iam.security.AuthContext;
import com.iam.service.AuthService;
import com.iam.service.JwtService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequiredArgsConstructor
public class OAuthController {

	private final OAuthService oAuthService;
	private final JwtService jwtService;
	private final AuthService authService;
	private final IamProperties iamProperties;

	@GetMapping("/.well-known/openid-configuration")
	public Map<String, Object> discovery() {
		String issuer = iamProperties.getIssuer();
		Map<String, Object> doc = new LinkedHashMap<>();
		doc.put("issuer", issuer);
		doc.put("authorization_endpoint", issuer + "/oauth/authorize");
		doc.put("token_endpoint", issuer + "/oauth/token");
		doc.put("jwks_uri", issuer + "/.well-known/jwks.json");
		doc.put("userinfo_endpoint", issuer + "/api/v1/auth/me");
		doc.put("grant_types_supported", java.util.List.of(
				"authorization_code", "refresh_token", OAuthService.GRANT_TOKEN_EXCHANGE));
		doc.put("code_challenge_methods_supported", java.util.List.of("S256"));
		doc.put("token_endpoint_auth_methods_supported", java.util.List.of("client_secret_basic", "client_secret_post"));
		doc.put("response_types_supported", java.util.List.of("code"));
		return doc;
	}

	@GetMapping("/.well-known/jwks.json")
	public Map<String, Object> jwks() {
		return jwtService.jwks();
	}

	@GetMapping("/oauth/authorize")
	public ApiResponse<Map<String, String>> authorize(
			HttpServletRequest request,
			@RequestParam("client_id") String clientId,
			@RequestParam("redirect_uri") String redirectUri,
			@RequestParam(value = "scope", required = false) String scope,
			@RequestParam(value = "state", required = false) String state,
			@RequestParam(value = "code_challenge", required = false) String codeChallenge,
			@RequestParam(value = "code_challenge_method", required = false) String codeChallengeMethod) {
		UUID userId = requireBearerUser(request);
		String redirect = oAuthService.authorize(
				userId, AuthContext.getTenantId(), clientId, redirectUri, scope, state, codeChallenge, codeChallengeMethod);
		return ApiResponse.ok(Map.of("redirectUri", redirect));
	}

	@PostMapping(value = "/oauth/token", consumes = {MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_FORM_URLENCODED_VALUE})
	public OAuthTokenResponse token(HttpServletRequest request, @RequestBody(required = false) OAuthTokenRequest jsonBody) {
		OAuthTokenRequest body = jsonBody != null ? jsonBody : new OAuthTokenRequest();
		if (!StringUtils.hasText(body.getGrantType())) {
			body.setGrantType(request.getParameter("grant_type"));
			body.setCode(request.getParameter("code"));
			body.setRedirectUri(request.getParameter("redirect_uri"));
			body.setClientId(firstNonBlank(body.getClientId(), request.getParameter("client_id")));
			body.setClientSecret(firstNonBlank(body.getClientSecret(), request.getParameter("client_secret")));
			body.setCodeVerifier(request.getParameter("code_verifier"));
			body.setRefreshToken(request.getParameter("refresh_token"));
			body.setAudience(request.getParameter("audience"));
			body.setScope(request.getParameter("scope"));
			body.setSubjectToken(request.getParameter("subject_token"));
			body.setSubjectTokenType(request.getParameter("subject_token_type"));
		}
		applyBasicAuth(request, body);
		return oAuthService.token(body);
	}

	private UUID requireBearerUser(HttpServletRequest request) {
		String authorization = request.getHeader("Authorization");
		if (!StringUtils.hasText(authorization) || !authorization.startsWith("Bearer ")) {
			throw BusinessException.unauthorized("authorize requires portal access token");
		}
		AuthService.UsableAccess live = authService.requirePortalAccessToken(
				authorization.substring("Bearer ".length()).trim());
		AuthContext.setUserId(request, live.userId());
		AuthContext.setTenantId(request, live.tenantId());
		return live.userId();
	}

	private static void applyBasicAuth(HttpServletRequest request, OAuthTokenRequest body) {
		String header = request.getHeader("Authorization");
		if (!StringUtils.hasText(header) || !header.startsWith("Basic ")) {
			return;
		}
		try {
			String decoded = new String(java.util.Base64.getDecoder().decode(header.substring(6)));
			int colon = decoded.indexOf(':');
			if (colon > 0) {
				body.setClientId(decoded.substring(0, colon));
				body.setClientSecret(decoded.substring(colon + 1));
			}
		}
		catch (IllegalArgumentException ignored) {
			throw BusinessException.unauthorized("Invalid client basic auth");
		}
	}

	private static String firstNonBlank(String a, String b) {
		return StringUtils.hasText(a) ? a : b;
	}
}
