package com.iam.controller;

import com.iam.common.BusinessException;
import com.iam.dto.TokenIntrospectRequest;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.security.InternalApiAuth;
import com.iam.security.InternalApiKeyInterceptor;
import com.iam.service.AuthService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InternalTokenControllerTest {

	@Mock
	private AuthService authService;
	@Mock
	private InternalApiAuth internalApiAuth;

	@InjectMocks
	private InternalTokenController controller;

	@Test
	void introspect_returnsActiveTokenDetails() {
		TokenIntrospectRequest request = new TokenIntrospectRequest();
		request.setToken("jwt-token");
		TokenIntrospectResponse response = new TokenIntrospectResponse();
		response.setActive(true);
		response.setUserId(UUID.randomUUID());
		when(authService.introspectToken("jwt-token")).thenReturn(response);

		assertThat(controller.introspect(request).getData().isActive()).isTrue();
		verify(authService).introspectToken("jwt-token");
	}

	@Test
	void interceptor_rejectsInvalidApiKeyWhenConfigured() {
		InternalApiKeyInterceptor interceptor = new InternalApiKeyInterceptor(internalApiAuth);
		MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/internal/token/introspect");
		req.addHeader("X-Internal-Api-Key", "wrong-key");
		doThrow(BusinessException.forbidden("Invalid internal API key"))
				.when(internalApiAuth).requireKey("wrong-key");

		assertThatThrownBy(() -> interceptor.preHandle(req, new MockHttpServletResponse(), new Object()))
				.hasMessage("Invalid internal API key");
	}

	@Test
	void interceptor_acceptsMatchingApiKey() {
		InternalApiKeyInterceptor interceptor = new InternalApiKeyInterceptor(internalApiAuth);
		MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/v1/internal/token/introspect");
		req.addHeader("X-Internal-Api-Key", "secret-key");

		assertThat(interceptor.preHandle(req, new MockHttpServletResponse(), new Object())).isTrue();
		verify(internalApiAuth).requireKey("secret-key");
	}
}
