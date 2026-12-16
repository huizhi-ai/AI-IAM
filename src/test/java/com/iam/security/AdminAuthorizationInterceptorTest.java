package com.iam.security;

import com.iam.common.BusinessException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AdminAuthorizationInterceptorTest {

	@Mock
	private PlatformAdminAuthorization authorization;

	private AdminAuthorizationInterceptor interceptor;

	@BeforeEach
	void setUp() {
		interceptor = new AdminAuthorizationInterceptor(authorization);
	}

	@Test
	void classLevelPlatformAdmin_invokesRequirePlatformAdmin() throws Exception {
		HandlerMethod handler = new HandlerMethod(new PlatformOnlyController(),
				PlatformOnlyController.class.getMethod("list"));
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/tenants");

		assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler)).isTrue();
		verify(authorization).requirePlatformAdmin();
		verify(authorization, never()).requireTenantAccess(any());
	}

	@Test
	void methodLevelTenantAccess_overridesClassLevelPlatformAdmin() throws Exception {
		UUID tenantId = UUID.randomUUID();
		HandlerMethod handler = new HandlerMethod(new PlatformOnlyController(),
				PlatformOnlyController.class.getMethod("getById", UUID.class));
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/tenants/" + tenantId);
		request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("id", tenantId.toString()));

		assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler)).isTrue();
		verify(authorization).requireTenantAccess(tenantId);
		verify(authorization, never()).requirePlatformAdmin();
	}

	@Test
	void bothAnnotationsOnSameMethod_prefersStrictestPlatformAdmin() throws Exception {
		UUID tenantId = UUID.randomUUID();
		HandlerMethod handler = new HandlerMethod(new PlatformOnlyController(),
				PlatformOnlyController.class.getMethod("bothAnnotated", UUID.class));
		MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/tenants/" + tenantId);
		request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("tenantId", tenantId.toString()));

		assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler)).isTrue();
		verify(authorization).requirePlatformAdmin();
		verify(authorization, never()).requireTenantAccess(any());
	}

	@Test
	void classLevelTenantAccess_extractsDefaultTenantIdVariable() throws Exception {
		UUID tenantId = UUID.randomUUID();
		HandlerMethod handler = new HandlerMethod(new TenantScopedController(),
				TenantScopedController.class.getMethod("listRoles", UUID.class));
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/tenants/" + tenantId + "/roles");
		request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("tenantId", tenantId.toString()));

		assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler)).isTrue();
		verify(authorization).requireTenantAccess(tenantId);
	}

	@Test
	void tenantAccess_throwsBadRequestWhenPathVariableInvalidUuid() throws Exception {
		HandlerMethod handler = new HandlerMethod(new TenantScopedController(),
				TenantScopedController.class.getMethod("listRoles", UUID.class));
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/tenants/not-a-uuid/roles");
		request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("tenantId", "not-a-uuid"));

		assertThatThrownBy(() -> interceptor.preHandle(request, new MockHttpServletResponse(), handler))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("Invalid UUID for tenantId");
	}

	@Test
	void classLevelConsoleAdmin_invokesRequireConsoleAdmin() throws Exception {
		HandlerMethod handler = new HandlerMethod(new ConsoleController(), ConsoleController.class.getMethod("list"));
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/users");

		assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler)).isTrue();
		verify(authorization).requireConsoleAdmin();
		verify(authorization, never()).requirePlatformAdmin();
	}

	@Test
	void methodLevelPlatformAdmin_overridesClassLevelConsoleAdmin() throws Exception {
		HandlerMethod handler = new HandlerMethod(new ConsoleController(),
				ConsoleController.class.getMethod("hardDelete"));
		MockHttpServletRequest request = new MockHttpServletRequest("DELETE", "/api/v1/users/x");

		assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler)).isTrue();
		verify(authorization).requirePlatformAdmin();
		verify(authorization, never()).requireConsoleAdmin();
	}

	@Test
	void methodLevelConsoleAdmin_isEnforced() throws Exception {
		HandlerMethod handler = new HandlerMethod(new MethodConsoleController(),
				MethodConsoleController.class.getMethod("list"));
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/tenants");

		assertThat(interceptor.preHandle(request, new MockHttpServletResponse(), handler)).isTrue();
		verify(authorization).requireConsoleAdmin();
	}

	@Test
	void consoleAdminDenied_propagatesForbidden() throws Exception {
		org.mockito.Mockito.doThrow(BusinessException.forbidden("IAM console requires platform admin or tenant admin"))
				.when(authorization).requireConsoleAdmin();
		HandlerMethod handler = new HandlerMethod(new ConsoleController(), ConsoleController.class.getMethod("list"));

		assertThatThrownBy(() -> interceptor.preHandle(new MockHttpServletRequest("GET", "/api/v1/users"),
				new MockHttpServletResponse(), handler))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("IAM console");
	}

	@Test
	void unannotatedController_isNotGuarded() throws Exception {
		HandlerMethod handler = new HandlerMethod(new MethodConsoleController(),
				MethodConsoleController.class.getMethod("me"));

		assertThat(interceptor.preHandle(new MockHttpServletRequest("GET", "/api/v1/auth/me"),
				new MockHttpServletResponse(), handler)).isTrue();
		verify(authorization, never()).requireConsoleAdmin();
		verify(authorization, never()).requirePlatformAdmin();
	}

	@RequireConsoleAdmin
	static class ConsoleController {
		public void list() {
		}

		@RequirePlatformAdmin
		public void hardDelete() {
		}
	}

	static class MethodConsoleController {
		@RequireConsoleAdmin
		public void list() {
		}

		public void me() {
		}
	}

	@RequirePlatformAdmin
	static class PlatformOnlyController {
		public void list() {
		}

		@RequireTenantAccess(pathVariable = "id")
		public void getById(UUID id) {
		}

		@RequirePlatformAdmin
		@RequireTenantAccess
		public void bothAnnotated(UUID tenantId) {
		}
	}

	@RequireTenantAccess
	static class TenantScopedController {
		public void listRoles(UUID tenantId) {
		}
	}
}
