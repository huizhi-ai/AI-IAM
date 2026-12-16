package com.mcpgateway.config;

import com.mcpgateway.security.IamAuthInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
@RequiredArgsConstructor
public class WebMvcConfig implements WebMvcConfigurer {

	private final IamAuthInterceptor iamAuthInterceptor;

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(iamAuthInterceptor)
				.addPathPatterns("/mcp", "/sse")
				.excludePathPatterns("/actuator/**");
	}
}
