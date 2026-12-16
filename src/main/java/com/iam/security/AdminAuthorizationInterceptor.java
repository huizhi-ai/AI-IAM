package com.iam.security;

import com.iam.common.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;
import java.util.UUID;

/**
 * 解析 Controller 类/方法上的 {@link RequirePlatformAdmin}、{@link RequireTenantAccess} 与 {@link RequireConsoleAdmin} 注解，
 * 在 {@link JwtAuthenticationInterceptor} 之后执行统一的声明式管理权限校验。
 */
@Component
@RequiredArgsConstructor
public class AdminAuthorizationInterceptor implements HandlerInterceptor {

	private final PlatformAdminAuthorization authorization;

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
		if ("OPTIONS".equalsIgnoreCase(request.getMethod()) || !(handler instanceof HandlerMethod method)) {
			return true;
		}

		// 1. 方法级注解优先于类级注解；同一层级内若同时标注两个注解，更严格的 @RequirePlatformAdmin 优先
		RequirePlatformAdmin methodPlatformAdmin = AnnotatedElementUtils.findMergedAnnotation(
				method.getMethod(), RequirePlatformAdmin.class);
		RequireTenantAccess methodTenantAccess = AnnotatedElementUtils.findMergedAnnotation(
				method.getMethod(), RequireTenantAccess.class);

		if (methodPlatformAdmin != null) {
			authorization.requirePlatformAdmin();
			return true;
		}
		if (methodTenantAccess != null) {
			authorization.requireTenantAccess(extractTenantId(request, methodTenantAccess.pathVariable()));
			return true;
		}
		if (AnnotatedElementUtils.findMergedAnnotation(method.getMethod(), RequireConsoleAdmin.class) != null) {
			authorization.requireConsoleAdmin();
			return true;
		}

		// 2. 回退检查 Controller 类级注解（同样 @RequirePlatformAdmin 优先）
		Class<?> beanType = method.getBeanType();
		RequirePlatformAdmin classPlatformAdmin = AnnotatedElementUtils.findMergedAnnotation(
				beanType, RequirePlatformAdmin.class);
		if (classPlatformAdmin != null) {
			authorization.requirePlatformAdmin();
			return true;
		}
		RequireTenantAccess classTenantAccess = AnnotatedElementUtils.findMergedAnnotation(
				beanType, RequireTenantAccess.class);
		if (classTenantAccess != null) {
			authorization.requireTenantAccess(extractTenantId(request, classTenantAccess.pathVariable()));
			return true;
		}
		if (AnnotatedElementUtils.findMergedAnnotation(beanType, RequireConsoleAdmin.class) != null) {
			authorization.requireConsoleAdmin();
		}
		return true;
	}

	@SuppressWarnings("unchecked")
	private static UUID extractTenantId(HttpServletRequest request, String variableName) {
		Object attr = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
		if (attr instanceof Map<?, ?> variables) {
			Object raw = ((Map<String, Object>) variables).get(variableName);
			if (raw instanceof UUID uuid) {
				return uuid;
			}
			if (raw instanceof String str && StringUtils.hasText(str)) {
				try {
					return UUID.fromString(str.trim());
				}
				catch (IllegalArgumentException ex) {
					throw BusinessException.badRequest("Invalid UUID for " + variableName);
				}
			}
		}
		throw BusinessException.badRequest(variableName + " is required");
	}
}
