package com.iam.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.iam.client.DingTalkClient;
import com.iam.client.dingtalk.DingTalkUserProfile;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.DingTalkProperties;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.User;
import com.iam.dto.DingTalkAuthorizeUrlResponse;
import com.iam.dto.DingTalkSsoLoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.TokenExchangeRequest;
import com.iam.dto.UserResponse;
import com.iam.mapper.FederatedIdentityMapper;
import com.iam.mapper.UserMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DingTalkSsoServiceTest {

	private static final String SUBJECT = "ding-union-id";

	@Mock
	private DingTalkProperties properties;
	@Mock
	private DingTalkClient dingTalkClient;
	@Mock
	private FederatedIdentityMapper federatedIdentityMapper;
	@Mock
	private UserMapper userMapper;
	@Mock
	private AuthService authService;
	@Mock
	private SsoStateService ssoStateService;
	@Mock
	private AuditService auditService;
	@Spy
	private ObjectMapper objectMapper = new ObjectMapper();
	@InjectMocks
	private DingTalkSsoService service;

	@BeforeEach
	void setUp() {
		lenient().when(properties.isSsoConfigured()).thenReturn(true);
		lenient().when(properties.getDefaultApp()).thenReturn("desk");
		lenient().when(dingTalkClient.resolveUserByCode("code"))
				.thenReturn(new DingTalkUserProfile(SUBJECT, SUBJECT, "open-id", "测试", null, null));
	}

	@AfterEach
	void tearDown() {
		RequestContextHolder.resetRequestAttributes();
	}

	@Test
	void authorizeUrlUsesGatewayCallback() {
		when(properties.getPublicBaseUrl()).thenReturn("http://localhost:9080");
		when(properties.getRedirectPath()).thenReturn("/api/v1/auth/sso/dingtalk/callback");
		when(properties.getClientId()).thenReturn("ding-example-client");
		when(properties.normalizedAuthorizeBaseUrl()).thenReturn("https://login.dingtalk.com");

		DingTalkAuthorizeUrlResponse response = service.createAuthorizeUrl();

		String decoded = URLDecoder.decode(response.getAuthorizeUrl(), StandardCharsets.UTF_8);
		assertTrue(decoded.contains("http://localhost:9080/api/v1/auth/sso/dingtalk/callback"));
		assertTrue(decoded.contains("client_id=ding-example-client"));
		verify(ssoStateService).save(eq(response.getState()), eq(DingTalkClient.PROVIDER));
	}

	@Test
	void browserCallbackRedirectsWithDeskToken() {
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		FederatedIdentity identity = identity(userId);
		User user = new User();
		user.setId(userId);
		user.setStatus("ACTIVE");
		UserResponse responseUser = new UserResponse();
		responseUser.setId(userId);
		responseUser.setTenantId(tenantId);
		when(federatedIdentityMapper.findByProviderAndSubject(DingTalkClient.PROVIDER, SUBJECT))
				.thenReturn(identity);
		when(userMapper.findById(userId)).thenReturn(user);
		when(authService.issueLoginForUser(
				eq(user), any(), eq("desk"), eq(AuthService.AUTH_METHOD_DINGTALK)))
				.thenReturn(new LoginResponse("portal-token", 1800L, responseUser));
		when(authService.exchange(eq(userId), any(TokenExchangeRequest.class)))
				.thenReturn(new LoginResponse("desk-token", "refresh-token", 1800L, responseUser));
		when(properties.getSuccessRedirectUrl()).thenReturn("http://localhost:9080/app/index.html");
		MockHttpServletRequest request = new MockHttpServletRequest();
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

		String location = service.completeBrowserLogin("code", null, "state", null, request);

		assertTrue(location.startsWith("http://localhost:9080/app/index.html#access_token=desk-token"));
		ArgumentCaptor<TokenExchangeRequest> captor = ArgumentCaptor.forClass(TokenExchangeRequest.class);
		verify(authService).exchange(eq(userId), captor.capture());
		assertEquals("desk", captor.getValue().getAudience());
		assertEquals("desk", captor.getValue().getApp());
	}

	@Test
	void browserCallbackMapsDingTalkErrorToLoginPage() {
		when(properties.getErrorRedirectUrl()).thenReturn("http://localhost:9080/app/login.html");

		String location = service.completeBrowserLogin(null, null, "state", "access_denied", new MockHttpServletRequest());

		assertTrue(location.contains("/app/login.html"));
		assertTrue(location.contains("iam_error="));
		verify(authService, never()).issueLoginForUser(any(), any(), any(), any(String.class));
	}

	@Test
	void preBoundActiveUserCanLogin() {
		UUID userId = UUID.randomUUID();
		FederatedIdentity identity = identity(userId);
		User user = new User();
		user.setId(userId);
		user.setStatus("ACTIVE");
		UserResponse responseUser = new UserResponse();
		responseUser.setId(userId);
		when(federatedIdentityMapper.findByProviderAndSubject(DingTalkClient.PROVIDER, SUBJECT))
				.thenReturn(identity);
		when(userMapper.findById(userId)).thenReturn(user);
		when(authService.issueLoginForUser(
				eq(user), any(), eq("desk"), eq(AuthService.AUTH_METHOD_DINGTALK)))
				.thenReturn(new LoginResponse("token", 1800L, responseUser));

		LoginResponse response = service.loginByCode(request());

		assertEquals("token", response.getAccessToken());
		verify(ssoStateService).consume("state", DingTalkClient.PROVIDER);
		verify(federatedIdentityMapper).updateProfile(identity);
	}

	@Test
	void profileSnapshotEmail_isNormalizedBeforeWrite() {
		UUID userId = UUID.randomUUID();
		FederatedIdentity identity = identity(userId);
		User user = new User();
		user.setId(userId);
		user.setStatus("ACTIVE");
		UserResponse responseUser = new UserResponse();
		responseUser.setId(userId);
		when(dingTalkClient.resolveUserByCode("code"))
				.thenReturn(new DingTalkUserProfile(SUBJECT, SUBJECT, "open-id", "测试", " Ding.User@Example.COM ", null));
		when(federatedIdentityMapper.findByProviderAndSubject(DingTalkClient.PROVIDER, SUBJECT)).thenReturn(identity);
		when(userMapper.findById(userId)).thenReturn(user);
		when(authService.issueLoginForUser(any(), any(), any(), eq(AuthService.AUTH_METHOD_DINGTALK)))
				.thenReturn(new LoginResponse("token", 1800L, responseUser));

		service.loginByCode(request());

		verify(federatedIdentityMapper).updateProfile(argThat(i -> "ding.user@example.com".equals(i.getEmail())));
	}

	@Test
	void unknownIdentityIsRejectedWithoutProvisioning() {
		when(federatedIdentityMapper.findByProviderAndSubject(DingTalkClient.PROVIDER, SUBJECT))
				.thenReturn(null);

		BusinessException exception = assertThrows(BusinessException.class,
				() -> service.loginByCode(request()));

		assertEquals(ErrorCodes.FORBIDDEN, exception.getCode());
		verify(userMapper, never()).findById(any());
	}

	@Test
	void disabledUserIsRejected() {
		UUID userId = UUID.randomUUID();
		User user = new User();
		user.setId(userId);
		user.setStatus("DISABLED");
		when(federatedIdentityMapper.findByProviderAndSubject(DingTalkClient.PROVIDER, SUBJECT))
				.thenReturn(identity(userId));
		when(userMapper.findById(userId)).thenReturn(user);

		BusinessException exception = assertThrows(BusinessException.class,
				() -> service.loginByCode(request()));

		assertEquals(ErrorCodes.FORBIDDEN, exception.getCode());
		verify(authService, never()).issueLoginForUser(any(), any(), any(), any(String.class));
	}

	private static DingTalkSsoLoginRequest request() {
		DingTalkSsoLoginRequest request = new DingTalkSsoLoginRequest();
		request.setAuthCode("code");
		request.setState("state");
		request.setApp("desk");
		return request;
	}

	private static FederatedIdentity identity(UUID userId) {
		FederatedIdentity identity = new FederatedIdentity();
		identity.setId(UUID.randomUUID());
		identity.setUserId(userId);
		identity.setProvider(DingTalkClient.PROVIDER);
		identity.setSubject(SUBJECT);
		return identity;
	}

	@Test
	void identityBoundToSystemAccount_isRejectedBeforeLogin() {
		UUID userId = UUID.randomUUID();
		FederatedIdentity identity = identity(userId);
		User user = new User();
		user.setId(userId);
		user.setUsername("iam-admin");
		user.setStatus("ACTIVE");
		user.setUserType(com.iam.domain.UserTypes.SYSTEM);
		when(federatedIdentityMapper.findByProviderAndSubject(DingTalkClient.PROVIDER, SUBJECT)).thenReturn(identity);
		when(userMapper.findById(userId)).thenReturn(user);

		BusinessException ex = assertThrows(BusinessException.class, () -> service.loginByCode(request()));

		assertEquals("系统账号只能用用户名和密码登录", ex.getMessage());
		verify(authService, never()).issueLoginForUser(any(), any(), any(), any(String.class));
		verify(federatedIdentityMapper, never()).updateProfile(any());
	}
}
