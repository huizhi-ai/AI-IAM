package com.iam.service;

import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import com.iam.domain.App;
import com.iam.domain.Credential;
import com.iam.domain.Permission;
import com.iam.domain.Role;
import com.iam.domain.TenantMembership;
import com.iam.domain.User;
import com.iam.domain.UserAppAssignment;
import com.iam.dto.AppResponse;
import com.iam.dto.ConfirmPasswordRequest;
import com.iam.dto.LoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.SwitchContextRequest;
import com.iam.dto.TokenExchangeRequest;
import com.iam.dto.TokenIntrospectResponse;
import com.iam.dto.UserResponse;
import com.iam.mail.VerificationEmailSender;
import com.iam.mapper.AppMapper;
import com.iam.mapper.CredentialMapper;
import com.iam.mapper.PermissionMapper;
import com.iam.mapper.RoleMapper;
import com.iam.mapper.TenantMembershipMapper;
import com.iam.mapper.RefreshTokenMapper;
import com.iam.mapper.RevokedJtiMapper;
import com.iam.mapper.TenantMapper;
import com.iam.mapper.UserAppAssignmentMapper;
import com.iam.mapper.UserMapper;
import com.iam.mapper.UserOrgMembershipMapper;
import com.iam.security.PrincipalLiveCache;
import com.iam.support.TestFixtures;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

	@Mock
	private UserMapper userMapper;
	@Mock
	private CredentialMapper credentialMapper;
	@Mock
	private RoleMapper roleMapper;
	@Mock
	private PermissionMapper permissionMapper;
	@Mock
	private TenantMembershipMapper tenantMembershipMapper;
	@Mock
	private PasswordEncoder passwordEncoder;
	@Mock
	private JwtService jwtService;
	@Mock
	private EmailVerificationStore verificationStore;
	@Mock
	private VerificationEmailSender verificationEmailSender;
	@Mock
	private AppMapper appMapper;
	@Mock
	private UserAppAssignmentMapper userAppAssignmentMapper;
	@Mock
	private AppAdminService appAdminService;
	@Mock
	private IamProperties iamProperties;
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
	private com.iam.security.PlatformAdminAuthorization platformAdminAuthorization;
	@Spy
	private PrincipalLiveCache principalLiveCache = new PrincipalLiveCache();

	@InjectMocks
	private AuthService authService;

	private User user;

	@BeforeEach
	void setUp() {
		user = TestFixtures.activeUser();
	}

	private void stubVerificationConfig() {
		IamProperties.Verification verification = new IamProperties.Verification();
		verification.setCodeTtlMinutes(10);
		verification.setResendIntervalSeconds(60);
		when(iamProperties.getVerification()).thenReturn(verification);
	}

	private void stubSuccessfulLogin(Credential credential) {
		when(passwordEncoder.matches(TestFixtures.PASSWORD, credential.getSecretHash())).thenReturn(true);
		when(tenantMembershipMapper.findByUserId(user.getId()))
				.thenReturn(List.of(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId())));
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));
		when(roleMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of(TestFixtures.tenantAdminRole()));
		when(permissionMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of());
		stubIssueTokens();
	}

	private void stubIssueTokens() {
		when(jwtService.createAccessToken(any(AccessTokenClaims.class))).thenReturn("token");
		when(jwtService.accessTokenExpiresInSeconds()).thenReturn(3600L);
		org.mockito.Mockito.lenient().when(iamProperties.getDefaultAudience()).thenReturn("portal");
		org.mockito.Mockito.lenient().when(iamProperties.getRefreshTokenExpireDays()).thenReturn(14);
		org.mockito.Mockito.lenient().when(userOrgMembershipMapper.findByTenantIdAndUserId(any(), any())).thenReturn(List.of());
		org.mockito.Mockito.lenient().when(refreshTokenMapper.insert(any())).thenReturn(1);
	}

	private void stubAppAssignment(UUID appId) {
		UserAppAssignment assignment = new UserAppAssignment();
		assignment.setTenantId(TestFixtures.TENANT_ID);
		assignment.setUserId(user.getId());
		assignment.setAppId(appId);
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(
				TestFixtures.TENANT_ID, user.getId(), appId)).thenReturn(assignment);
	}

	private static final UUID DESK_APP_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
	private static final UUID NOTES_APP_ID = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");

	private App deskApp() {
		App app = new App();
		app.setId(DESK_APP_ID);
		app.setTenantId(TestFixtures.TENANT_ID);
		app.setCode("desk");
		app.setName("Desk");
		app.setEnabled(true);
		return app;
	}

	private App notesApp() {
		App app = new App();
		app.setId(NOTES_APP_ID);
		app.setTenantId(TestFixtures.TENANT_ID);
		app.setCode("notes");
		app.setName("Notes");
		app.setEnabled(true);
		return app;
	}

	private void stubAppCatalog() {
		when(userAppAssignmentMapper.findAssignedAppsByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of(deskApp()));
	}

	private ConfirmPasswordRequest confirmRequest() {
		ConfirmPasswordRequest request = new ConfirmPasswordRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setCode("123456");
		request.setNewPassword(TestFixtures.PASSWORD);
		request.setConfirmPassword(TestFixtures.PASSWORD);
		return request;
	}

	private void stubValidVerificationCode(String purpose) {
		when(verificationStore.findValid(eq(TestFixtures.EMAIL), eq(purpose), any()))
				.thenReturn(Optional.of(new EmailVerificationStore.StoredCode(
						"hash", OffsetDateTime.now().plusMinutes(5), OffsetDateTime.now())));
		when(passwordEncoder.matches("123456", "hash")).thenReturn(true);
	}

	@Test
	void login_withEmail_returnsToken() {
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword(TestFixtures.PASSWORD);
		Credential credential = TestFixtures.passwordCredential("hash");
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		stubSuccessfulLogin(credential);

		LoginResponse response = authService.login(request);

		assertThat(response.getAccessToken()).isEqualTo("token");
		assertThat(response.getUser().getEmail()).isEqualTo(TestFixtures.EMAIL);
	}

	@Test
	void login_withMixedCaseEmail_looksUpNormalizedEmail() {
		LoginRequest request = new LoginRequest();
		request.setEmail("  User@Example.COM ");
		request.setPassword(TestFixtures.PASSWORD);
		Credential credential = TestFixtures.passwordCredential("hash");
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		stubSuccessfulLogin(credential);

		assertThat(authService.login(request).getAccessToken()).isEqualTo("token");
		verify(userMapper).findByEmail(TestFixtures.EMAIL);
	}

	@Test
	void login_withAmbiguousEmail_isRejectedAsBadCredentials() {
		LoginRequest request = new LoginRequest();
		request.setEmail("User@Example.com");
		request.setPassword(TestFixtures.PASSWORD);
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenThrow(
				new com.iam.common.AmbiguousEmailException(TestFixtures.EMAIL, List.of(new User(), new User())));

		assertThatThrownBy(() -> authService.login(request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("用户名或密码错误")
				.extracting("code").isEqualTo(ErrorCodes.UNAUTHORIZED);
		verify(credentialMapper, never()).findByUserIdAndType(any(), anyString());
	}

	@Test
	void login_withUsername_returnsToken() {
		LoginRequest request = new LoginRequest();
		request.setUsername("testuser");
		request.setPassword(TestFixtures.PASSWORD);
		Credential credential = TestFixtures.passwordCredential("hash");
		when(userMapper.findByUsername("testuser")).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		stubSuccessfulLogin(credential);

		LoginResponse response = authService.login(request);

		assertThat(response.getAccessToken()).isEqualTo("token");
		verify(userMapper).findByUsername("testuser");
		verify(userMapper, never()).findByEmail(anyString());
	}

	@Test
	void login_whenUserNotFound_throwsUnauthorized() {
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword(TestFixtures.PASSWORD);
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(null);

		assertThatThrownBy(() -> authService.login(request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("用户名或密码错误")
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED));
	}

	@Test
	void login_whenUserDisabled_throwsUnauthorized() {
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword(TestFixtures.PASSWORD);
		user.setStatus("DISABLED");
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);

		assertThatThrownBy(() -> authService.login(request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("用户名或密码错误")
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED));
	}

	@Test
	void login_whenNoCredential_throwsUnauthorized() {
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword(TestFixtures.PASSWORD);
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(null);

		assertThatThrownBy(() -> authService.login(request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("用户名或密码错误")
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED));
	}

	@Test
	void login_withWrongPassword_throwsUnauthorized() {
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword("wrong");
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD))
				.thenReturn(TestFixtures.passwordCredential("hash"));
		when(passwordEncoder.matches("wrong", "hash")).thenReturn(false);

		assertThatThrownBy(() -> authService.login(request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("用户名或密码错误")
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.UNAUTHORIZED));
	}

	@Test
	void login_withoutEmailOrUsername_throwsBadRequest() {
		LoginRequest request = new LoginRequest();
		request.setPassword(TestFixtures.PASSWORD);

		assertThatThrownBy(() -> authService.login(request))
				.isInstanceOf(BusinessException.class)
				.hasMessage("email or username is required");
	}

	@Test
	void login_usesFallbackTenantWhenNoPrimaryMembership() {
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword(TestFixtures.PASSWORD);
		Credential credential = TestFixtures.passwordCredential("hash");
		UUID fallbackTenantId = UUID.fromString("99999999-9999-9999-9999-999999999999");
		TenantMembership membership = TestFixtures.membership(fallbackTenantId, user.getId());
		membership.setIsPrimary(false);
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		when(passwordEncoder.matches(TestFixtures.PASSWORD, "hash")).thenReturn(true);
		when(tenantMembershipMapper.findByUserId(user.getId())).thenReturn(List.of(membership));
		when(tenantMembershipMapper.findByTenantIdAndUserId(fallbackTenantId, user.getId())).thenReturn(membership);
		when(roleMapper.findByTenantIdAndUserId(fallbackTenantId, user.getId())).thenReturn(List.of());
		when(permissionMapper.findByTenantIdAndUserId(fallbackTenantId, user.getId())).thenReturn(List.of());
		stubIssueTokens();

		authService.login(request);

		org.mockito.ArgumentCaptor<AccessTokenClaims> captor =
				org.mockito.ArgumentCaptor.forClass(AccessTokenClaims.class);
		verify(jwtService).createAccessToken(captor.capture());
		assertThat(captor.getValue().tenantId()).isEqualTo(fallbackTenantId);
		assertThat(captor.getValue().authMethod()).isEqualTo(AuthService.AUTH_METHOD_PASSWORD);
	}

	@Test
	void login_passesNullTenantWhenNoMembership() {
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword(TestFixtures.PASSWORD);
		Credential credential = TestFixtures.passwordCredential("hash");
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		when(passwordEncoder.matches(TestFixtures.PASSWORD, "hash")).thenReturn(true);
		when(tenantMembershipMapper.findByUserId(user.getId())).thenReturn(List.of());
		stubIssueTokens();

		authService.login(request);

		org.mockito.ArgumentCaptor<AccessTokenClaims> captor =
				org.mockito.ArgumentCaptor.forClass(AccessTokenClaims.class);
		verify(jwtService).createAccessToken(captor.capture());
		assertThat(captor.getValue().tenantId()).isNull();
	}

	@Test
	void me_returnsUserResponse() {
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(tenantMembershipMapper.findByUserId(user.getId()))
				.thenReturn(List.of(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId())));
		when(roleMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId())).thenReturn(List.of());
		when(permissionMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId())).thenReturn(List.of());

		assertThat(authService.me(user.getId()).getEmail()).isEqualTo(TestFixtures.EMAIL);
	}

	@Test
	void me_whenUserMissing_throwsNotFound() {
		when(userMapper.findById(user.getId())).thenReturn(null);

		assertThatThrownBy(() -> authService.me(user.getId()))
				.isInstanceOf(BusinessException.class)
				.hasMessage("User not found");
	}

	@Test
	void toUserResponse_mapsUserFields() {
		UserResponse response = AuthService.toUserResponse(user, List.of("tenant.admin"));

		assertThat(response.getId()).isEqualTo(user.getId());
		assertThat(response.getEmail()).isEqualTo(TestFixtures.EMAIL);
		assertThat(response.getUsername()).isEqualTo("testuser");
		assertThat(response.getRoles()).containsExactly("tenant.admin");
	}

	@Test
	void sendActivationCode_whenAlreadyActivated_throwsBadRequest() {
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD))
				.thenReturn(new Credential());

		assertThatThrownBy(() -> authService.sendActivationCode(TestFixtures.EMAIL))
				.hasMessageContaining("already activated");
	}

	@Test
	void sendActivationCode_whenUserNotFound_throwsNotFound() {
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(null);

		assertThatThrownBy(() -> authService.sendActivationCode(TestFixtures.EMAIL))
				.hasMessage("User not found");
	}

	@Test
	void sendActivationCode_whenUserDisabled_throwsBadRequest() {
		user.setStatus("DISABLED");
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);

		assertThatThrownBy(() -> authService.sendActivationCode(TestFixtures.EMAIL))
				.hasMessage("User is disabled");
	}

	@Test
	void sendActivationCode_normalizesEmail() {
		stubVerificationConfig();
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(null);
		when(verificationStore.wasSentRecently(anyString(), eq(VerificationPurpose.ACTIVATION), any())).thenReturn(false);
		when(passwordEncoder.encode(anyString())).thenReturn("code-hash");

		authService.sendActivationCode("  User@Example.com  ");

		verify(userMapper).findByEmail(TestFixtures.EMAIL);
		verify(verificationStore).save(eq(TestFixtures.EMAIL), eq(VerificationPurpose.ACTIVATION), anyString(), any(), any());
	}

	@Test
	void sendActivationCode_sendsEmailWhenEligible() {
		stubVerificationConfig();
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(null);
		when(verificationStore.wasSentRecently(anyString(), eq(VerificationPurpose.ACTIVATION), any())).thenReturn(false);
		when(passwordEncoder.encode(anyString())).thenReturn("code-hash");

		authService.sendActivationCode(TestFixtures.EMAIL);

		verify(verificationStore).save(eq(TestFixtures.EMAIL), eq(VerificationPurpose.ACTIVATION), eq("code-hash"), any(), any());
		verify(verificationEmailSender).sendVerificationCode(eq(TestFixtures.EMAIL), anyString());
	}

	@Test
	void sendActivationCode_whenSentRecently_throwsTooFrequent() {
		stubVerificationConfig();
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(null);
		when(verificationStore.wasSentRecently(anyString(), eq(VerificationPurpose.ACTIVATION), any())).thenReturn(true);

		assertThatThrownBy(() -> authService.sendActivationCode(TestFixtures.EMAIL))
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.VERIFICATION_TOO_FREQUENT));

		verify(verificationEmailSender, never()).sendVerificationCode(anyString(), anyString());
	}

	@Test
	void confirmActivation_withMismatchedPasswords_throwsBadRequest() {
		ConfirmPasswordRequest request = confirmRequest();
		request.setConfirmPassword("password999");

		assertThatThrownBy(() -> authService.confirmActivation(request))
				.hasMessage("Passwords do not match");
	}

	@Test
	void confirmActivation_withInvalidCode_throwsBadRequest() {
		ConfirmPasswordRequest request = confirmRequest();
		when(verificationStore.findValid(eq(TestFixtures.EMAIL), eq(VerificationPurpose.ACTIVATION), any()))
				.thenReturn(Optional.empty());

		assertThatThrownBy(() -> authService.confirmActivation(request))
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.VERIFICATION_INVALID));
	}

	@Test
	void confirmActivation_whenAlreadyActivated_throwsBadRequest() {
		ConfirmPasswordRequest request = confirmRequest();
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		stubValidVerificationCode(VerificationPurpose.ACTIVATION);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD))
				.thenReturn(new Credential());

		assertThatThrownBy(() -> authService.confirmActivation(request))
				.hasMessage("Account already activated");
	}

	@Test
	void confirmActivation_whenUserNotFound_throwsNotFound() {
		ConfirmPasswordRequest request = confirmRequest();
		stubValidVerificationCode(VerificationPurpose.ACTIVATION);
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(null);

		assertThatThrownBy(() -> authService.confirmActivation(request))
				.hasMessage("User not found");
	}

	@Test
	void confirmActivation_createsCredentialAndRemovesCode() {
		ConfirmPasswordRequest request = confirmRequest();
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		stubValidVerificationCode(VerificationPurpose.ACTIVATION);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(null);
		when(passwordEncoder.encode(TestFixtures.PASSWORD)).thenReturn("new-hash");

		authService.confirmActivation(request);

		ArgumentCaptor<Credential> captor = ArgumentCaptor.forClass(Credential.class);
		verify(credentialMapper).insert(captor.capture());
		assertThat(captor.getValue().getUserId()).isEqualTo(user.getId());
		assertThat(captor.getValue().getSecretHash()).isEqualTo("new-hash");
		verify(verificationStore).remove(TestFixtures.EMAIL, VerificationPurpose.ACTIVATION);
	}

	@Test
	void sendPasswordResetCode_whenNotActivated_throwsBadRequest() {
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(null);

		assertThatThrownBy(() -> authService.sendPasswordResetCode(TestFixtures.EMAIL))
				.hasMessageContaining("not activated");
	}

	@Test
	void sendPasswordResetCode_whenUserNotFound_throwsNotFound() {
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(null);

		assertThatThrownBy(() -> authService.sendPasswordResetCode(TestFixtures.EMAIL))
				.hasMessage("User not found");
	}

	@Test
	void sendPasswordResetCode_whenUserDisabled_throwsBadRequest() {
		user.setStatus("DISABLED");
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);

		assertThatThrownBy(() -> authService.sendPasswordResetCode(TestFixtures.EMAIL))
				.hasMessage("User is disabled");
	}

	@Test
	void sendPasswordResetCode_sendsEmailWhenEligible() {
		stubVerificationConfig();
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD))
				.thenReturn(TestFixtures.passwordCredential("hash"));
		when(verificationStore.wasSentRecently(anyString(), eq(VerificationPurpose.PASSWORD_RESET), any())).thenReturn(false);
		when(passwordEncoder.encode(anyString())).thenReturn("code-hash");

		authService.sendPasswordResetCode(TestFixtures.EMAIL);

		verify(verificationStore).save(eq(TestFixtures.EMAIL), eq(VerificationPurpose.PASSWORD_RESET), eq("code-hash"), any(), any());
		verify(verificationEmailSender).sendVerificationCode(eq(TestFixtures.EMAIL), anyString());
	}

	@Test
	void sendPasswordResetCode_whenSentRecently_throwsTooFrequent() {
		stubVerificationConfig();
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD))
				.thenReturn(TestFixtures.passwordCredential("hash"));
		when(verificationStore.wasSentRecently(anyString(), eq(VerificationPurpose.PASSWORD_RESET), any())).thenReturn(true);

		assertThatThrownBy(() -> authService.sendPasswordResetCode(TestFixtures.EMAIL))
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.VERIFICATION_TOO_FREQUENT));
	}

	@Test
	void confirmPasswordReset_withMismatchedPasswords_throwsBadRequest() {
		ConfirmPasswordRequest request = confirmRequest();
		request.setConfirmPassword("password999");

		assertThatThrownBy(() -> authService.confirmPasswordReset(request))
				.hasMessage("Passwords do not match");
	}

	@Test
	void confirmPasswordReset_withInvalidCode_throwsBadRequest() {
		ConfirmPasswordRequest request = confirmRequest();
		when(verificationStore.findValid(eq(TestFixtures.EMAIL), eq(VerificationPurpose.PASSWORD_RESET), any()))
				.thenReturn(Optional.empty());

		assertThatThrownBy(() -> authService.confirmPasswordReset(request))
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.VERIFICATION_INVALID));
	}

	@Test
	void confirmPasswordReset_whenNotActivated_throwsBadRequest() {
		ConfirmPasswordRequest request = confirmRequest();
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		stubValidVerificationCode(VerificationPurpose.PASSWORD_RESET);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(null);

		assertThatThrownBy(() -> authService.confirmPasswordReset(request))
				.hasMessageContaining("not activated");
	}

	@Test
	void confirmPasswordReset_updatesCredentialAndRemovesCode() {
		ConfirmPasswordRequest request = confirmRequest();
		Credential credential = TestFixtures.passwordCredential("old-hash");
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		stubValidVerificationCode(VerificationPurpose.PASSWORD_RESET);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		when(passwordEncoder.encode(TestFixtures.PASSWORD)).thenReturn("new-hash");

		authService.confirmPasswordReset(request);

		ArgumentCaptor<Credential> captor = ArgumentCaptor.forClass(Credential.class);
		verify(credentialMapper).updateSecretHash(captor.capture());
		assertThat(captor.getValue().getSecretHash()).isEqualTo("new-hash");
		verify(verificationStore).remove(TestFixtures.EMAIL, VerificationPurpose.PASSWORD_RESET);
	}

	@Test
	void login_withApp_filtersRolesAndPermissions() {
		App app = deskApp();
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		stubAppAssignment(app.getId());
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword(TestFixtures.PASSWORD);
		request.setApp("desk");
		Credential credential = TestFixtures.passwordCredential("hash");
		Role deskRole = TestFixtures.tenantAdminRole();
		deskRole.setCode("admin");
		deskRole.setAppId(app.getId());
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		when(passwordEncoder.matches(TestFixtures.PASSWORD, "hash")).thenReturn(true);
		when(tenantMembershipMapper.findByUserId(user.getId()))
				.thenReturn(List.of(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId())));
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));
		when(roleMapper.findByTenantIdAndUserIdForApp(TestFixtures.TENANT_ID, user.getId(), app.getId()))
				.thenReturn(List.of(deskRole));
		when(permissionMapper.findByTenantIdAndUserIdForApp(TestFixtures.TENANT_ID, user.getId(), app.getId()))
				.thenReturn(List.of(TestFixtures.permission("desk.room.read")));
		stubIssueTokens();

		LoginResponse response = authService.login(request);

		assertThat(response.getUser().getApp()).isEqualTo("desk");
		assertThat(response.getUser().getRoles()).containsExactly("admin");
		assertThat(response.getUser().getPermissions()).containsExactly("desk.room.read");
	}

	@Test
	void login_withApp_selectsMembershipTenantWhenPrimaryHasNoApp() {
		UUID platformId = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
		App app = deskApp();
		when(appMapper.findByTenantIdAndCode(platformId, "desk")).thenReturn(null);
		when(appMapper.findByTenantIdAndCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		stubAppAssignment(app.getId());
		TenantMembership platform = TestFixtures.membership(platformId, user.getId());
		platform.setIsPrimary(true);
		TenantMembership demo = TestFixtures.membership(TestFixtures.TENANT_ID, user.getId());
		demo.setIsPrimary(false);
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword(TestFixtures.PASSWORD);
		request.setApp("desk");
		Credential credential = TestFixtures.passwordCredential("hash");
		Role deskRole = TestFixtures.tenantAdminRole();
		deskRole.setCode("admin");
		deskRole.setAppId(app.getId());
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		when(passwordEncoder.matches(TestFixtures.PASSWORD, "hash")).thenReturn(true);
		when(tenantMembershipMapper.findByUserId(user.getId())).thenReturn(List.of(platform, demo));
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(demo);
		when(roleMapper.findByTenantIdAndUserIdForApp(TestFixtures.TENANT_ID, user.getId(), app.getId()))
				.thenReturn(List.of(deskRole));
		when(permissionMapper.findByTenantIdAndUserIdForApp(TestFixtures.TENANT_ID, user.getId(), app.getId()))
				.thenReturn(List.of(TestFixtures.permission("desk.room.read")));
		stubIssueTokens();

		authService.login(request);

		ArgumentCaptor<AccessTokenClaims> captor = ArgumentCaptor.forClass(AccessTokenClaims.class);
		verify(jwtService).createAccessToken(captor.capture());
		assertThat(captor.getValue().tenantId()).isEqualTo(TestFixtures.TENANT_ID);
		assertThat(captor.getValue().app()).isEqualTo("desk");
	}

	@Test
	void switchContext_returnsAppScopedToken() {
		App app = notesApp();
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "notes")).thenReturn(app);
		stubAppAssignment(app.getId());
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(tenantMembershipMapper.findByUserId(user.getId()))
				.thenReturn(List.of(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId())));
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));
		Role notesRole = TestFixtures.tenantAdminRole();
		notesRole.setCode("sales");
		notesRole.setAppId(app.getId());
		when(roleMapper.findByTenantIdAndUserIdForApp(TestFixtures.TENANT_ID, user.getId(), app.getId()))
				.thenReturn(List.of(notesRole));
		when(permissionMapper.findByTenantIdAndUserIdForApp(TestFixtures.TENANT_ID, user.getId(), app.getId()))
				.thenReturn(List.of(TestFixtures.permission("notes.lead.create")));
		stubIssueTokens();

		SwitchContextRequest request = new SwitchContextRequest();
		request.setApp("notes");

		LoginResponse response = authService.switchContext(user.getId(), request);

		assertThat(response.getUser().getApp()).isEqualTo("notes");
		assertThat(response.getUser().getRoles()).containsExactly("sales");
		assertThat(response.getUser().getPermissions()).containsExactly("notes.lead.create");
	}

	@Test
	void listApps_returnsAssignedApps() {
		stubAppCatalog();
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(tenantMembershipMapper.findByUserId(user.getId()))
				.thenReturn(List.of(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId())));
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));

		List<AppResponse> apps = authService.listApps(user.getId(), null);

		assertThat(apps).extracting(AppResponse::getCode).containsExactly("desk");
	}

	@Test
	void login_withApp_withoutAssignment_throwsForbidden() {
		App app = deskApp();
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(
				TestFixtures.TENANT_ID, user.getId(), app.getId())).thenReturn(null);
		LoginRequest request = new LoginRequest();
		request.setEmail(TestFixtures.EMAIL);
		request.setPassword(TestFixtures.PASSWORD);
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setApp("desk");
		Credential credential = TestFixtures.passwordCredential("hash");
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		when(passwordEncoder.matches(TestFixtures.PASSWORD, "hash")).thenReturn(true);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));

		assertThatThrownBy(() -> authService.login(request))
				.hasMessage("没有开通该应用权限");
	}

	@Test
	void switchContext_withoutAssignment_throwsForbidden() {
		App app = deskApp();
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(tenantMembershipMapper.findByUserId(user.getId()))
				.thenReturn(List.of(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId())));
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));
		when(userAppAssignmentMapper.findByTenantIdAndUserIdAndAppId(
				TestFixtures.TENANT_ID, user.getId(), app.getId())).thenReturn(null);

		SwitchContextRequest request = new SwitchContextRequest();
		request.setApp("desk");

		assertThatThrownBy(() -> authService.switchContext(user.getId(), request))
				.hasMessage("没有开通该应用权限");
	}

	@Test
	void switchContext_withoutRolesOrPermissions_throwsForbidden() {
		App app = deskApp();
		when(appAdminService.requireEnabledAppByCode(TestFixtures.TENANT_ID, "desk")).thenReturn(app);
		stubAppAssignment(app.getId());
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(tenantMembershipMapper.findByUserId(user.getId()))
				.thenReturn(List.of(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId())));
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));
		when(roleMapper.findByTenantIdAndUserIdForApp(TestFixtures.TENANT_ID, user.getId(), app.getId()))
				.thenReturn(List.of());
		when(permissionMapper.findByTenantIdAndUserIdForApp(TestFixtures.TENANT_ID, user.getId(), app.getId()))
				.thenReturn(List.of());

		SwitchContextRequest request = new SwitchContextRequest();
		request.setApp("desk");

		assertThatThrownBy(() -> authService.switchContext(user.getId(), request))
				.hasMessage("No access to app: desk");
	}

	@Test
	void introspectToken_mapsJwtClaims() {
		Claims claims = io.jsonwebtoken.Jwts.claims()
				.subject(user.getId().toString())
				.add("tenantId", TestFixtures.TENANT_ID.toString())
				.add("app", "desk")
				.add("roles", "admin")
				.add("permissions", "desk.room.read")
				.expiration(java.util.Date.from(Instant.now().plusSeconds(3600)))
				.build();
		when(jwtService.parseAndValidate("token")).thenReturn(claims);
		when(jwtService.resolveJti(claims)).thenReturn("jti-1");
		when(revokedJtiMapper.findByJti("jti-1")).thenReturn(null);
		when(jwtService.resolveUserId(claims)).thenReturn(user.getId());
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(jwtService.resolveTenantId(claims)).thenReturn(TestFixtures.TENANT_ID);
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));
		when(jwtService.resolveApp(claims)).thenReturn("desk");
		when(jwtService.resolveAudience(claims)).thenReturn("desk");
		when(jwtService.resolveIssuer(claims)).thenReturn("http://localhost:8010");
		when(jwtService.resolveRoles(claims)).thenReturn(List.of("admin"));
		when(jwtService.resolvePermissions(claims)).thenReturn(List.of("desk.room.read"));
		when(jwtService.resolveDataScope(claims)).thenReturn("TENANT");
		when(jwtService.resolveOrgUnitIds(claims)).thenReturn(List.of());
		when(jwtService.resolveExpiresAt(claims)).thenReturn(Instant.now().plusSeconds(3600));

		TokenIntrospectResponse response = authService.introspectToken("token");

		assertThat(response.isActive()).isTrue();
		assertThat(response.getUserId()).isEqualTo(user.getId());
		assertThat(response.getApp()).isEqualTo("desk");
		assertThat(response.getAud()).isEqualTo("desk");
		assertThat(response.getRoles()).containsExactly("admin");
		assertThat(response.getPermissions()).containsExactly("desk.room.read");
	}

	@Test
	void introspectToken_inactiveWhenUserDisabled() {
		Claims claims = io.jsonwebtoken.Jwts.claims().subject(user.getId().toString()).build();
		when(jwtService.parseAndValidate("token")).thenReturn(claims);
		when(jwtService.resolveJti(claims)).thenReturn("jti-2");
		when(jwtService.resolveUserId(claims)).thenReturn(user.getId());
		user.setStatus("DISABLED");
		when(userMapper.findById(user.getId())).thenReturn(user);

		assertThat(authService.introspectToken("token").isActive()).isFalse();
	}

	@Test
	void introspectToken_reusesLiveStatusCacheButRechecksRevokedJti() {
		stubActiveIntrospect("token", "jti-cache");

		assertThat(authService.introspectToken("token").isActive()).isTrue();
		assertThat(authService.introspectToken("token").isActive()).isTrue();

		verify(userMapper, times(1)).findById(user.getId());
		verify(tenantMapper, times(1)).findById(TestFixtures.TENANT_ID);
		verify(tenantMembershipMapper, times(1)).findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId());
		verify(revokedJtiMapper, times(2)).findByJti("jti-cache");
	}

	@Test
	void introspectToken_inactiveImmediatelyAfterUserInvalidated() {
		stubActiveIntrospect("token", "jti-invalidate");
		assertThat(authService.introspectToken("token").isActive()).isTrue();

		user.setStatus("DISABLED");
		assertThat(authService.introspectToken("token").isActive()).isTrue();

		principalLiveCache.invalidateUser(user.getId());
		assertThat(authService.introspectToken("token").isActive()).isFalse();
	}

	private void stubActiveIntrospect(String token, String jti) {
		Claims claims = io.jsonwebtoken.Jwts.claims()
				.subject(user.getId().toString())
				.add("tenantId", TestFixtures.TENANT_ID.toString())
				.build();
		when(jwtService.parseAndValidate(token)).thenReturn(claims);
		when(jwtService.resolveJti(claims)).thenReturn(jti);
		when(revokedJtiMapper.findByJti(jti)).thenReturn(null);
		when(jwtService.resolveUserId(claims)).thenReturn(user.getId());
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(jwtService.resolveTenantId(claims)).thenReturn(TestFixtures.TENANT_ID);
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));
		when(jwtService.resolveApp(claims)).thenReturn("desk");
		when(jwtService.resolveAudience(claims)).thenReturn("portal");
		when(jwtService.resolveIssuer(claims)).thenReturn("http://localhost:8010");
		when(jwtService.resolveRoles(claims)).thenReturn(List.of("admin"));
		when(jwtService.resolvePermissions(claims)).thenReturn(List.of("desk.room.read"));
		when(jwtService.resolveDataScope(claims)).thenReturn("TENANT");
		when(jwtService.resolveOrgUnitIds(claims)).thenReturn(List.of());
		when(jwtService.resolveExpiresAt(claims)).thenReturn(Instant.now().plusSeconds(3600));
	}

	@Test
	void exchange_rejectsUnknownAudience() {
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(jwtService.isAllowedAudience("hop")).thenReturn(false);
		TokenExchangeRequest request = new TokenExchangeRequest();
		request.setAudience("hop");

		assertThatThrownBy(() -> authService.exchange(user.getId(), request))
				.hasMessageContaining("Unsupported audience");
	}

	@Test
	void exchange_mcp_derivesDeskScopesFromDeskAssignment() {
		stubExchangePrincipal();
		when(jwtService.isAllowedAudience("mcp")).thenReturn(true);
		when(userAppAssignmentMapper.findAssignedAppsByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of(deskApp()));
		stubIssueTokens();
		TokenExchangeRequest request = new TokenExchangeRequest();
		request.setAudience("mcp");
		request.setTenantId(TestFixtures.TENANT_ID);

		LoginResponse response = authService.exchange(user.getId(), request);

		org.mockito.ArgumentCaptor<AccessTokenClaims> captor =
				org.mockito.ArgumentCaptor.forClass(AccessTokenClaims.class);
		verify(jwtService).createAccessToken(captor.capture());
		assertThat(captor.getValue().audience()).isEqualTo("mcp");
		assertThat(captor.getValue().permissions())
				.containsExactly("agent.desk.read");
		assertThat(response.getAccessToken()).isEqualTo("token");
	}

	@Test
	void exchange_mcp_intersectsClientCapWithoutRequiringAllScopes() {
		stubExchangePrincipal();
		when(jwtService.isAllowedAudience("mcp")).thenReturn(true);
		when(userAppAssignmentMapper.findAssignedAppsByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of(deskApp()));
		stubIssueTokens();
		TokenExchangeRequest request = new TokenExchangeRequest();
		request.setAudience("mcp");
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setAllowedScope("agent.notes.read agent.desk.read agent.desk.propose");

		authService.exchange(user.getId(), request);

		org.mockito.ArgumentCaptor<AccessTokenClaims> captor =
				org.mockito.ArgumentCaptor.forClass(AccessTokenClaims.class);
		verify(jwtService).createAccessToken(captor.capture());
		assertThat(captor.getValue().permissions())
				.containsExactly("agent.desk.read");
	}

	@Test
	void exchange_mcp_rejectsScopeUserDoesNotHave() {
		stubExchangePrincipal();
		when(jwtService.isAllowedAudience("mcp")).thenReturn(true);
		when(userAppAssignmentMapper.findAssignedAppsByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of(deskApp()));
		TokenExchangeRequest request = new TokenExchangeRequest();
		request.setAudience("mcp");
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setScope("agent.notes.read");

		assertThatThrownBy(() -> authService.exchange(user.getId(), request))
				.hasMessageContaining("Requested scope exceeds granted permissions");
	}

	@Test
	void exchange_ai_stripsPrivilegedScopeAndRoles() {
		stubExchangePrincipal();
		when(jwtService.isAllowedAudience("ai")).thenReturn(true);
		when(permissionMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of(TestFixtures.permission("ai.chat"),
						TestFixtures.permission("ai.workflow.invoke")));
		when(roleMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of(TestFixtures.tenantAdminRole()));
		when(userAppAssignmentMapper.findAssignedAppsByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of());
		stubIssueTokens();
		TokenExchangeRequest request = new TokenExchangeRequest();
		request.setAudience("ai");
		request.setTenantId(TestFixtures.TENANT_ID);

		authService.exchange(user.getId(), request);

		ArgumentCaptor<AccessTokenClaims> captor = ArgumentCaptor.forClass(AccessTokenClaims.class);
		verify(jwtService).createAccessToken(captor.capture());
		assertThat(captor.getValue().audience()).isEqualTo("ai");
		assertThat(captor.getValue().permissions()).containsExactly("ai.chat");
		assertThat(captor.getValue().roles()).isEmpty();
	}

	@Test
	void exchange_rejectsExplicitWorkflowInvoke() {
		stubExchangePrincipal();
		when(jwtService.isAllowedAudience("ai")).thenReturn(true);
		when(permissionMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of(TestFixtures.permission("ai.workflow.invoke")));
		when(userAppAssignmentMapper.findAssignedAppsByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(List.of());
		TokenExchangeRequest request = new TokenExchangeRequest();
		request.setAudience("ai");
		request.setTenantId(TestFixtures.TENANT_ID);
		request.setScope("ai.workflow.invoke");

		assertThatThrownBy(() -> authService.exchange(user.getId(), request))
				.hasMessageContaining("Requested scope exceeds granted permissions");
	}

	@Test
	void requirePortalAccessToken_rejectsAiAudience() {
		Claims claims = io.jsonwebtoken.Jwts.claims().subject(user.getId().toString()).id("jti-ok").build();
		when(jwtService.parseAndValidate("tok")).thenReturn(claims);
		when(jwtService.resolveJti(claims)).thenReturn("jti-ok");
		when(revokedJtiMapper.findByJti("jti-ok")).thenReturn(null);
		when(jwtService.resolveUserId(claims)).thenReturn(user.getId());
		when(jwtService.resolveTenantId(claims)).thenReturn(TestFixtures.TENANT_ID);
		when(jwtService.resolveAudience(claims)).thenReturn("ai");
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(tenantMapper.findById(TestFixtures.TENANT_ID)).thenReturn(TestFixtures.tenant());
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));
		org.mockito.Mockito.lenient().when(iamProperties.getDefaultAudience()).thenReturn("portal");

		assertThatThrownBy(() -> authService.requirePortalAccessToken("tok"))
				.hasMessageContaining("portal audience required");
	}

	@Test
	void requireUsableAccessToken_rejectsRevokedJti() {
		Claims claims = io.jsonwebtoken.Jwts.claims().subject(user.getId().toString()).id("jti-revoked").build();
		when(jwtService.parseAndValidate("tok")).thenReturn(claims);
		when(jwtService.resolveJti(claims)).thenReturn("jti-revoked");
		when(revokedJtiMapper.findByJti("jti-revoked")).thenReturn(new com.iam.domain.RevokedJti());

		assertThatThrownBy(() -> authService.requireUsableAccessToken("tok"))
				.hasMessageContaining("revoked");
	}

	private void stubExchangePrincipal() {
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(tenantMembershipMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId()))
				.thenReturn(TestFixtures.membership(TestFixtures.TENANT_ID, user.getId()));
		when(roleMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId())).thenReturn(List.of());
		when(permissionMapper.findByTenantIdAndUserId(TestFixtures.TENANT_ID, user.getId())).thenReturn(List.of());
	}

	// ---- 非真人系统账号（user_type = SYSTEM）----

	@Test
	void login_systemAccountWithUsernameAndPassword_succeedsAndExposesUserType() {
		user.setUserType(com.iam.domain.UserTypes.SYSTEM);
		LoginRequest request = new LoginRequest();
		request.setUsername("testuser");
		request.setPassword(TestFixtures.PASSWORD);
		Credential credential = TestFixtures.passwordCredential("hash");
		when(userMapper.findByUsername("testuser")).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		stubSuccessfulLogin(credential);

		LoginResponse response = authService.login(request);

		assertThat(response.getAccessToken()).isEqualTo("token");
		assertThat(response.getUser().getUserType()).isEqualTo("SYSTEM");
	}

	@Test
	void toUserResponse_legacyUserWithoutUserType_isHuman() {
		user.setUserType(null);

		assertThat(AuthService.toUserResponse(user, List.of()).getUserType()).isEqualTo("HUMAN");
	}

	@Test
	void issueLoginForUser_systemAccountViaDingTalk_isRefused() {
		user.setUserType(com.iam.domain.UserTypes.SYSTEM);

		assertThatThrownBy(() -> authService.issueLoginForUser(user, null, null, AuthService.AUTH_METHOD_DINGTALK))
				.isInstanceOf(BusinessException.class)
				.hasMessage("系统账号只能用用户名和密码登录");
		verify(jwtService, never()).createAccessToken(any());
	}

	@Test
	void issueLoginForUser_systemAccountViaFxiaoke_isRefused() {
		user.setUserType(com.iam.domain.UserTypes.SYSTEM);

		assertThatThrownBy(() -> authService.issueLoginForUser(user, null, null, AuthService.AUTH_METHOD_FXIAOKE))
				.isInstanceOf(BusinessException.class)
				.hasMessage("系统账号只能用用户名和密码登录");
		verify(jwtService, never()).createAccessToken(any());
	}

	@Test
	void sendActivationCode_systemAccount_isRefused() {
		user.setUserType(com.iam.domain.UserTypes.SYSTEM);
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);

		assertThatThrownBy(() -> authService.sendActivationCode(TestFixtures.EMAIL))
				.isInstanceOf(BusinessException.class)
				.extracting(ex -> ((BusinessException) ex).getCode())
				.isEqualTo(com.iam.common.ErrorCodes.SYSTEM_ACCOUNT_PROTECTED);
		verify(verificationEmailSender, never()).sendVerificationCode(anyString(), anyString());
	}

	@Test
	void sendPasswordResetCode_systemAccount_isRefused() {
		user.setUserType(com.iam.domain.UserTypes.SYSTEM);
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);

		assertThatThrownBy(() -> authService.sendPasswordResetCode(TestFixtures.EMAIL))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("系统账号不支持邮件激活或找回密码");
		verify(verificationEmailSender, never()).sendVerificationCode(anyString(), anyString());
	}

	@Test
	void confirmPasswordReset_systemAccount_isRefusedAndPasswordUnchanged() {
		user.setUserType(com.iam.domain.UserTypes.SYSTEM);
		stubValidVerificationCode(VerificationPurpose.PASSWORD_RESET);
		when(userMapper.findByEmail(TestFixtures.EMAIL)).thenReturn(user);

		assertThatThrownBy(() -> authService.confirmPasswordReset(confirmRequest()))
				.isInstanceOf(BusinessException.class)
				.hasMessageContaining("系统账号不支持邮件激活或找回密码");
		verify(credentialMapper, never()).updateSecretHash(any());
	}

	@Test
	void confirmActivation_enforcesUserPasswordPolicy() {
		ConfirmPasswordRequest tooShort = confirmRequest();
		tooShort.setNewPassword("12345");
		tooShort.setConfirmPassword("12345");
		assertThatThrownBy(() -> authService.confirmActivation(tooShort))
				.isInstanceOf(BusinessException.class).hasMessageContaining("至少 6 位");

		ConfirmPasswordRequest controlChar = confirmRequest();
		controlChar.setNewPassword("abc\n123");
		controlChar.setConfirmPassword("abc\n123");
		assertThatThrownBy(() -> authService.confirmActivation(controlChar))
				.isInstanceOf(BusinessException.class).hasMessageContaining("控制字符");
	}

	@Test
	void changeMyPassword_enforcesUserPasswordPolicy() {
		Credential credential = TestFixtures.passwordCredential("old-hash");
		when(userMapper.findById(user.getId())).thenReturn(user);
		when(credentialMapper.findByUserIdAndType(user.getId(), AuthService.CREDENTIAL_PASSWORD)).thenReturn(credential);
		when(passwordEncoder.matches("oldpass", "old-hash")).thenReturn(true);

		com.iam.dto.ChangeMyPasswordRequest tooLong = new com.iam.dto.ChangeMyPasswordRequest();
		tooLong.setCurrentPassword("oldpass");
		tooLong.setNewPassword("a".repeat(21));
		tooLong.setConfirmPassword("a".repeat(21));
		assertThatThrownBy(() -> authService.changeMyPassword(user.getId(), tooLong))
				.isInstanceOf(BusinessException.class).hasMessageContaining("不能超过 20 位");

		com.iam.dto.ChangeMyPasswordRequest ok = new com.iam.dto.ChangeMyPasswordRequest();
		ok.setCurrentPassword("oldpass");
		ok.setNewPassword("abc 12");
		ok.setConfirmPassword("abc 12");
		when(passwordEncoder.encode("abc 12")).thenReturn("new-hash");
		authService.changeMyPassword(user.getId(), ok);
		verify(credentialMapper).updateSecretHash(any());
	}
}
