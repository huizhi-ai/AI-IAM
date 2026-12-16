package com.iam.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.common.ApiResponse;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import com.iam.service.AccessTokenClaims;
import com.iam.service.AuthService;
import com.iam.service.JwtService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationInterceptorTest {

	@Mock
	private JwtService jwtService;
	@Mock
	private AuthService authService;

	private JwtAuthenticationInterceptor interceptor;

	private ObjectMapper objectMapper;
	private IamProperties iamProperties;
	private JwtService realJwtService;
	private UUID userId;
	private UUID tenantId;

	@BeforeEach
	void setUp() {
		objectMapper = new ObjectMapper();
		iamProperties = new IamProperties();
		interceptor = new JwtAuthenticationInterceptor(jwtService, objectMapper, authService, iamProperties);
		IamProperties properties = new IamProperties();
		properties.setJwtSecret("iam-test-jwt-secret-change-me-32bytes!!");
		realJwtService = new JwtService(properties);
		userId = UUID.randomUUID();
		tenantId = UUID.randomUUID();
	}

	@AfterEach
	void tearDown() {
		org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
	}

	@Test
	void preHandle_allowsOptionsWithoutAuth() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/api/v1/users");
		MockHttpServletResponse response = new MockHttpServletResponse();

		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
	}

	@Test
	void preHandle_setsAuthContextWhenBearerValid() throws Exception {
		String token = realJwtService.createAccessToken(new AccessTokenClaims(
				userId, tenantId, List.of("tenant.admin"), List.of("desk.room.read"), "desk"));
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer " + token);
		MockHttpServletResponse response = new MockHttpServletResponse();
		Claims claims = realJwtService.parseAndValidate(token);
		when(jwtService.parseAndValidate(token)).thenReturn(claims);
		when(jwtService.resolveUserId(claims)).thenReturn(userId);
		when(jwtService.resolveRoles(claims)).thenReturn(List.of("tenant.admin"));
		when(jwtService.resolvePermissions(claims)).thenReturn(List.of("desk.room.read"));
		when(jwtService.resolveTenantId(claims)).thenReturn(tenantId);
		when(jwtService.resolveAudience(claims)).thenReturn("portal");
		when(jwtService.resolveApp(claims)).thenReturn("desk");

		assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
		org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
				new org.springframework.web.context.request.ServletRequestAttributes(request));
		assertThat(AuthContext.getUserId()).isEqualTo(userId);
		assertThat(AuthContext.getRoles()).containsExactly("tenant.admin");
		assertThat(AuthContext.getPermissions()).containsExactly("desk.room.read");
		assertThat(AuthContext.getTenantId()).isEqualTo(tenantId);
		assertThat(AuthContext.getApp()).isEqualTo("desk");
	}

	@Test
	void preHandle_writes401WhenAuthorizationMissing() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest();
		MockHttpServletResponse response = new MockHttpServletResponse();

		assertThat(interceptor.preHandle(request, response, new Object())).isFalse();
		assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);

		ApiResponse<?> body = objectMapper.readValue(response.getContentAsString(), ApiResponse.class);
		assertThat(body.getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED);
	}

	@Test
	void preHandle_writes403WhenAudienceIsNotPortal() throws Exception {
		String token = realJwtService.createAccessToken(new AccessTokenClaims(
				userId, tenantId, List.of("tenant.admin"), List.of("ai.chat"), null, "ai",
				UUID.randomUUID().toString(), null, List.of()));
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer " + token);
		MockHttpServletResponse response = new MockHttpServletResponse();
		Claims claims = realJwtService.parseAndValidate(token);
		when(jwtService.parseAndValidate(token)).thenReturn(claims);
		when(jwtService.resolveUserId(claims)).thenReturn(userId);
		when(jwtService.resolveTenantId(claims)).thenReturn(tenantId);
		when(jwtService.resolveAudience(claims)).thenReturn("ai");

		assertThat(interceptor.preHandle(request, response, new Object())).isFalse();
		assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_FORBIDDEN);
		ApiResponse<?> body = objectMapper.readValue(response.getContentAsString(), ApiResponse.class);
		assertThat(body.getCode()).isEqualTo(ErrorCodes.FORBIDDEN);
	}

	@Test
	void preHandle_writes401WhenTokenInvalid() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer bad-token");
		MockHttpServletResponse response = new MockHttpServletResponse();
		doThrow(BusinessException.unauthorized("Not authenticated or token expired"))
				.when(jwtService).parseAndValidate("bad-token");

		assertThat(interceptor.preHandle(request, response, new Object())).isFalse();
		assertThat(response.getStatus()).isEqualTo(HttpServletResponse.SC_UNAUTHORIZED);
	}
}
