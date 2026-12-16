package com.iam.controller;

import com.iam.service.AuthService;
import com.iam.service.DingTalkSsoService;
import com.iam.service.FxiaokeSsoService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthControllerDingTalkCallbackTest {

	@Mock
	private AuthService authService;
	@Mock
	private FxiaokeSsoService fxiaokeSsoService;
	@Mock
	private DingTalkSsoService dingTalkSsoService;
	@InjectMocks
	private AuthController controller;

	@Test
	void browserCallbackRedirectsToFrontend() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		when(dingTalkSsoService.completeBrowserLogin(
				eq("code-1"), isNull(), eq("state-1"), isNull(), eq(request)))
				.thenReturn("http://localhost:4000/app/index.html#access_token=jwt");

		ResponseEntity<Void> response = controller.dingTalkCallback("code-1", null, "state-1", null, request);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
		assertThat(response.getHeaders().getFirst(HttpHeaders.LOCATION))
				.isEqualTo("http://localhost:4000/app/index.html#access_token=jwt");
	}
}
