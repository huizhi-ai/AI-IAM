package com.iam.controller;

import com.iam.common.ApiResponse;
import com.iam.dto.TokenIntrospectRequest;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.security.InternalApiAuth;
import com.iam.security.RequireInternalScope;
import com.iam.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 内部 Token 自省接口；{@code X-Internal-Api-Key} 由 {@link com.iam.security.InternalApiKeyInterceptor} 统一校验。 */
@RestController
@RequestMapping("/api/v1/internal")
@RequireInternalScope(InternalApiAuth.SCOPE_AUTH_VERIFY)
@RequiredArgsConstructor
public class InternalTokenController {

	private final AuthService authService;

	@PostMapping("/token/introspect")
	public ApiResponse<TokenIntrospectResponse> introspect(@Valid @RequestBody TokenIntrospectRequest request) {
		return ApiResponse.ok(authService.introspectToken(request.getToken()));
	}
}
