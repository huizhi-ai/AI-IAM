package com.iam.support;

import com.iam.security.AuthContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.UUID;

public final class AuthContextTestSupport {

	private AuthContextTestSupport() {
	}

	public static MockHttpServletRequest bindUser(UUID userId, List<String> roles, UUID tenantId) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		AuthContext.setUserId(request, userId);
		AuthContext.setRoles(request, roles);
		if (tenantId != null) {
			AuthContext.setTenantId(request, tenantId);
		}
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
		return request;
	}

	public static void clear() {
		RequestContextHolder.resetRequestAttributes();
	}
}
