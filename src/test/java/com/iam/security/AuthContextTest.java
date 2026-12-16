package com.iam.security;

import com.iam.support.AuthContextTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuthContextTest {

	@AfterEach
	void tearDown() {
		AuthContextTestSupport.clear();
	}

	@Test
	void getUserId_returnsValueFromRequestAttributes() {
		UUID userId = UUID.randomUUID();
		AuthContextTestSupport.bindUser(userId, List.of("tenant.admin"), null);

		assertThat(AuthContext.getUserId()).isEqualTo(userId);
	}

	@Test
	void getRoles_returnsValueFromRequestAttributes() {
		AuthContextTestSupport.bindUser(UUID.randomUUID(), List.of("platform.admin", "tenant.admin"), null);

		assertThat(AuthContext.getRoles()).containsExactly("platform.admin", "tenant.admin");
	}

	@Test
	void getters_returnNullOrEmptyWhenNoRequestBound() {
		assertThat(AuthContext.getUserId()).isNull();
		assertThat(AuthContext.getRoles()).isEmpty();
		assertThat(AuthContext.getTenantId()).isNull();
	}

	@Test
	void setters_writeRequestAttributes() {
		MockHttpServletRequest request = new MockHttpServletRequest();
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		AuthContext.setUserId(request, userId);
		AuthContext.setRoles(request, List.of("tenant.admin"));
		AuthContext.setTenantId(request, tenantId);

		assertThat(request.getAttribute(AuthContext.USER_ID_ATTRIBUTE)).isEqualTo(userId);
		assertThat(request.getAttribute(AuthContext.ROLES_ATTRIBUTE)).isEqualTo(List.of("tenant.admin"));
		assertThat(request.getAttribute(AuthContext.TENANT_ID_ATTRIBUTE)).isEqualTo(tenantId);
	}
}
