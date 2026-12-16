package com.iam.oauth;

import com.iam.common.BusinessException;
import com.iam.domain.AuthorizationCode;
import com.iam.domain.Client;
import com.iam.domain.ClientRedirectUri;
import com.iam.domain.Permission;
import com.iam.domain.User;
import com.iam.dto.LoginResponse;
import com.iam.dto.TokenExchangeRequest;
import com.iam.mapper.AuthorizationCodeMapper;
import com.iam.mapper.ClientMapper;
import com.iam.mapper.ClientRedirectUriMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.UserMapper;
import com.iam.service.AuthService;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OAuthServiceTest {

	@Mock
	private ClientMapper clientMapper;
	@Mock
	private ClientRedirectUriMapper redirectUriMapper;
	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private AuthorizationCodeMapper authorizationCodeMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private AuthService authService;

	@InjectMocks
	private OAuthService oAuthService;

	@Test
	void authorize_requiresPkceAndPersistsCode() {
		Client client = confidentialClient();
		client.setClientType("PUBLIC");
		client.setRequirePkce(true);
		client.setGrantTypes("authorization_code,refresh_token");
		when(clientMapper.findEnabledByClientId("portal-web")).thenReturn(client);
		ClientRedirectUri uri = new ClientRedirectUri();
		uri.setRedirectUri("http://localhost:8011/oauth/callback");
		when(redirectUriMapper.findByClientId(client.getId())).thenReturn(List.of(uri));
		when(authorizationCodeMapper.insert(any())).thenReturn(1);

		String redirect = oAuthService.authorize(TestFixtures.USER_ID, TestFixtures.TENANT_ID, "portal-web",
				"http://localhost:8011/oauth/callback", "ai.chat", "xyz", "challenge", "S256");

		assertThat(redirect).contains("code=").contains("state=xyz");
		ArgumentCaptor<AuthorizationCode> captor = ArgumentCaptor.forClass(AuthorizationCode.class);
		verify(authorizationCodeMapper).insert(captor.capture());
		assertThat(captor.getValue().getCodeChallenge()).isEqualTo("challenge");
		verify(authService).assertLivePrincipal(TestFixtures.USER_ID, TestFixtures.TENANT_ID);
	}

	@Test
	void token_clientCredentials_rejected() {
		OAuthTokenRequest request = new OAuthTokenRequest();
		request.setGrantType("client_credentials");
		request.setClientId("ai-gateway");
		request.setClientSecret("secret");

		assertThatThrownBy(() -> oAuthService.token(request))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("Agent Keys");
	}

	@Test
	void token_authorizationCode_verifiesPkce() {
		String verifier = "verifier-value-which-is-long-enough";
		String challenge = pkceS256(verifier);
		Client client = confidentialClient();
		client.setClientType("PUBLIC");
		client.setClientSecretHash(null);
		AuthorizationCode stored = new AuthorizationCode();
		stored.setId(UUID.randomUUID());
		stored.setClientId(client.getId());
		stored.setUserId(TestFixtures.USER_ID);
		stored.setTenantId(TestFixtures.TENANT_ID);
		stored.setRedirectUri("http://localhost:8011/oauth/callback");
		stored.setCodeChallenge(challenge);
		stored.setExpiresAt(OffsetDateTime.now().plusMinutes(4));
		when(authorizationCodeMapper.findByCodeHash(any())).thenReturn(stored);
		when(clientMapper.findById(client.getId())).thenReturn(client);
		when(authorizationCodeMapper.consume(eq(stored.getId()), any())).thenReturn(1);
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(authService.issueLoginForUser(any(User.class), eq(TestFixtures.TENANT_ID), eq(null), eq(client.getId())))
				.thenReturn(new LoginResponse("portal-token", "refresh", 1800L, null));

		OAuthTokenRequest request = new OAuthTokenRequest();
		request.setGrantType("authorization_code");
		request.setCode("raw-code");
		request.setRedirectUri("http://localhost:8011/oauth/callback");
		request.setClientId(client.getClientId());
		request.setCodeVerifier(verifier);

		OAuthTokenResponse response = oAuthService.token(request);
		assertThat(response.getAccessToken()).isEqualTo("portal-token");
		assertThat(response.getRefreshToken()).isEqualTo("refresh");
	}

	@Test
	void token_authorizationCode_filtersUserPermissionsByStoredScopes() {
		String verifier = "verifier-value-which-is-long-enough";
		String challenge = pkceS256(verifier);
		Client client = confidentialClient();
		client.setClientType("PUBLIC");
		client.setClientSecretHash(null);
		AuthorizationCode stored = new AuthorizationCode();
		stored.setId(UUID.randomUUID());
		stored.setClientId(client.getId());
		stored.setUserId(TestFixtures.USER_ID);
		stored.setTenantId(TestFixtures.TENANT_ID);
		stored.setRedirectUri("http://localhost:8011/oauth/callback");
		stored.setScopes("ai.chat");
		stored.setCodeChallenge(challenge);
		stored.setExpiresAt(OffsetDateTime.now().plusMinutes(4));
		when(authorizationCodeMapper.findByCodeHash(any())).thenReturn(stored);
		when(clientMapper.findById(client.getId())).thenReturn(client);
		when(authorizationCodeMapper.consume(eq(stored.getId()), any())).thenReturn(1);
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		com.iam.dto.UserResponse userResp = new com.iam.dto.UserResponse();
		userResp.setPermissions(List.of("ai.chat"));
		when(authService.issueLoginForUser(any(User.class), eq(TestFixtures.TENANT_ID), eq(null),
				eq(client.getId()), eq(List.of("ai.chat"))))
				.thenReturn(new LoginResponse("scoped-token", "refresh", 1800L, userResp));

		OAuthTokenRequest request = new OAuthTokenRequest();
		request.setGrantType("authorization_code");
		request.setCode("raw-code");
		request.setRedirectUri("http://localhost:8011/oauth/callback");
		request.setClientId(client.getClientId());
		request.setCodeVerifier(verifier);

		OAuthTokenResponse response = oAuthService.token(request);
		assertThat(response.getAccessToken()).isEqualTo("scoped-token");
		assertThat(response.getScope()).isEqualTo("ai.chat");
		verify(authService).issueLoginForUser(any(User.class), eq(TestFixtures.TENANT_ID), eq(null),
				eq(client.getId()), eq(List.of("ai.chat")));
	}

	@Test
	void tokenExchange_emptyScopeUsesClientScopesAsCap() {
		Client client = confidentialClient();
		client.setClientId("mcp-gateway");
		when(clientMapper.findEnabledByClientId("mcp-gateway")).thenReturn(client);
		when(passwordEncoder.matches("secret", "hash")).thenReturn(true);
		when(permissionMapper.findByClientId(client.getId())).thenReturn(List.of(
				permission("agent.notes.read"),
				permission("agent.desk.read"),
				permission("agent.desk.propose")));
		when(authService.requirePortalAccessToken("portal-token"))
				.thenReturn(new AuthService.UsableAccess(TestFixtures.USER_ID, TestFixtures.TENANT_ID, "portal"));
		when(authService.exchange(eq(TestFixtures.USER_ID), any(TokenExchangeRequest.class)))
				.thenReturn(new LoginResponse("mcp-token", null, 1800L, null));

		OAuthTokenRequest request = new OAuthTokenRequest();
		request.setGrantType(OAuthService.GRANT_TOKEN_EXCHANGE);
		request.setClientId("mcp-gateway");
		request.setClientSecret("secret");
		request.setSubjectToken("portal-token");
		request.setAudience("mcp");

		assertThat(oAuthService.token(request).getAccessToken()).isEqualTo("mcp-token");
		ArgumentCaptor<TokenExchangeRequest> captor = ArgumentCaptor.forClass(TokenExchangeRequest.class);
		verify(authService).exchange(eq(TestFixtures.USER_ID), captor.capture());
		assertThat(captor.getValue().getScope()).isNull();
		assertThat(captor.getValue().getAllowedScope())
				.contains("agent.notes.read")
				.contains("agent.desk.read")
				.contains("agent.desk.propose");
		assertThat(captor.getValue().getAudience()).isEqualTo("mcp");
	}

	@Test
	void tokenExchange_rejectsRevokedSubjectToken() {
		Client client = confidentialClient();
		client.setClientId("mcp-gateway");
		when(clientMapper.findEnabledByClientId("mcp-gateway")).thenReturn(client);
		when(passwordEncoder.matches("secret", "hash")).thenReturn(true);
		when(authService.requirePortalAccessToken("revoked-token"))
				.thenThrow(BusinessException.unauthorized("Token has been revoked"));

		OAuthTokenRequest request = new OAuthTokenRequest();
		request.setGrantType(OAuthService.GRANT_TOKEN_EXCHANGE);
		request.setClientId("mcp-gateway");
		request.setClientSecret("secret");
		request.setSubjectToken("revoked-token");
		request.setAudience("mcp");

		assertThatThrownBy(() -> oAuthService.token(request))
				.hasMessageContaining("revoked");
	}

	@Test
	void tokenExchange_rejectsNonPortalSubject() {
		Client client = confidentialClient();
		client.setClientId("ai-gateway");
		when(clientMapper.findEnabledByClientId("ai-gateway")).thenReturn(client);
		when(passwordEncoder.matches("secret", "hash")).thenReturn(true);
		when(authService.requirePortalAccessToken("desk-token"))
				.thenThrow(BusinessException.forbidden("portal audience required"));

		OAuthTokenRequest request = new OAuthTokenRequest();
		request.setGrantType(OAuthService.GRANT_TOKEN_EXCHANGE);
		request.setClientId("ai-gateway");
		request.setClientSecret("secret");
		request.setSubjectToken("desk-token");
		request.setAudience("ai");

		assertThatThrownBy(() -> oAuthService.token(request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("portal audience required");
	}

	@Test
	void token_unknownGrant_rejected() {
		OAuthTokenRequest request = new OAuthTokenRequest();
		request.setGrantType("password");
		assertThatThrownBy(() -> oAuthService.token(request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("unsupported grant_type");
	}

	@Test
	void token_authorizationCode_ignoresStandardOidcScopes() {
		String verifier = "verifier-value-which-is-long-enough";
		String challenge = pkceS256(verifier);
		Client client = confidentialClient();
		client.setClientType("PUBLIC");
		client.setClientSecretHash(null);
		AuthorizationCode stored = new AuthorizationCode();
		stored.setId(UUID.randomUUID());
		stored.setClientId(client.getId());
		stored.setUserId(TestFixtures.USER_ID);
		stored.setTenantId(TestFixtures.TENANT_ID);
		stored.setRedirectUri("http://localhost:8011/oauth/callback");
		stored.setScopes("openid profile email");
		stored.setCodeChallenge(challenge);
		stored.setExpiresAt(OffsetDateTime.now().plusMinutes(4));
		when(authorizationCodeMapper.findByCodeHash(any())).thenReturn(stored);
		when(clientMapper.findById(client.getId())).thenReturn(client);
		when(authorizationCodeMapper.consume(eq(stored.getId()), any())).thenReturn(1);
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(authService.issueLoginForUser(any(User.class), eq(TestFixtures.TENANT_ID), eq(null), eq(client.getId())))
				.thenReturn(new LoginResponse("full-portal-token", "refresh", 1800L, null));

		OAuthTokenRequest request = new OAuthTokenRequest();
		request.setGrantType("authorization_code");
		request.setCode("raw-code");
		request.setRedirectUri("http://localhost:8011/oauth/callback");
		request.setClientId(client.getClientId());
		request.setCodeVerifier(verifier);

		OAuthTokenResponse response = oAuthService.token(request);
		assertThat(response.getAccessToken()).isEqualTo("full-portal-token");
		verify(authService).issueLoginForUser(any(User.class), eq(TestFixtures.TENANT_ID), eq(null), eq(client.getId()));
	}

	@Test
	void token_authorizationCode_stripsOidcScopesWhileKeepingBusinessScopes() {
		String verifier = "verifier-value-which-is-long-enough";
		String challenge = pkceS256(verifier);
		Client client = confidentialClient();
		client.setClientType("PUBLIC");
		client.setClientSecretHash(null);
		AuthorizationCode stored = new AuthorizationCode();
		stored.setId(UUID.randomUUID());
		stored.setClientId(client.getId());
		stored.setUserId(TestFixtures.USER_ID);
		stored.setTenantId(TestFixtures.TENANT_ID);
		stored.setRedirectUri("http://localhost:8011/oauth/callback");
		stored.setScopes("openid ai.chat profile");
		stored.setCodeChallenge(challenge);
		stored.setExpiresAt(OffsetDateTime.now().plusMinutes(4));
		when(authorizationCodeMapper.findByCodeHash(any())).thenReturn(stored);
		when(clientMapper.findById(client.getId())).thenReturn(client);
		when(authorizationCodeMapper.consume(eq(stored.getId()), any())).thenReturn(1);
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(authService.issueLoginForUser(any(User.class), eq(TestFixtures.TENANT_ID), eq(null),
				eq(client.getId()), eq(List.of("ai.chat"))))
				.thenReturn(new LoginResponse("scoped-token", "refresh", 1800L, null));

		OAuthTokenRequest request = new OAuthTokenRequest();
		request.setGrantType("authorization_code");
		request.setCode("raw-code");
		request.setRedirectUri("http://localhost:8011/oauth/callback");
		request.setClientId(client.getClientId());
		request.setCodeVerifier(verifier);

		assertThat(oAuthService.token(request).getAccessToken()).isEqualTo("scoped-token");
	}

	private static Client confidentialClient() {
		Client client = new Client();
		client.setId(UUID.randomUUID());
		client.setTenantId(TestFixtures.TENANT_ID);
		client.setClientId("ai-gateway");
		client.setClientSecretHash("hash");
		client.setClientType("CONFIDENTIAL");
		client.setGrantTypes("client_credentials," + OAuthService.GRANT_TOKEN_EXCHANGE);
		client.setRequirePkce(false);
		client.setEnabled(true);
		return client;
	}

	private static Permission permission(String code) {
		Permission permission = new Permission();
		permission.setId(UUID.randomUUID());
		permission.setCode(code);
		return permission;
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
}
