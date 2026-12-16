package com.iam.service;

import com.iam.config.IamProperties;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class JwtRotationAndActorTest {

	@Test
	void parsesTokenSignedByPreviousKeyDuringRotationAndExposesBothJwks() throws Exception {
		KeyPair oldKp = generateRsa();
		KeyPair newKp = generateRsa();

		IamProperties oldProps = rsaProps(oldKp, null);
		JwtService oldIssuer = new JwtService(oldProps);
		String actor = "user:" + UUID.randomUUID();
		String token = oldIssuer.createAccessToken(new AccessTokenClaims(
				UUID.randomUUID(),
				UUID.randomUUID(),
				List.of("tenant.admin"),
				List.of("agent.notes.read"),
				null,
				"mcp",
				UUID.randomUUID().toString(),
				"TENANT",
				List.of(),
				"pwd",
				actor));

		IamProperties rotatedProps = rsaProps(newKp, toPublicPem(oldKp));
		JwtService rotatedVerifier = new JwtService(rotatedProps);

		Claims claims = rotatedVerifier.parseAndValidate(token);
		assertThat(claims.getAudience()).contains("mcp");
		assertThat(rotatedVerifier.resolveActorSubject(claims)).isEqualTo(actor);

		Map<String, Object> jwks = rotatedVerifier.jwks();
		@SuppressWarnings("unchecked")
		List<Map<String, Object>> keys = (List<Map<String, Object>>) jwks.get("keys");
		assertThat(keys).hasSize(2);
	}

	@Test
	void actorClaimRoundTripsThroughCurrentKey() throws Exception {
		KeyPair kp = generateRsa();
		JwtService jwtService = new JwtService(rsaProps(kp, null));
		UUID userId = UUID.randomUUID();
		String actor = "agent:" + UUID.randomUUID();
		String token = jwtService.createAccessToken(new AccessTokenClaims(
				userId, UUID.randomUUID(), List.of(), List.of("ai.chat"),
				null, "ai", UUID.randomUUID().toString(), null, List.of(), "api_key", actor));

		Claims claims = jwtService.parseAndValidate(token);
		assertThat(claims.getSubject()).isEqualTo(userId.toString());
		assertThat(jwtService.resolveActorSubject(claims)).isEqualTo(actor);
	}

	@Test
	void pureRsaModeAcceptsBlankJwtSecretWithoutCrashing() throws Exception {
		KeyPair kp = generateRsa();
		IamProperties props = rsaProps(kp, null);
		props.setJwtSecret("");

		JwtService jwtService = new JwtService(props);
		String token = jwtService.createAccessToken(new AccessTokenClaims(
				UUID.randomUUID(), UUID.randomUUID(), List.of(), List.of("ai.chat"),
				null, "ai", UUID.randomUUID().toString(), null, List.of(), "pwd", null));
		assertThat(jwtService.parseAndValidate(token).getAudience()).contains("ai");
	}

	@Test
	void hs256ModeStillVerifiesSelfSignedHmacTokensWhenPublicKeyPemAlsoConfigured() throws Exception {
		KeyPair kp = generateRsa();
		IamProperties props = new IamProperties();
		props.setIssuer("https://iam.test");
		props.setJwtSecret("iam-test-hmac-secret-at-least-32-bytes!!");
		props.setJwtPrivateKeyPem("");
		props.setJwtPublicKeyPem(toPublicPem(kp));

		JwtService jwtService = new JwtService(props);
		String token = jwtService.createAccessToken(new AccessTokenClaims(
				UUID.randomUUID(), UUID.randomUUID(), List.of(), List.of("ai.chat"),
				null, "portal", UUID.randomUUID().toString(), null, List.of(), "pwd", null));

		assertThat(jwtService.parseAndValidate(token).getAudience()).contains("portal");
	}

	private static KeyPair generateRsa() throws Exception {
		KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
		gen.initialize(2048);
		return gen.generateKeyPair();
	}

	private static IamProperties rsaProps(KeyPair active, String previousPublicPem) {
		IamProperties props = new IamProperties();
		props.setIssuer("https://iam.test");
		props.setJwtPrivateKeyPem(toPrivatePem(active));
		props.setJwtPublicKeyPem(toPublicPem(active));
		props.setJwtPreviousPublicKeyPem(previousPublicPem);
		props.setAccessTokenExpireMinutes(30);
		return props;
	}

	private static String toPrivatePem(KeyPair kp) {
		return "-----BEGIN PRIVATE KEY-----\n"
				+ Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(kp.getPrivate().getEncoded())
				+ "\n-----END PRIVATE KEY-----";
	}

	private static String toPublicPem(KeyPair kp) {
		return "-----BEGIN PUBLIC KEY-----\n"
				+ Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(kp.getPublic().getEncoded())
				+ "\n-----END PUBLIC KEY-----";
	}
}
