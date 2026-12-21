package com.iam.config;

import com.iam.security.AdminAuthorizationInterceptor;
import com.iam.security.CurrentUserIdArgumentResolver;
import com.iam.security.InternalApiKeyInterceptor;
import com.iam.security.JwtAuthenticationInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

	private final InternalApiKeyInterceptor internalApiKeyInterceptor;
	private final JwtAuthenticationInterceptor jwtAuthenticationInterceptor;
	private final AdminAuthorizationInterceptor adminAuthorizationInterceptor;
	private final CurrentUserIdArgumentResolver currentUserIdArgumentResolver;

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		// 1. 网关/微服务内部接口：统一校验 X-Internal-Api-Key
		registry.addInterceptor(internalApiKeyInterceptor)
				.addPathPatterns("/api/v1/internal/**");

		// 2. 认证层：校验 Bearer JWT（排除公开与内部路径）
		String[] publicAndInternalPaths = {
				// refresh 用 refresh_token 换票，不带 access Bearer。
				"/api/v1/auth/login",
				"/api/v1/auth/account-status",
				"/api/v1/auth/refresh",
				"/api/v1/auth/credential",
				"/api/v1/auth/sso/**",
				"/api/v1/auth/activation/**",
				"/api/v1/auth/password-reset/**",
				"/api/v1/internal/**",
				"/oauth/**",
				"/.well-known/**",
				"/actuator/**",
				"/v3/api-docs/**",
				"/swagger-ui/**",
				"/swagger-ui.html"
		};
		registry.addInterceptor(jwtAuthenticationInterceptor)
				.addPathPatterns("/api/**")
				.excludePathPatterns(publicAndInternalPaths);

		// 3. 授权层：基于 @RequirePlatformAdmin / @RequireTenantAccess 注解校验管理员权限
		registry.addInterceptor(adminAuthorizationInterceptor)
				.addPathPatterns("/api/**")
				.excludePathPatterns(publicAndInternalPaths);
	}

	@Override
	public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
		resolvers.add(currentUserIdArgumentResolver);
	}

	@Override
	public void addViewControllers(ViewControllerRegistry registry) {
		for (String path : List.of(
				"/login",
				"/tenants",
				"/orgs",
				"/dingtalk-org-sync",
				"/apps",
				"/permissions",
				"/permission-groups",
				"/roles",
				"/permission-matrix",
				"/users",
				"/clients",
				"/agents",
				"/agent-keys",
				"/diagnostics",
				"/audit-logs",
				"/account",
				"/release-notes")) {
			registry.addViewController(path).setViewName("forward:/index.html");
		}
	}
}
