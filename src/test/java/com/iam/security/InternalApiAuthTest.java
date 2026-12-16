package com.iam.security;

import com.iam.common.BusinessException;
import com.iam.config.IamProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InternalApiAuthTest {

	@Test
	void emptyKey_failClosed() {
		IamProperties properties = new IamProperties();
		InternalApiAuth auth = new InternalApiAuth(properties);

		assertThatThrownBy(() -> auth.requireKey(null))
				.isInstanceOf(BusinessException.class)
				.hasMessage("IAM_INTERNAL_API_KEY is not configured");
		assertThatThrownBy(() -> auth.requireKey("anything"))
				.hasMessage("IAM_INTERNAL_API_KEY is not configured");
	}

	@Test
	void emptyKey_allowInsecureOptIn() {
		IamProperties properties = new IamProperties();
		properties.setAllowInsecureInternalApi(true);
		InternalApiAuth auth = new InternalApiAuth(properties);

		assertThatCode(() -> auth.requireKey(null)).doesNotThrowAnyException();
	}

	@Test
	void configuredKey_rejectsMismatch() {
		IamProperties properties = new IamProperties();
		properties.setInternalApiKey("secret");
		InternalApiAuth auth = new InternalApiAuth(properties);

		assertThatThrownBy(() -> auth.requireKey("other"))
				.hasMessage("Invalid internal API key");
		assertThatCode(() -> auth.requireKey("secret")).doesNotThrowAnyException();
	}
}
