package com.iam.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 统一拦截 {@code /api/v1/internal/**}，校验 {@code X-Internal-Api-Key} 请求头及 {@link RequireInternalScope}。
 * 抛出的 {@link com.iam.common.BusinessException} 由 {@link com.iam.common.GlobalExceptionHandler} 统一处理。
 */
@Component
@RequiredArgsConstructor
public class InternalApiKeyInterceptor implements HandlerInterceptor {

	public static final String HEADER_INTERNAL_API_KEY = "X-Internal-Api-Key";

	private final InternalApiAuth internalApiAuth;

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
			return true;
		}
		String apiKey = request.getHeader(HEADER_INTERNAL_API_KEY);
		String[] requiredScopes = resolveScopes(handler);
		if (requiredScopes.length == 0) {
			internalApiAuth.requireKey(apiKey);
		}
		else {
			internalApiAuth.requireKey(apiKey, requiredScopes);
		}
		return true;
	}

	private static String[] resolveScopes(Object handler) {
		if (!(handler instanceof HandlerMethod method)) {
			return new String[0];
		}
		RequireInternalScope methodScope = method.getMethodAnnotation(RequireInternalScope.class);
		if (methodScope != null) {
			return methodScope.value();
		}
		RequireInternalScope classScope = method.getBeanType().getAnnotation(RequireInternalScope.class);
		return classScope != null ? classScope.value() : new String[0];
	}
}
