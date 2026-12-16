package com.iam.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IamStartupProdValidationTest {

	@Test
	void prodRejectsLeakedDefaultDatabasePassword() throws Exception {
		IamProperties props = prodProps();
		MockEnvironment env = new MockEnvironment()
				.withProperty("spring.datasource.password", "change-me");
		env.setActiveProfiles("prod");

		IamStartupValidator validator = new IamStartupValidator(props, env);
		assertThatThrownBy(() -> validator.run(new DefaultApplicationArguments()))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("SPRING_DATASOURCE_PASSWORD");
	}

	@Test
	void prodAllowsBlankLegacyKeyWhenScopedKeysAreConfigured() throws Exception {
		IamProperties props = prodProps();
		props.setInternalApiKey("");
		props.getInternalScopedKeys().setGateway("prod-gateway-internal-key-secret-32chars");

		MockEnvironment env = new MockEnvironment()
				.withProperty("spring.datasource.password", "StrongUniqueProdDbPass!2026");
		env.setActiveProfiles("prod");

		IamStartupValidator validator = new IamStartupValidator(props, env);
		assertThatCode(() -> validator.run(new DefaultApplicationArguments())).doesNotThrowAnyException();
	}

	private static IamProperties prodProps() throws Exception {
		KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
		gen.initialize(2048);
		KeyPair kp = gen.generateKeyPair();
		IamProperties props = new IamProperties();
		props.setInternalApiKey("prod-legacy-internal-key-32-chars!!");
		props.setJwtSecret("");
		props.getOauth().setAiGatewayClientSecret("prod-ai-gateway-secret-value");
		props.getOauth().setMcpGatewayClientSecret("prod-mcp-gateway-secret-value");
		props.setJwtPrivateKeyPem("-----BEGIN PRIVATE KEY-----\n"
				+ Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(kp.getPrivate().getEncoded())
				+ "\n-----END PRIVATE KEY-----");
		props.setJwtPublicKeyPem("-----BEGIN PUBLIC KEY-----\n"
				+ Base64.getMimeEncoder(64, new byte[] { '\n' }).encodeToString(kp.getPublic().getEncoded())
				+ "\n-----END PUBLIC KEY-----");
		return props;
	}
}
