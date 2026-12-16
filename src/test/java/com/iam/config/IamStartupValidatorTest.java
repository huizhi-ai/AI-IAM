package com.iam.config;

import org.junit.jupiter.api.Test;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IamStartupValidatorTest {

	@Test
	void localProfileAllowsDefaultSecret() {
		IamProperties properties = new IamProperties();
		Environment env = new MockEnvironment().withProperty("spring.profiles.active", "local");
		IamStartupValidator validator = new IamStartupValidator(properties, env);
		assertThatCode(() -> validator.run(null)).doesNotThrowAnyException();
	}

	@Test
	void prodRejectsDevAdminPassword() {
		IamProperties properties = new IamProperties();
		properties.setDevAdminPassword("PocAdmin123");
		MockEnvironment env = new MockEnvironment();
		env.setActiveProfiles("prod");
		IamStartupValidator validator = new IamStartupValidator(properties, env);
		assertThatThrownBy(() -> validator.run(null))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("IAM_DEV_ADMIN_PASSWORD");
	}

	@Test
	void prodRejectsAllowInsecureInternalApi() {
		IamProperties properties = new IamProperties();
		properties.setAllowInsecureInternalApi(true);
		MockEnvironment env = new MockEnvironment();
		env.setActiveProfiles("prod");
		IamStartupValidator validator = new IamStartupValidator(properties, env);
		assertThatThrownBy(() -> validator.run(null))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("allow-insecure-internal-api");
	}

	@Test
	void prodRejectsMissingInternalKeyAndDefaultJwt() {
		IamProperties properties = new IamProperties();
		MockEnvironment env = new MockEnvironment();
		env.setActiveProfiles("prod");
		IamStartupValidator validator = new IamStartupValidator(properties, env);
		assertThatThrownBy(() -> validator.run(null))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("IAM_INTERNAL_API_KEY");
	}

	@Test
	void prodRejectsDisabledLegacyKeyWithoutAnyScopedKeys() {
		IamProperties properties = new IamProperties();
		properties.setInternalApiKey("legacy-key-only");
		properties.setAllowLegacyInternalApiKey(false);
		MockEnvironment env = new MockEnvironment();
		env.setActiveProfiles("prod");
		IamStartupValidator validator = new IamStartupValidator(properties, env);
		assertThatThrownBy(() -> validator.run(null))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("IAM_INTERNAL_KEY_*");
	}

	@Test
	void prodRejectsKnownLegacyWeakDatabasePassword() {
		IamProperties properties = new IamProperties();
		MockEnvironment env = new MockEnvironment()
				.withProperty("spring.datasource.password", "change-me");
		env.setActiveProfiles("prod");
		IamStartupValidator validator = new IamStartupValidator(properties, env);
		assertThatThrownBy(() -> validator.run(null))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("SPRING_DATASOURCE_PASSWORD");
	}
}
