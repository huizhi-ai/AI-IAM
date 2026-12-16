package com.iam.oauth;

import com.iam.common.BusinessException;
import com.iam.common.TokenHashes;
import com.iam.domain.AuthorizationCode;
import com.iam.domain.Client;
import com.iam.domain.ClientRedirectUri;
import com.iam.domain.Permission;
import com.iam.domain.User;
import com.iam.dto.LoginResponse;
import com.iam.dto.RefreshRequest;
import com.iam.dto.TokenExchangeRequest;
import com.iam.mapper.AuthorizationCodeMapper;
import com.iam.mapper.ClientMapper;
import com.iam.mapper.ClientRedirectUriMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.UserMapper;
import com.iam.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** 最小 OIDC：authorize+PKCE、refresh、RFC 8693 token-exchange。机器调用走 Agent Key。 */
@Service
@RequiredArgsConstructor
public class OAuthService {

	public static final String GRANT_TOKEN_EXCHANGE = "urn:ietf:params:oauth:grant-type:token-exchange";
	/** OIDC 协议身份声明类标准 scope，不等同于 IAM 业务/网关权限码，不应作为授权过滤白名单。 */
	private static final Set<String> OIDC_STANDARD_SCOPES = Set.of(
			"openid", "profile", "email", "address", "phone", "offline_access");

	private final ClientMapper clientMapper;
	private final ClientRedirectUriMapper redirectUriMapper;
	private final PermissionMapper permissionMapper;
	private final AuthorizationCodeMapper authorizationCodeMapper;
	private final UserMapper userMapper;
	private final PasswordEncoder passwordEncoder;
	private final AuthService authService;
	private final SecureRandom secureRandom = new SecureRandom();

	@Transactional
	public String authorize(UUID userId, UUID tenantId, String clientId, String redirectUri, String scope,
			String state, String codeChallenge, String codeChallengeMethod) {
		Client client = requireClient(clientId);
		if (!allowsGrant(client, "authorization_code")) {
			throw BusinessException.badRequest("client does not allow authorization_code");
		}
		assertRedirectAllowed(client.getId(), redirectUri);
		if (Boolean.TRUE.equals(client.getRequirePkce()) && !StringUtils.hasText(codeChallenge)) {
			throw BusinessException.badRequest("PKCE code_challenge required");
		}
		authService.assertLivePrincipal(userId, tenantId != null ? tenantId : client.getTenantId());
		byte[] bytes = new byte[32];
		secureRandom.nextBytes(bytes);
		String code = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		AuthorizationCode row = new AuthorizationCode();
		row.setId(UUID.randomUUID());
		row.setTenantId(client.getTenantId());
		row.setUserId(userId);
		row.setClientId(client.getId());
		row.setCodeHash(TokenHashes.sha256Hex(code));
		row.setRedirectUri(redirectUri);
		row.setScopes(scope);
		row.setCodeChallenge(codeChallenge);
		row.setCodeChallengeMethod(StringUtils.hasText(codeChallengeMethod) ? codeChallengeMethod : "S256");
		row.setExpiresAt(OffsetDateTime.now().plusMinutes(5));
		authorizationCodeMapper.insert(row);
		UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(redirectUri).queryParam("code", code);
		if (StringUtils.hasText(state)) {
			builder.queryParam("state", state);
		}
		return builder.build(true).toUriString();
	}

	@Transactional
	public OAuthTokenResponse token(OAuthTokenRequest request) {
		String grant = request.getGrantType() == null ? "" : request.getGrantType().trim();
		return switch (grant) {
			case "authorization_code" -> toPortalToken(tokenByCode(request));
			case "refresh_token" -> {
				RefreshRequest refreshRequest = new RefreshRequest();
				refreshRequest.setRefreshToken(request.getRefreshToken());
				yield toPortalToken(authService.refresh(refreshRequest));
			}
			case "client_credentials" -> throw BusinessException.badRequest(
					"client_credentials is not supported; use tenant Agent Keys for machine access");
			case GRANT_TOKEN_EXCHANGE, "token-exchange" -> tokenExchange(request);
			default -> throw BusinessException.badRequest("unsupported grant_type");
		};
	}

	private LoginResponse tokenByCode(OAuthTokenRequest request) {
		AuthorizationCode stored = authorizationCodeMapper.findByCodeHash(TokenHashes.sha256Hex(request.getCode()));
		if (stored == null || stored.getConsumedAt() != null || stored.getExpiresAt().isBefore(OffsetDateTime.now())) {
			throw BusinessException.unauthorized("Invalid authorization code");
		}
		Client client = requireClientByRecordId(stored.getClientId(), request.getClientId(), request.getClientSecret());
		if (!stored.getRedirectUri().equals(request.getRedirectUri())) {
			throw BusinessException.badRequest("redirect_uri mismatch");
		}
		if (StringUtils.hasText(stored.getCodeChallenge())) {
			assertPkce(stored, request.getCodeVerifier());
		}
		if (authorizationCodeMapper.consume(stored.getId(), OffsetDateTime.now()) != 1) {
			throw BusinessException.unauthorized("Invalid authorization code");
		}
		User user = userMapper.findById(stored.getUserId());
		List<String> requestedScopes = parseScope(stored.getScopes()).stream()
				.filter(s -> !OIDC_STANDARD_SCOPES.contains(s.toLowerCase(Locale.ROOT)))
				.toList();
		if (requestedScopes.isEmpty()) {
			return authService.issueLoginForUser(user, stored.getTenantId(), null, client.getId());
		}
		return authService.issueLoginForUser(user, stored.getTenantId(), null, client.getId(), requestedScopes);
	}

