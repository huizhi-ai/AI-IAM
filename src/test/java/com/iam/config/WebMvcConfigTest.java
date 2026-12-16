package com.iam.config;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WebMvcConfigTest {

	@Test
	void addViewControllers_forwardsAllSpaRoutesToIndexHtml() {
		WebMvcConfig config = new WebMvcConfig(null, null, null, null);
		ViewControllerRegistry registry = mock(ViewControllerRegistry.class);
		Map<String, ViewControllerRegistration> registrations = new LinkedHashMap<>();
		when(registry.addViewController(anyString())).thenAnswer(invocation -> {
			String path = invocation.getArgument(0);
			ViewControllerRegistration registration = mock(ViewControllerRegistration.class);
			registrations.put(path, registration);
			return registration;
		});

		config.addViewControllers(registry);

		List<String> expectedPaths = List.of(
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
				"/release-notes");

		assertThat(registrations.keySet()).containsExactlyElementsOf(expectedPaths);
		assertThat(registrations.keySet()).doesNotContain("/", "/api", "/actuator", "/oauth");
		for (ViewControllerRegistration registration : registrations.values()) {
			verify(registration).setViewName("forward:/index.html");
		}
	}
}
