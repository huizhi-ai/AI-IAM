package com.mcpgateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mcpgateway.config.McpProperties;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class IamTokenVerifierTest {

	@Test
	void verify_supportsRsaKeyRotationAndActDelegationClaim() throws Exception {
		KeyPair oldKp = generateRsa();
		KeyPair newKp = generateRsa();
		UUID subject = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		String actor = "user:" + UUID.randomUUID();

		String oldSignedToken = Jwts.builder()
				.issuer("https://iam.test")
				.subject(subject.toString())
				.audience().add("mcp").and()
				.id("jti-1")
				.issuedAt(Date.from(Instant.now()))
				.expiration(Date.from(Instant.now().plusSeconds(300)))
				.claim("tenantId", tenantId.toString())
				.claim("scope", List.of("agent.notes.read"))
				.claim("act", Map.of("sub", actor))
				.signWith(oldKp.getPrivate(), Jwts.SIG.RS256)
				.compact();

		McpProperties props = new McpProperties();
		props.getIam().setIssuer("https://iam.test");
		props.getIam().setAudience("mcp");
		props.getIam().setJwtPublicKeyPem(toPublicPem(newKp));
		props.getIam().setJwtPreviousPublicKeyPem(toPublicPem(oldKp));

		IamTokenVerifier verifier = new IamTokenVerifier(props, new ObjectMapper());
		IamPrincipal principal = verifier.verify(oldSignedToken, "mcp");

		assertThat(principal.subject()).isEqualTo(subject);
		assertThat(principal.tenantId()).isEqualTo(tenantId);
		assertThat(principal.scopes()).containsExactly("agent.notes.read");
		assertThat(principal.actorSubject()).isEqualTo(actor);
		assertThat(principal.delegationMode()).isEqualTo("ON_BEHALF_OF");
	}

	@Test
	void interceptor_trustsGatewayHeadersOnlyWhenInternalKeyMatches() throws Exception {
		McpProperties props = new McpProperties();
		props.getIam().setAudience("mcp");
		props.getIam().setTrustGatewayHeaders(true);
		props.getIam().setInternalApiKey("mcp-internal-secret-123");

		IamTokenVerifier mockVerifier = mock(IamTokenVerifier.class);
		IamAuthInterceptor interceptor = new IamAuthInterceptor(mockVerifier, props, new ObjectMapper());

		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		UUID agentId = UUID.randomUUID();

		MockHttpServletRequest trustedReq = new MockHttpServletRequest("POST", "/mcp");
		trustedReq.addHeader("X-Internal-Api-Key", "mcp-internal-secret-123");
		trustedReq.addHeader("X-IAM-Aud", "mcp");
		trustedReq.addHeader("X-User-Id", userId.toString());
		trustedReq.addHeader("X-Tenant-Id", tenantId.toString());
		trustedReq.addHeader("X-IAM-Scope", "agent.notes.read agent.desk.read");
		trustedReq.addHeader("X-Agent-Id", agentId.toString());
		trustedReq.addHeader("X-Agent-Code", "notes-assistant");
		trustedReq.addHeader("X-Delegation-Mode", "ON_BEHALF_OF");
		trustedReq.addHeader("X-IAM-Actor", "agent:notes-assistant");
		trustedReq.addHeader("X-IAM-Jti", "jti-gateway-1");
		MockHttpServletResponse okResp = new MockHttpServletResponse();

		assertThat(interceptor.preHandle(trustedReq, okResp, new Object())).isTrue();
		IamPrincipal principal = IamAuthInterceptor.require(trustedReq);
		assertThat(principal.subject()).isEqualTo(userId);
		assertThat(principal.agentId()).isEqualTo(agentId);
		assertThat(principal.agentCode()).isEqualTo("notes-assistant");
		assertThat(principal.delegationMode()).isEqualTo("ON_BEHALF_OF");
		assertThat(principal.actorSubject()).isEqualTo("agent:notes-assistant");
		assertThat(principal.jti()).isEqualTo("jti-gateway-1");
		assertThat(principal.scopes()).containsExactly("agent.notes.read", "agent.desk.read");
		verifyNoInteractions(mockVerifier);

		// Forged headers without matching internal key must fail with 401
		MockHttpServletRequest spoofedReq = new MockHttpServletRequest("POST", "/mcp");
		spoofedReq.addHeader("X-Internal-Api-Key", "wrong-key");
		spoofedReq.addHeader("X-IAM-Aud", "mcp");
		spoofedReq.addHeader("X-User-Id", userId.toString());
		MockHttpServletResponse failResp = new MockHttpServletResponse();

		assertThat(interceptor.preHandle(spoofedReq, failResp, new Object())).isFalse();
		assertThat(failResp.getStatus()).isEqualTo(401);
	}

	@Test
	void interceptor_prefersGatewayInternalApiKeyWhenConfigured() throws Exception {
		McpProperties props = new McpProperties();
		props.getIam().setAudience("mcp");
		props.getIam().setTrustGatewayHeaders(true);
		props.getIam().setInternalApiKey("mcp-only-secret");
		props.getIam().setGatewayInternalApiKey("gateway-only-secret");

		IamTokenVerifier mockVerifier = mock(IamTokenVerifier.class);
		IamAuthInterceptor interceptor = new IamAuthInterceptor(mockVerifier, props, new ObjectMapper());

		MockHttpServletRequest withGatewayKey = new MockHttpServletRequest("POST", "/mcp");
		withGatewayKey.addHeader("X-Internal-Api-Key", "gateway-only-secret");
		withGatewayKey.addHeader("X-IAM-Aud", "mcp");
		withGatewayKey.addHeader("X-User-Id", UUID.randomUUID().toString());
		assertThat(interceptor.preHandle(withGatewayKey, new MockHttpServletResponse(), new Object())).isTrue();

		MockHttpServletRequest withWrongKey = new MockHttpServletRequest("POST", "/mcp");
		withWrongKey.addHeader("X-Internal-Api-Key", "mcp-only-secret");
		withWrongKey.addHeader("X-IAM-Aud", "mcp");
		withWrongKey.addHeader("X-User-Id", UUID.randomUUID().toString());
		assertThat(interceptor.preHandle(withWrongKey, new MockHttpServletResponse(), new Object())).isFalse();
	}

	private static KeyPair generateRsa() throws Exception {
		KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
		gen.initialize(2048);
		return gen.generateKeyPair();
	}

	private static String toPublicPem(KeyPair kp) {
		return "-----BEGIN PUBLIC KEY-----\n"
				+ Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(kp.getPublic().getEncoded())
				+ "\n-----END PUBLIC KEY-----";
	}
}