	/** RFC 8693：网关拿 portal 人票换成 aud=ai|mcp 的短票；scope 必须同时落在用户权限和 client_scopes 内。 */
	private OAuthTokenResponse tokenExchange(OAuthTokenRequest request) {
		Client client = requireClient(request.getClientId());
		if ("CONFIDENTIAL".equals(client.getClientType())) {
			assertClientSecret(client, request.getClientSecret());
		}
		if (!allowsGrant(client, GRANT_TOKEN_EXCHANGE) && !allowsGrant(client, "token-exchange")) {
			throw BusinessException.badRequest("client does not allow token-exchange");
		}
		if (!StringUtils.hasText(request.getSubjectToken())) {
			throw BusinessException.badRequest("subject_token required");
		}
		AuthService.UsableAccess live = authService.requirePortalAccessToken(request.getSubjectToken().trim());
		UUID userId = live.userId();
		UUID tenantId = live.tenantId();
		List<String> clientScopes = permissionMapper.findByClientId(client.getId()).stream()
				.map(Permission::getCode)
				.toList();
		List<String> requested = parseScope(request.getScope());
		if (!requested.isEmpty() && requested.stream().anyMatch(scope -> !clientScopes.contains(scope))) {
			throw BusinessException.forbidden("Requested scope exceeds client_scopes");
		}
		TokenExchangeRequest exchange = new TokenExchangeRequest();
		exchange.setAudience(StringUtils.hasText(request.getAudience()) ? request.getAudience() : "ai");
		// 空 scope：client_scopes 只作上限，与用户权限求交；禁止把 3 条 SCOPE 当成必须全中。
		exchange.setScope(request.getScope());
		exchange.setAllowedScope(String.join(" ", clientScopes));
		exchange.setTenantId(tenantId);
		LoginResponse login = authService.exchange(userId, exchange);
		String scope = login.getUser() == null || login.getUser().getPermissions() == null
				? null
				: String.join(" ", login.getUser().getPermissions());
		return OAuthTokenResponse.fromLogin(login, scope, exchange.getAudience());
	}

	private static OAuthTokenResponse toPortalToken(LoginResponse login) {
		String scope = login.getUser() == null || login.getUser().getPermissions() == null
				? null
				: String.join(" ", login.getUser().getPermissions());
		return OAuthTokenResponse.fromLogin(login, scope, null);
	}

	private static List<String> parseScope(String scope) {
		if (!StringUtils.hasText(scope)) {
			return List.of();
		}
		return java.util.Arrays.stream(scope.trim().split("\\s+")).filter(StringUtils::hasText).distinct().toList();
	}

	private void assertPkce(AuthorizationCode stored, String verifier) {
		if (!StringUtils.hasText(verifier)) {
			throw BusinessException.badRequest("code_verifier required");
		}
		String computed = pkceS256(verifier);
		if (!computed.equals(stored.getCodeChallenge())) {
			throw BusinessException.unauthorized("PKCE verification failed");
		}
	}

	private static String pkceS256(String verifier) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private Client requireClient(String clientId) {
		if (!StringUtils.hasText(clientId)) {
			throw BusinessException.badRequest("client_id required");
		}
		Client client = clientMapper.findEnabledByClientId(clientId.trim());
		if (client == null) {
			throw BusinessException.unauthorized("Unknown client");
		}
		return client;
	}

	private Client requireClientByRecordId(UUID recordId, String clientId, String secret) {
		Client client = clientMapper.findById(recordId);
		if (client == null || (StringUtils.hasText(clientId) && !client.getClientId().equals(clientId))) {
			throw BusinessException.unauthorized("Unknown client");
		}
		if ("CONFIDENTIAL".equals(client.getClientType())) {
			assertClientSecret(client, secret);
		}
		return client;
	}

	private void assertClientSecret(Client client, String secret) {
		if (!StringUtils.hasText(secret) || !StringUtils.hasText(client.getClientSecretHash())
				|| !passwordEncoder.matches(secret, client.getClientSecretHash())) {
			throw BusinessException.unauthorized("Invalid client secret");
		}
	}

	private void assertRedirectAllowed(UUID clientRecordId, String redirectUri) {
		if (!StringUtils.hasText(redirectUri)) {
			throw BusinessException.badRequest("redirect_uri required");
		}
		boolean allowed = redirectUriMapper.findByClientId(clientRecordId).stream()
				.map(ClientRedirectUri::getRedirectUri)
				.anyMatch(redirectUri::equals);
		if (!allowed) {
			throw BusinessException.badRequest("redirect_uri not registered");
		}
	}

	private static boolean allowsGrant(Client client, String grant) {
		String grants = client.getGrantTypes() == null ? "" : client.getGrantTypes();
		return java.util.Arrays.stream(grants.split(",")).map(String::trim).anyMatch(grant::equals);
	}
}
