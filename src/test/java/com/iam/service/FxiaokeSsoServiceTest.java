package com.iam.service;

import com.iam.client.FxiaokeClient;
import com.iam.client.fxiaoke.FxiaokeEmployee;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.FxiaokeProperties;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.User;
import com.iam.dto.FxiaokeAuthorizeUrlResponse;
import com.iam.dto.FxiaokeSsoLoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.UserResponse;
import com.iam.mapper.UserMapper;
import com.iam.service.FxiaokeAccountProvisioner.LinkOutcome;
import com.iam.service.FxiaokeAccountProvisioner.LinkRejectReason;
import com.iam.service.FxiaokeAccountProvisioner.LinkResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FxiaokeSsoServiceTest {

	private static final String OPEN_USER_ID = "FSUID_unit_test";

	@Mock
	private FxiaokeProperties fxiaokeProperties;
	@Mock
	private FxiaokeClient fxiaokeClient;
	@Mock
	private FxiaokeAccountProvisioner accountProvisioner;
	@Mock
	private UserMapper userMapper;
	@Mock
	private AuthService authService;
	@Mock
	private SsoStateService ssoStateService;
	@Mock
	private AuditService auditService;

	@InjectMocks
	private FxiaokeSsoService fxiaokeSsoService;

	@BeforeEach
	void stubBasics() {
		lenient().when(fxiaokeProperties.isSsoConfigured()).thenReturn(true);
		lenient().when(fxiaokeClient.resolveOpenUserIdByCode("code")).thenReturn(OPEN_USER_ID);
		lenient().when(fxiaokeClient.queryEmployeeByOpenUserId(OPEN_USER_ID))
				.thenReturn(new FxiaokeEmployee(OPEN_USER_ID, "测试", OPEN_USER_ID + "@example.com", null));
	}

	private FederatedIdentity identity(UUID userId) {
		FederatedIdentity identity = new FederatedIdentity();
		identity.setUserId(userId);
		identity.setSubject(OPEN_USER_ID);
		return identity;
	}

	private User activeUser(UUID userId) {
		User user = new User();
		user.setId(userId);
		user.setStatus("ACTIVE");
		return user;
	}

	private static UserResponse userResponse(UUID userId) {
		UserResponse response = new UserResponse();
		response.setId(userId);
		return response;
	}

	@Test
	void authorizeUrl_stateIsLowercaseHex32_andCarriedInUrl() {
		when(fxiaokeProperties.getPublicBaseUrl()).thenReturn("https://ai-uat-portal.hzai.space");
		when(fxiaokeProperties.getRedirectPath()).thenReturn("/notes/sso/fxiaoke");
		when(fxiaokeProperties.normalizedBaseUrl()).thenReturn("https://open.fxiaoke.com");
		when(fxiaokeProperties.getAppId()).thenReturn("FSAID_test");

		FxiaokeAuthorizeUrlResponse first = fxiaokeSsoService.createAuthorizeUrl(null);
		FxiaokeAuthorizeUrlResponse second = fxiaokeSsoService.createAuthorizeUrl(null);

		// 纷享只接受字母数字 state（base64url 的 '-'/'_' 会被拒，errorCode 10006）
		assertTrue(first.getState().matches("^[0-9a-f]{32}$"), first.getState());
		assertTrue(first.getAuthorizeUrl().contains("state=" + first.getState() + "&")
				|| first.getAuthorizeUrl().endsWith("state=" + first.getState()), first.getAuthorizeUrl());
		assertTrue(first.getAuthorizeUrl().startsWith("https://open.fxiaoke.com/oauth2.0/authorize?"));
		assertNotEquals(first.getState(), second.getState());
		verify(ssoStateService).save(first.getState(), "FXIAOKE");
	}

	@Test
	void createState_isAlwaysLowercaseHex32() {
		for (int i = 0; i < 200; i++) {
			String state = FxiaokeSsoService.createState();
			assertTrue(state.matches("^[0-9a-f]{32}$"), state);
		}
	}

	@Test
	void reusesExistingIdentity() {
		UUID userId = UUID.randomUUID();
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(identity(userId));
		when(userMapper.findById(userId)).thenReturn(activeUser(userId));
		LoginResponse expected = new LoginResponse("token", 3600L, userResponse(userId));
		when(authService.issueLoginForUser(
				any(), any(), any(), eq(AuthService.AUTH_METHOD_FXIAOKE))).thenReturn(expected);

		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode("code");
		request.setState("sso-state");
		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request);

		assertEquals("token", response.getAccessToken());
		verify(accountProvisioner, never()).createForOpenUserId(any(), any(), any(), any());
	}

	@Test
	void firstLoginCreatesIdentity() {
		UUID userId = UUID.randomUUID();
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(fxiaokeProperties.isAutoProvision()).thenReturn(true);
		when(accountProvisioner.createForOpenUserId(eq(OPEN_USER_ID), any(), any(), any()))
				.thenReturn(identity(userId));
		when(userMapper.findById(userId)).thenReturn(activeUser(userId));
		when(authService.issueLoginForUser(
				any(), any(), any(), eq(AuthService.AUTH_METHOD_FXIAOKE)))
				.thenReturn(new LoginResponse("token", 3600L, userResponse(userId)));

		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode("code");
		request.setState("sso-state");
		fxiaokeSsoService.loginByFxiaokeCode(request);

		verify(accountProvisioner).createForOpenUserId(eq(OPEN_USER_ID), any(), any(), any());
		verify(accountProvisioner, never()).linkExistingUserByEmail(any(), any(), any(), any());
	}

	@Test
	void autoProvisionDisabledRejectsUnknownUser() {
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(fxiaokeProperties.isAutoProvision()).thenReturn(false);

		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode("code");
		request.setState("sso-state");
		BusinessException ex = assertThrows(BusinessException.class,
				() -> fxiaokeSsoService.loginByFxiaokeCode(request));
		assertEquals(ErrorCodes.SSO_LOGIN_FAILED, ex.getCode());
		assertEquals("账号未开通，请联系管理员", ex.getMessage());
		// 开关关闭：与原逻辑一致，不查员工、不尝试绑定
		verify(fxiaokeClient, never()).queryEmployeeByOpenUserId(anyString());
		verify(accountProvisioner, never()).linkExistingUserByEmail(any(), any(), any(), any());
	}

	@Test
	void switchOff_emailConflict_keepsOldConflictError() {
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(fxiaokeProperties.isAutoProvision()).thenReturn(true);
		when(accountProvisioner.createForOpenUserId(any(), any(), any(), any()))
				.thenThrow(new DuplicateKeyException("uk_users_email"));

		BusinessException ex = assertThrows(BusinessException.class,
				() -> fxiaokeSsoService.loginByFxiaokeCode(loginRequest()));
		assertEquals("该纷享账号的邮箱与已有用户冲突，请联系管理员", ex.getMessage());
		verify(accountProvisioner, never()).linkExistingUserByEmail(any(), any(), any(), any());
	}

	private static FxiaokeSsoLoginRequest loginRequest() {
		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode("code");
		request.setState("sso-state");
		return request;
	}

	private void stubSuccessfulLogin(UUID userId) {
		when(userMapper.findById(userId)).thenReturn(activeUser(userId));
		when(authService.issueLoginForUser(
				any(), any(), any(), eq(AuthService.AUTH_METHOD_FXIAOKE)))
				.thenReturn(new LoginResponse("token", 3600L, userResponse(userId)));
	}

	private static LinkResult linked(UUID userId, UUID tenantId) {
		FederatedIdentity identity = new FederatedIdentity();
		identity.setUserId(userId);
		identity.setSubject(OPEN_USER_ID);
		return new LinkResult(LinkOutcome.LINKED, identity, tenantId, userId, null, null);
	}

	private static LinkResult noMatch() {
		return new LinkResult(LinkOutcome.NO_MATCH, null, null, null, null, null);
	}

	@Test
	void switchOn_linksExistingUser_insteadOfCreating() {
		UUID userId = UUID.randomUUID();
		UUID tenantId = UUID.randomUUID();
		when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(accountProvisioner.linkExistingUserByEmail(eq(OPEN_USER_ID), eq("测试"), eq(OPEN_USER_ID + "@example.com"), any()))
				.thenReturn(linked(userId, tenantId));
		stubSuccessfulLogin(userId);

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(loginRequest());

		assertEquals("token", response.getAccessToken());
		verify(accountProvisioner, never()).createForOpenUserId(any(), any(), any(), any());
		verify(auditService).record(eq(AuditService.SSO_IDENTITY_LINKED), eq(tenantId), eq(userId), eq(true),
				contains("\"matchedBy\":\"email\""));
		verify(auditService).record(eq(AuditService.SSO_SUCCESS), any(), eq(userId), eq(true), any());
	}

	@Test
	void switchOn_autoProvisionOff_stillLinksExistingUser() {
		UUID userId = UUID.randomUUID();
		when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		lenient().when(fxiaokeProperties.isAutoProvision()).thenReturn(false);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(accountProvisioner.linkExistingUserByEmail(any(), any(), any(), any())).thenReturn(linked(userId, UUID.randomUUID()));
		stubSuccessfulLogin(userId);

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(loginRequest());

		assertEquals("token", response.getAccessToken());
		verify(accountProvisioner, never()).createForOpenUserId(any(), any(), any(), any());
	}

	@Test
	void switchOn_noMatch_autoProvisionOn_createsUser() {
		UUID userId = UUID.randomUUID();
		when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		when(fxiaokeProperties.isAutoProvision()).thenReturn(true);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(accountProvisioner.linkExistingUserByEmail(any(), any(), any(), any())).thenReturn(noMatch());
		when(accountProvisioner.createForOpenUserId(eq(OPEN_USER_ID), any(), any(), any()))
				.thenReturn(identity(userId));
		stubSuccessfulLogin(userId);

		fxiaokeSsoService.loginByFxiaokeCode(loginRequest());

		verify(accountProvisioner).createForOpenUserId(eq(OPEN_USER_ID), eq("测试"), eq(OPEN_USER_ID + "@example.com"), any());
		// 员工信息只查一次，绑定与新建共用
		verify(fxiaokeClient).queryEmployeeByOpenUserId(OPEN_USER_ID);
	}

	@Test
	void switchOn_noMatch_autoProvisionOff_rejects() {
		when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		when(fxiaokeProperties.isAutoProvision()).thenReturn(false);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(accountProvisioner.linkExistingUserByEmail(any(), any(), any(), any())).thenReturn(noMatch());

		BusinessException ex = assertThrows(BusinessException.class,
				() -> fxiaokeSsoService.loginByFxiaokeCode(loginRequest()));
		assertEquals("账号未开通，请联系管理员", ex.getMessage());
		verify(accountProvisioner, never()).createForOpenUserId(any(), any(), any(), any());
	}

	@Test
	void switchOn_inactiveUser_rejected_auditedAndNotCreated() {
		UUID userId = UUID.randomUUID();
		when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(accountProvisioner.linkExistingUserByEmail(any(), any(), any(), any())).thenReturn(new LinkResult(
				LinkOutcome.REJECTED, null, null, userId, LinkRejectReason.USER_DISABLED, "账号已停用，请联系管理员"));

		BusinessException ex = assertThrows(BusinessException.class,
				() -> fxiaokeSsoService.loginByFxiaokeCode(loginRequest()));
		assertEquals(ErrorCodes.SSO_LOGIN_FAILED, ex.getCode());
		assertEquals("账号已停用，请联系管理员", ex.getMessage());
		verify(auditService).record(eq(AuditService.SSO_FAILURE), any(), eq(userId), eq(false),
				contains("LINK_USER_DISABLED"));
		verify(accountProvisioner, never()).createForOpenUserId(any(), any(), any(), any());
		verify(authService, never()).issueLoginForUser(any(), any(), any(), anyString());
	}

	@Test
	void switchOn_otherIdentityConflict_rejected() {
		UUID userId = UUID.randomUUID();
		when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(accountProvisioner.linkExistingUserByEmail(any(), any(), any(), any())).thenReturn(new LinkResult(
				LinkOutcome.REJECTED, null, null, userId, LinkRejectReason.OTHER_IDENTITY,
				"该邮箱对应的 IAM 账号已绑定其他纷享账号，请联系管理员"));

		BusinessException ex = assertThrows(BusinessException.class,
				() -> fxiaokeSsoService.loginByFxiaokeCode(loginRequest()));
		assertEquals("该邮箱对应的 IAM 账号已绑定其他纷享账号，请联系管理员", ex.getMessage());
		verify(accountProvisioner, never()).createForOpenUserId(any(), any(), any(), any());
	}

	@Test
	void switchOn_concurrentLink_duplicateKey_reQueriesIdentity() {
		UUID userId = UUID.randomUUID();
		when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID))
				.thenReturn(null)
				.thenReturn(identity(userId));
		when(accountProvisioner.linkExistingUserByEmail(any(), any(), any(), any()))
				.thenThrow(new DuplicateKeyException("uk_federated_identities_provider_subject"));
		stubSuccessfulLogin(userId);

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(loginRequest());

		assertEquals("token", response.getAccessToken());
		verify(accountProvisioner, never()).createForOpenUserId(any(), any(), any(), any());
	}

	@Test
	void concurrentFirstLogin_duplicateKey_reQueriesAndReuses() {
		UUID userId = UUID.randomUUID();
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID))
				.thenReturn(null)
				.thenReturn(identity(userId));
		when(fxiaokeProperties.isAutoProvision()).thenReturn(true);
		when(accountProvisioner.createForOpenUserId(any(), any(), any(), any()))
				.thenThrow(new DuplicateKeyException("conflict"));
		when(userMapper.findById(userId)).thenReturn(activeUser(userId));
		when(authService.issueLoginForUser(
				any(), any(), any(), eq(AuthService.AUTH_METHOD_FXIAOKE)))
				.thenReturn(new LoginResponse("token", 3600L, userResponse(userId)));

		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode("code");
		request.setState("sso-state");
		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request);

		assertEquals("token", response.getAccessToken());
	}

	@Test
	void firstLoginEmailConflict_isRejected_andExistingUserLookedUpReadOnlyForLog() {
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(fxiaokeProperties.isAutoProvision()).thenReturn(true);
		when(accountProvisioner.createForOpenUserId(any(), any(), any(), any()))
				.thenThrow(new DuplicateKeyException("duplicate key value violates unique constraint users_email_key"));
		String conflictEmail = OPEN_USER_ID.toLowerCase() + "@example.com";
		User existing = activeUser(UUID.randomUUID());
		existing.setEmail(conflictEmail);
		when(userMapper.findAllByEmailIgnoreCase(conflictEmail)).thenReturn(List.of(existing));

		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode("code");
		request.setState("sso-state");
		BusinessException ex = assertThrows(BusinessException.class,
				() -> fxiaokeSsoService.loginByFxiaokeCode(request));

		assertEquals(ErrorCodes.SSO_LOGIN_FAILED, ex.getCode());
		verify(userMapper).findAllByEmailIgnoreCase(conflictEmail);
		verify(authService, never()).issueLoginForUser(any(), any(), any(), any(String.class));
	}

	@Test
	void ssoNotConfiguredIsRejected() {
		when(fxiaokeProperties.isSsoConfigured()).thenReturn(false);

		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode("code");
		request.setState("sso-state");
		BusinessException ex = assertThrows(BusinessException.class,
				() -> fxiaokeSsoService.loginByFxiaokeCode(request));
		assertEquals(ErrorCodes.SSO_LOGIN_FAILED, ex.getCode());
	}

	@Test
	void existingIdentityOfSystemAccount_isRejected_withoutIssuingTokens() {
		UUID userId = UUID.randomUUID();
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(identity(userId));
		User system = activeUser(userId);
		system.setUserType(com.iam.domain.UserTypes.SYSTEM);
		when(userMapper.findById(userId)).thenReturn(system);

		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode("code");
		request.setState("sso-state");

		com.iam.common.BusinessException ex = org.junit.jupiter.api.Assertions.assertThrows(
				com.iam.common.BusinessException.class, () -> fxiaokeSsoService.loginByFxiaokeCode(request));
		assertEquals("系统账号只能用用户名和密码登录", ex.getMessage());
		verify(authService, never()).issueLoginForUser(any(), any(), any(), any(String.class));
		verify(userMapper, never()).fillPhoneIfBlank(any(), any());
	}
}
