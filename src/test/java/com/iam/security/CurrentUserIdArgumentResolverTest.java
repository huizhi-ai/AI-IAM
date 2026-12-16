package com.iam.security;

import com.iam.common.BusinessException;
import com.iam.support.AuthContextTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.method.support.ModelAndViewContainer;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrentUserIdArgumentResolverTest {

	private final CurrentUserIdArgumentResolver resolver = new CurrentUserIdArgumentResolver();

	@AfterEach
	void tearDown() {
		AuthContextTestSupport.clear();
	}

	@Test
	void supportsParameter_withCurrentUserIdAnnotation() throws Exception {
		Method method = SampleController.class.getDeclaredMethod("endpoint", UUID.class);
		MethodParameter parameter = new MethodParameter(method, 0);

		assertThat(resolver.supportsParameter(parameter)).isTrue();
	}

	@Test
	void supportsParameter_withoutAnnotation_returnsFalse() throws Exception {
		Method method = SampleController.class.getDeclaredMethod("plainEndpoint", UUID.class);
		MethodParameter parameter = new MethodParameter(method, 0);

		assertThat(resolver.supportsParameter(parameter)).isFalse();
	}

	@Test
	void resolveArgument_returnsBoundUserId() throws Exception {
		UUID userId = UUID.randomUUID();
		var request = AuthContextTestSupport.bindUser(userId, List.of(), null);
		Method method = SampleController.class.getDeclaredMethod("endpoint", UUID.class);
		MethodParameter parameter = new MethodParameter(method, 0);

		Object resolved = resolver.resolveArgument(parameter, new ModelAndViewContainer(), new ServletWebRequest(request), null);

		assertThat(resolved).isEqualTo(userId);
	}

	@Test
	void resolveArgument_throwsWhenUnauthenticated() throws Exception {
		Method method = SampleController.class.getDeclaredMethod("endpoint", UUID.class);
		MethodParameter parameter = new MethodParameter(method, 0);

		assertThatThrownBy(() -> resolver.resolveArgument(
				parameter, new ModelAndViewContainer(), new ServletWebRequest(new org.springframework.mock.web.MockHttpServletRequest()), null))
				.isInstanceOf(BusinessException.class);
	}

	static class SampleController {
		void endpoint(@CurrentUserId UUID userId) {
		}

		void plainEndpoint(UUID userId) {
		}
	}
}
