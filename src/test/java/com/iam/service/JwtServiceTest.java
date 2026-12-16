package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

	private JwtService jwtService;
	private UUID userId;
	private UUID tenantId;

	@BeforeEach
	void setUp() {
		IamProperties properties = new IamProperties();
		properties.setJwtSecret("iam-test-jwt-secret-change-me-32bytes!!");
		properties.setAccessTokenExpireMinutes(60);
		jwtService = new JwtService(properties);
		userId = UUID.randomUUID();
		tenantId = UUID.randomUUID();
	}

	@Test
	void createAccessToken_roundTripsClaims() {
		String token = jwtService.createAccessToken(new AccessTokenClaims(
				userId,
				tenantId,
				List.of("platform.admin", "tenant.admin"),
				List.of("desk.room.read"),
				"desk",
				"portal",
				UUID.randomUUID().toString(),
				null,
				List.of(),
				AuthService.AUTH_METHOD_PASSWORD));

		Claims claims = jwtService.parseAndValidate(token);

		assertThat(jwtService.resolveUserId(claims)).isEqualTo(userId);
		assertThat(jwtService.resolveRoles(claims)).containsExactly("platform.admin", "tenant.admin");
		assertThat(jwtService.resolvePermissions(claims)).containsExactly("desk.room.read");
		assertThat(jwtService.resolveTenantId(claims)).isEqualTo(tenantId);
		assertThat(jwtService.resolveApp(claims)).isEqualTo("desk");
		assertThat(jwtService.resolveIssuer(claims)).isEqualTo("http://localhost:8010");
		assertThat(jwtService.resolveAudience(claims)).isEqualTo("portal");
		assertThat(jwtService.resolveJti(claims)).isNotBlank();
		assertThat(jwtService.resolveAuthenticationMethods(claims)).containsExactly("pwd");
	}

	@Test
	void createAccessToken_writesPermissionsOnlyOnceAsScope() {
		String token = jwtService.createAccessToken(new AccessTokenClaims(
				userId,
				tenantId,
				List.of("tenant.admin"),
				List.of("desk.room.read", "notes.page.view"),
				"desk",
				"portal",
				UUID.randomUUID().toString(),
				null,
				List.of(),
				AuthService.AUTH_METHOD_PASSWORD));

		Claims claims = jwtService.parseAndValidate(token);

		assertThat(claims.get("permissions")).isNull();
		assertThat(jwtService.resolvePermissions(claims)).containsExactly("desk.room.read", "notes.page.view");
	}

	@Test
	void resolvePermissions_fallsBackToLegacyPermissionsClaim() {
		Claims legacy = io.jsonwebtoken.Jwts.claims()
				.add("permissions", List.of("desk.room.read"))
				.build();

		assertThat(jwtService.resolvePermissions(legacy)).containsExactly("desk.room.read");
	}

	@Test
	void createAccessToken_allowsNullTenantAndEmptyRoles() {
		String token = jwtService.createAccessToken(userId, List.of(), null);

		Claims claims = jwtService.parseAndValidate(token);

		assertThat(jwtService.resolveRoles(claims)).isEmpty();
		assertThat(jwtService.resolveTenantId(claims)).isNull();
	}

	@Test
	void parseAndValidate_rejectsInvalidToken() {
		assertThatThrownBy(() -> jwtService.parseAndValidate("invalid.token.value"))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED));
	}

	@Test
	void accessTokenExpiresInSeconds_reflectsConfiguration() {
		assertThat(jwtService.accessTokenExpiresInSeconds()).isEqualTo(3600L);
	}

	@Test
	void resolveApp_fallsBackToLegacyProductClaim() {
		Claims claims = io.jsonwebtoken.Jwts.claims()
				.subject(userId.toString())
				.add("product", "desk")
				.build();

		assertThat(jwtService.resolveApp(claims)).isEqualTo("desk");
	}

	@Test
	void resolveUserId_rejectsBlankSubject() {
		Claims claims = io.jsonwebtoken.Jwts.claims().subject(" ").build();

		assertThatThrownBy(() -> jwtService.resolveUserId(claims))
				.isInstanceOf(BusinessException.class);
	}
}
