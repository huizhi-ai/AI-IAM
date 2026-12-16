package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import com.iam.domain.Credential;
import com.iam.domain.Permission;
import com.iam.domain.RefreshToken;
import com.iam.domain.Tenant;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.dto.AccountLookupResponse;
import com.iam.dto.ChangeMyPasswordRequest;
import com.iam.dto.ConfirmPasswordRequest;
import com.iam.dto.LoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.RefreshRequest;
import com.iam.dto.TokenExchangeRequest;
import com.iam.mail.VerificationEmailSender;
import com.iam.mapper.AppMapper;
import com.iam.mapper.CredentialMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RefreshTokenMapper;
import com.iam.mapper.RevokedJtiMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.security.LoginAttemptGuard;
import com.iam.security.PlatformAdminAuthorization;
import com.iam.security.PrincipalLiveCache;
import com.iam.support.AuthContextTestSupport;
import com.iam.support.TestFixtures;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthSecurityHardeningTest {

	@Mock
	private UserMapper userMapper;
	@Mock
	private CredentialMapper credentialMapper;
	@Mock
	private RoleMapper roleMapper;
	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private AppMapper appMapper;
	@Mock
	private UserAppAssignmentMapper userAppAssignmentMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private AppAdminService appAdminService;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private JwtService jwtService;
	@Mock
	private EmailVerificationStore emailVerificationStore;
	@Mock
	private VerificationEmailSender verificationEmailSender;
	@Mock
	private AuditService auditService;
	@Mock
	private RefreshTokenMapper refreshTokenMapper;
	@Mock
	private RevokedJtiMapper revokedJtiMapper;
	@Mock
	private TenantMapper tenantMapper;
	@Mock
	private UserOrgMembershipMapper userOrgMembershipMapper;
	@Mock
	private PlatformAdminAuthorization platformAdminAuthorization;

	private IamProperties iamProperties;
	private PrincipalLiveCache principalLiveCache;
	private LoginAttemptGuard loginAttemptGuard;
	private RefreshTokenFamilyRevoker refreshTokenFamilyRevoker;
	private AuthService authService;

	@BeforeEach
	void setUp() {
		iamProperties = new IamProperties();
		iamProperties.getLoginGuard().setMaxFailedAttempts(3);
		iamProperties.getLoginGuard().setLockMinutes(5);
		iamProperties.getLoginGuard().setAccountStatusMaxPerMinute(2);
		iamProperties.getOauth().setIssueRefreshOnGatewayExchange(false);

		principalLiveCache = new PrincipalLiveCache();
		loginAttemptGuard = new LoginAttemptGuard(iamProperties);
		refreshTokenFamilyRevoker = new RefreshTokenFamilyRevoker(refreshTokenMapper, auditService);

		authService = new AuthService(
				userMapper,
				credentialMapper,
				roleMapper,
				permissionMapper,
				appMapper,
				userAppAssignmentMapper,
				tenantMembershipMapper,
				appAdminService,
				passwordEncoder,
				jwtService,
				emailVerificationStore,
				verificationEmailSender,
				iamProperties,
				auditService,
				refreshTokenMapper,
				revokedJtiMapper,
				tenantMapper,
				userOrgMembershipMapper,
				principalLiveCache,
				platformAdminAuthorization);
		ReflectionTestUtils.setField(authService, "loginAttemptGuard", loginAttemptGuard);
		ReflectionTestUtils.setField(authService, "refreshTokenFamilyRevoker", refreshTokenFamilyRevoker);

		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setRemoteAddr("10.0.0.10");
		request.addHeader("User-Agent", "JUnit/1.0");
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
	}

	@AfterEach
	void tearDown() {
		RequestContextHolder.resetRequestAttributes();
		AuthContextTestSupport.clear();
	}

	@Test
	void refresh_reuseDetectedRevokesWholeTokenFamily() {
		UUID familyId = UUID.randomUUID();
		RefreshToken stored = new RefreshToken();
		stored.setId(UUID.randomUUID());
		stored.setFamilyId(familyId);
		stored.setTenantId(TestFixtures.TENANT_ID);
		stored.setUserId(TestFixtures.USER_ID);
		stored.setTokenHash("hash");
		stored.setRevokedAt(OffsetDateTime.now().minusSeconds(10));
		stored.setExpiresAt(OffsetDateTime.now().plusDays(7));

		when(refreshTokenMapper.findByTokenHash(any())).thenReturn(stored);

		RefreshRequest req = new RefreshRequest();
		req.setRefreshToken("replayed-refresh-token");

		assertThatThrownBy(() -> authService.refresh(req))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode())
						.isEqualTo(ErrorCodes.TOKEN_REUSE_DETECTED));

		verify(refreshTokenMapper).revokeByFamilyId(familyId);
		verify(auditService).record(eq(AuditService.TOKEN_REUSE_DETECTED), eq(TestFixtures.TENANT_ID),
				eq(TestFixtures.USER_ID), eq(false), any());
	}

	@Test
	void refresh_concurrentCasFailureRevokesFamily() {
		UUID familyId = UUID.randomUUID();
		RefreshToken stored = new RefreshToken();
		stored.setId(UUID.randomUUID());
		stored.setFamilyId(familyId);
		stored.setTenantId(TestFixtures.TENANT_ID);
		stored.setUserId(TestFixtures.USER_ID);
		stored.setTokenHash("hash");
		stored.setRevokedAt(null);
		stored.setExpiresAt(OffsetDateTime.now().plusDays(7));

		when(refreshTokenMapper.findByTokenHash(any())).thenReturn(stored);
		when(userMapper.findById(TestFixtures.USER_ID)).thenReturn(TestFixtures.activeUser());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, TestFixtures.USER_ID))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, TestFixtures.USER_ID));
		when(refreshTokenMapper.revoke(stored.getId())).thenReturn(0);

		RefreshRequest req = new RefreshRequest();
		req.setRefreshToken("raced-refresh-token");

		assertThatThrownBy(() -> authService.refresh(req))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode())
						.isEqualTo(ErrorCodes.TOKEN_REUSE_DETECTED));

		verify(refreshTokenMapper).revokeByFamilyId(familyId);
	}

	@Test
	void login_locksOutAfterMaxFailedAttempts() {
		User user = TestFixtures.activeUser();
		Credential cred = TestFixtures.passwordCredential("hashed");
		when(userMapper.findByEmail("user@example.com")).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), "PASSWORD")).thenReturn(cred);
		when(passwordEncoder.matches("wrong", "hashed")).thenReturn(false);

		LoginRequest req = new LoginRequest();
		req.setEmail("user@example.com");
		req.setPassword("wrong");

		for (int i = 0; i < 3; i++) {
			assertThatThrownBy(() -> authService.login(req)).isInstanceOf(BusinessException.class);
		}
		assertThatThrownBy(() -> authService.login(req))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode())
						.isEqualTo(ErrorCodes.TOO_MANY_REQUESTS));
	}

	@Test
	void accountStatus_neutralizesEnumerationAndEnforcesRateLimit() {
		when(userMapper.findByEmail("nobody@example.com")).thenReturn(null);
		AccountLookupResponse r1 = authService.lookupAccountStatus("nobody@example.com");
		assertThat(r1.isActivated()).isTrue();

		User sys = TestFixtures.activeUser();
		sys.setUserType("SYSTEM");
		when(userMapper.findByEmail("sys@example.com")).thenReturn(sys);
		AccountLookupResponse r2 = authService.lookupAccountStatus("sys@example.com");
		assertThat(r2.isActivated()).isTrue();

		assertThatThrownBy(() -> authService.lookupAccountStatus("nobody@example.com"))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode())
						.isEqualTo(ErrorCodes.TOO_MANY_REQUESTS));
	}

	@Test
	void changeMyPassword_enforcesStrongPolicyForAdminsAndSystemUsers() {
		User user = TestFixtures.activeUser();
		Credential cred = TestFixtures.passwordCredential("hashed");
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), "PASSWORD")).thenReturn(cred);
		when(passwordEncoder.matches("OldPass1!", "hashed")).thenReturn(true);
		when(platformAdminAuthorization.isUserPlatformAdmin(user.getId())).thenReturn(false);
		when(platformAdminAuthorization.isUserConsoleAdmin(user.getId())).thenReturn(true);

		ChangeMyPasswordRequest weak = new ChangeMyPasswordRequest();
		weak.setCurrentPassword("OldPass1!");
		weak.setNewPassword("123456");
		weak.setConfirmPassword("123456");

		assertThatThrownBy(() -> authService.changeMyPassword(user.getId(), weak))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("至少");
	}

	@Test
	void confirmPasswordReset_enforcesStrongPolicyForAdmins() {
		User user = TestFixtures.activeUser();
		when(userMapper.findByEmail("user@example.com")).thenReturn(user);
		when(emailVerificationStore.findValid(eq("user@example.com"), eq(VerificationPurpose.PASSWORD_RESET), any()))
				.thenReturn(Optional.of(new EmailVerificationStore.StoredCode("hash", OffsetDateTime.now().plusMinutes(5), OffsetDateTime.now())));
		when(passwordEncoder.matches("123456", "hash")).thenReturn(true);
		when(platformAdminAuthorization.isUserPlatformAdmin(user.getId())).thenReturn(false);
		when(platformAdminAuthorization.isUserConsoleAdmin(user.getId())).thenReturn(true);

		ConfirmPasswordRequest weak = new ConfirmPasswordRequest();
		weak.setEmail("user@example.com");
		weak.setCode("123456");
		weak.setNewPassword("123456");
		weak.setConfirmPassword("123456");

		assertThatThrownBy(() -> authService.confirmPasswordReset(weak))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("至少");
	}

	@Test
	void exchange_forGatewayAudience_omitsRefreshTokenAndUsesRoleScopePermissions() {
		User user = TestFixtures.activeUser();
		Tenant tenant = TestFixtures.tenant();
		TenantMembership membership = TestFixtures.membership(tenant.getId(), user.getId());

		when(jwtService.isAllowedAudience("ai")).thenReturn(true);
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(tenantMembershipMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(membership);
		lenient().when(roleMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of());
		Permission aiChat = new Permission();
		aiChat.setId(UUID.randomUUID());
		aiChat.setCode("ai.chat");
		aiChat.setKind("SCOPE");
		aiChat.setGatewayAudience("ai");
		aiChat.setAutoGrantOnAppAccess(false);
		when(permissionMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of(aiChat));
		when(permissionMapper.findGatewayScopes()).thenReturn(List.of(aiChat));
		when(userOrgMembershipMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of());
		when(jwtService.createAccessToken(any())).thenReturn("ai-access-jwt");

		TokenExchangeRequest req = new TokenExchangeRequest();
		req.setAudience("ai");
		req.setTenantId(tenant.getId());

		LoginResponse res = authService.exchange(user.getId(), req);
		assertThat(res.getAccessToken()).isEqualTo("ai-access-jwt");
		assertThat(res.getRefreshToken()).isNull();

		ArgumentCaptor<AccessTokenClaims> claimsCaptor = ArgumentCaptor.forClass(AccessTokenClaims.class);
		verify(jwtService).createAccessToken(claimsCaptor.capture());
		assertThat(claimsCaptor.getValue().audience()).isEqualTo("ai");
		assertThat(claimsCaptor.getValue().permissions()).containsExactly("ai.chat");
		assertThat(claimsCaptor.getValue().roles()).isEmpty();
		assertThat(claimsCaptor.getValue().dataScope()).isNull();
		assertThat(claimsCaptor.getValue().actorSubject()).isNull();
	}

	@Test
	void confirmActivation_enforcesStrongPolicyForAdmins() {
		User user = TestFixtures.activeUser();
		when(userMapper.findByEmail("user@example.com")).thenReturn(user);
		when(emailVerificationStore.findValid(eq("user@example.com"), eq(VerificationPurpose.ACTIVATION), any()))
				.thenReturn(Optional.of(new EmailVerificationStore.StoredCode("hash", OffsetDateTime.now().plusMinutes(5), OffsetDateTime.now())));
		when(passwordEncoder.matches("123456", "hash")).thenReturn(true);
		when(platformAdminAuthorization.isUserPlatformAdmin(user.getId())).thenReturn(false);
		when(platformAdminAuthorization.isUserConsoleAdmin(user.getId())).thenReturn(true);

		ConfirmPasswordRequest weak = new ConfirmPasswordRequest();
		weak.setEmail("user@example.com");
		weak.setCode("123456");
		weak.setNewPassword("123456");
		weak.setConfirmPassword("123456");

		assertThatThrownBy(() -> authService.confirmActivation(weak))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("至少");
	}

	@Test
	void issueLoginForUser_withScopeFilterNarrowsJwtAndRefreshScopes() {
		User user = TestFixtures.activeUser();
		Tenant tenant = TestFixtures.tenant();
		TenantMembership membership = TestFixtures.membership(tenant.getId(), user.getId());
		UUID oauthClientId = UUID.randomUUID();

		when(tenantMembershipMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(membership);
		lenient().when(roleMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of());
		Permission p1 = TestFixtures.permission("ai.chat");
		Permission p2 = TestFixtures.permission("notes.deal:read");
		when(permissionMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of(p1, p2));
		when(userOrgMembershipMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of());
		when(jwtService.createAccessToken(any())).thenReturn("oauth-scoped-jwt");

		LoginResponse res = authService.issueLoginForUser(
				user, tenant.getId(), null, oauthClientId, List.of("ai.chat"));
		assertThat(res.getAccessToken()).isEqualTo("oauth-scoped-jwt");
		assertThat(res.getUser().getPermissions()).containsExactly("ai.chat");

		ArgumentCaptor<AccessTokenClaims> claimsCaptor = ArgumentCaptor.forClass(AccessTokenClaims.class);
		verify(jwtService).createAccessToken(claimsCaptor.capture());
		assertThat(claimsCaptor.getValue().permissions()).containsExactly("ai.chat");

		ArgumentCaptor<RefreshToken> refreshCaptor = ArgumentCaptor.forClass(RefreshToken.class);
		verify(refreshTokenMapper).insert(refreshCaptor.capture());
		assertThat(refreshCaptor.getValue().getScopes()).isEqualTo("ai.chat");
	}

	@Test
	void refresh_withinRotationGraceReturnsGrace40103WithoutRevokingFamily() {
		UUID familyId = UUID.randomUUID();
		UUID tokenId = UUID.randomUUID();
		RefreshToken stored = new RefreshToken();
		stored.setId(tokenId);
		stored.setFamilyId(familyId);
		stored.setTenantId(TestFixtures.TENANT_ID);
		stored.setUserId(TestFixtures.USER_ID);
		stored.setTokenHash("hash");
		stored.setRevokedAt(OffsetDateTime.now().minusSeconds(1));
		stored.setExpiresAt(OffsetDateTime.now().plusDays(7));

		RefreshToken child = new RefreshToken();
		child.setId(UUID.randomUUID());
		child.setParentId(tokenId);
		child.setFamilyId(familyId);
		child.setCreatedAt(OffsetDateTime.now().minusSeconds(1));
		child.setExpiresAt(OffsetDateTime.now().plusDays(14));

		when(refreshTokenMapper.findByTokenHash(any())).thenReturn(stored);
		when(refreshTokenMapper.findActiveChildByParentId(tokenId)).thenReturn(child);

		RefreshRequest req = new RefreshRequest();
		req.setRefreshToken("concurrent-tab-token");

		assertThatThrownBy(() -> authService.refresh(req))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode())
						.isEqualTo(ErrorCodes.REFRESH_ROTATED_GRACE));

		verify(refreshTokenMapper, org.mockito.Mockito.never()).revokeByFamilyId(any());
	}

	@Test
	void issueLoginForUser_withoutScopeFilterDoesNotFreezeRefreshSnapshotAndRefreshPicksUpNewPerms() {
		User user = TestFixtures.activeUser();
		Tenant tenant = TestFixtures.tenant();
		TenantMembership membership = TestFixtures.membership(tenant.getId(), user.getId());
		UUID oauthClientId = UUID.randomUUID();

		when(tenantMembershipMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(membership);
		lenient().when(roleMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of());
		Permission p1 = TestFixtures.permission("notes.deal:read");
		Permission p2 = TestFixtures.permission("ai.chat");
		when(permissionMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of(p1));
		when(userOrgMembershipMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of());
		when(jwtService.createAccessToken(any())).thenReturn("portal-jwt-1", "portal-jwt-2");

		authService.issueLoginForUser(user, tenant.getId(), null, oauthClientId);

		ArgumentCaptor<RefreshToken> refreshCaptor = ArgumentCaptor.forClass(RefreshToken.class);
		verify(refreshTokenMapper).insert(refreshCaptor.capture());
		assertThat(refreshCaptor.getValue().getScopes()).isNull();

		// Now simulate user received a new permission before refresh
		RefreshToken stored = new RefreshToken();
		stored.setId(UUID.randomUUID());
		stored.setFamilyId(UUID.randomUUID());
		stored.setTenantId(tenant.getId());
		stored.setUserId(user.getId());
		stored.setClientId(oauthClientId);
		stored.setAudience("portal");
		stored.setScopes(null);
		stored.setExpiresAt(OffsetDateTime.now().plusDays(7));
		when(refreshTokenMapper.findByTokenHash(any())).thenReturn(stored);
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(refreshTokenMapper.revoke(stored.getId())).thenReturn(1);
		when(permissionMapper.findByTenantIdAndUserId(tenant.getId(), user.getId())).thenReturn(List.of(p1, p2));

		RefreshRequest req = new RefreshRequest();
		req.setRefreshToken("full-portal-refresh");
		LoginResponse refreshed = authService.refresh(req);
		assertThat(refreshed.getUser().getPermissions()).containsExactlyInAnyOrder("ai.chat", "notes.deal:read");
	}
}
