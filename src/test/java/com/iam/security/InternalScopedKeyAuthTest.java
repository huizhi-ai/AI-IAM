package com.iam.security;

import com.iam.common.BusinessException;
import com.iam.config.IamProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InternalScopedKeyAuthTest {

	@Test
	void scopedKeysEnforceDedicatedPermissions() {
		IamProperties props = new IamProperties();
		props.setAllowLegacyInternalApiKey(false);
		props.getInternalScopedKeys().setGateway("gw-secret-key-1234567890");
		props.getInternalScopedKeys().setMcp("mcp-secret-key-1234567890");
		props.getInternalScopedKeys().setBizRead("read-secret-key-1234567890");
		props.getInternalScopedKeys().setBizWrite("write-secret-key-1234567890");

		InternalApiAuth auth = new InternalApiAuth(props);

		assertThatCode(() -> auth.requireKey("gw-secret-key-1234567890", InternalApiAuth.SCOPE_AUTH_VERIFY))
				.doesNotThrowAnyException();
		assertThatCode(() -> auth.requireKey("mcp-secret-key-1234567890", InternalApiAuth.SCOPE_EXTERNAL_ID_READ))
				.doesNotThrowAnyException();
		assertThatCode(() -> auth.requireKey("write-secret-key-1234567890", InternalApiAuth.SCOPE_DELEGATED_MANAGE))
				.doesNotThrowAnyException();

		assertThatThrownBy(() -> auth.requireKey("gw-secret-key-1234567890", InternalApiAuth.SCOPE_DELEGATED_MANAGE))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("lacks required scope");
		assertThatThrownBy(() -> auth.requireKey("read-secret-key-1234567890", InternalApiAuth.SCOPE_EXTERNAL_ID_WRITE))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("lacks required scope");
	}

	@Test
	void legacyKeyControlledByAllowLegacyFlag() {
		IamProperties props = new IamProperties();
		props.setInternalApiKey("legacy-key-secret-value-12345");
		props.getInternalScopedKeys().setGateway("gw-secret-key-1234567890");

		props.setAllowLegacyInternalApiKey(true);
		InternalApiAuth permissive = new InternalApiAuth(props);
		assertThatCode(() -> permissive.requireKey("legacy-key-secret-value-12345", InternalApiAuth.SCOPE_DELEGATED_MANAGE))
				.doesNotThrowAnyException();

		props.setAllowLegacyInternalApiKey(false);
		InternalApiAuth strict = new InternalApiAuth(props);
		assertThatThrownBy(() -> strict.requireKey("legacy-key-secret-value-12345", InternalApiAuth.SCOPE_AUTH_VERIFY))
				.isInstanceOf(BusinessException.class);
	}

	@Test
	void scopedKeysFailClosedWhenEndpointDeclaresNoRequiredScope() {
		IamProperties props = new IamProperties();
		props.setAllowLegacyInternalApiKey(true);
		props.setInternalApiKey("legacy-admin-internal-key-12345");
		props.getInternalScopedKeys().setGateway("gw-secret-key-1234567890");

		InternalApiAuth auth = new InternalApiAuth(props);

		assertThatCode(() -> auth.requireKey("legacy-admin-internal-key-12345"))
				.doesNotThrowAnyException();
		assertThatThrownBy(() -> auth.requireKey("gw-secret-key-1234567890"))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("lacks required scope");
	}
}
