package com.iam.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.iam.client.FxiaokeClient;
import com.iam.client.fxiaoke.FxiaokeEmployee;
import com.iam.common.BusinessException;
import com.iam.config.FxiaokeProperties;
import com.iam.domain.FederatedIdentity;
import com.iam.domain.User;
import com.iam.dto.FxiaokeSsoLoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.UserResponse;
import com.iam.mapper.UserMapper;
import com.iam.service.FxiaokeAccountProvisioner.LinkOutcome;
import com.iam.service.FxiaokeAccountProvisioner.LinkResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 纷享登录成功后的手机号回填：三条成功路径（已有身份 / 按邮箱绑定 / 新建用户）都要做到
 * 空 → 填入纷享原值、非空 → 不动、回填失败 → 登录照常成功并记带上下文的 warn。
 */
@ExtendWith(MockitoExtension.class)
class FxiaokeSsoPhoneBackfillTest {

	private static final String OPEN_USER_ID = "FSUID_PHONE_0001";
	private static final String FX_PHONE = "+86-13800000000";
	private static final UUID REQUESTED_TENANT = UUID.randomUUID();
	private static final UUID LOGIN_TENANT = UUID.randomUUID();

	@Mock private FxiaokeProperties fxiaokeProperties;
	@Mock private FxiaokeClient fxiaokeClient;
	@Mock private FxiaokeAccountProvisioner accountProvisioner;
	@Mock private UserMapper userMapper;
	@Mock private AuthService authService;
	@Mock private SsoStateService ssoStateService;
	@Mock private AuditService auditService;
	@InjectMocks private FxiaokeSsoService fxiaokeSsoService;

	private ListAppender<ILoggingEvent> appender;
	private Logger logger;
	private User user;

	@BeforeEach
	void setUp() {
		logger = (Logger) LoggerFactory.getLogger(FxiaokeSsoService.class);
		appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		logger.setLevel(Level.INFO);
		lenient().when(fxiaokeProperties.isSsoConfigured()).thenReturn(true);
		lenient().when(fxiaokeProperties.getDefaultTenantCode()).thenReturn("demo");
		lenient().when(fxiaokeClient.resolveOpenUserIdByCode("code")).thenReturn(OPEN_USER_ID);
		lenient().when(fxiaokeClient.queryEmployeeByOpenUserId(OPEN_USER_ID)).thenReturn(
				new FxiaokeEmployee(OPEN_USER_ID, "Alex", "alex@example.com", FX_PHONE));

		user = new User();
		user.setId(UUID.randomUUID());
		user.setUsername("alex");
		user.setDisplayName("Mark");
		user.setEmail("alex@example.com");
		user.setStatus("ACTIVE");
		lenient().when(userMapper.findById(user.getId())).thenReturn(user);
		UserResponse userResponse = new UserResponse();
		userResponse.setId(user.getId());
		userResponse.setTenantId(LOGIN_TENANT);
		lenient().when(authService.issueLoginForUser(any(), any(), any(), eq(AuthService.AUTH_METHOD_FXIAOKE)))
				.thenReturn(new LoginResponse("token", 3600L, userResponse));
	}

	@AfterEach
	void tearDown() {
		logger.detachAppender(appender);
	}

	private static FxiaokeSsoLoginRequest request() {
		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode("code");
		request.setState("state");
		request.setTenantId(REQUESTED_TENANT);
		request.setApp("notes");
		return request;
	}

	private FederatedIdentity identity() {
		FederatedIdentity identity = new FederatedIdentity();
		identity.setId(UUID.randomUUID());
		identity.setUserId(user.getId());
		identity.setProvider("FXIAOKE");
		identity.setSubject(OPEN_USER_ID);
		return identity;
	}

	private void existingIdentity() {
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(identity());
	}

	private void firstLoginLinksByEmail() {
		when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(accountProvisioner.linkExistingUserByEmail(eq(OPEN_USER_ID), any(), any(), any()))
				.thenReturn(new LinkResult(LinkOutcome.LINKED, identity(), LOGIN_TENANT, user.getId(), null, null));
	}

	private String logged(Level level) {
		return appender.list.stream()
				.filter(e -> e.getLevel() == level)
				.map(ILoggingEvent::getFormattedMessage)
				.reduce("", (a, b) -> a + "\n" + b);
	}

	private void assertLoginSucceeded(LoginResponse response) {
		assertThat(response.getAccessToken()).isEqualTo("token");
		verify(auditService).record(eq(AuditService.SSO_SUCCESS), any(), eq(user.getId()), eq(true), any());
	}

	// ---------------- (a) 已有身份 ----------------

	@Test
	void existingIdentity_emptyPhone_isFilledWithRawFxiaokePhone() {
		existingIdentity();
		when(userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE)).thenReturn(1);

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(userMapper).fillPhoneIfBlank(user.getId(), FX_PHONE);
		assertThat(user.getPhone()).isEqualTo(FX_PHONE);
		assertThat(logged(Level.INFO)).contains("phone backfill (existing-identity): set phone=" + FX_PHONE,
				user.getId().toString(), "alex@example.com", OPEN_USER_ID, LOGIN_TENANT.toString());
	}

	@Test
	void existingIdentity_blankPhone_isTreatedAsEmpty() {
		user.setPhone("   ");
		existingIdentity();
		when(userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE)).thenReturn(1);

		fxiaokeSsoService.loginByFxiaokeCode(request());

		verify(userMapper).fillPhoneIfBlank(user.getId(), FX_PHONE);
		assertThat(user.getPhone()).isEqualTo(FX_PHONE);
	}

	@Test
	void existingIdentity_nonEmptyPhone_isUnchanged_andFxiaokeNotCalled() {
		user.setPhone("13900000000");
		existingIdentity();

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		assertThat(user.getPhone()).isEqualTo("13900000000");
		verify(fxiaokeClient, never()).queryEmployeeByOpenUserId(anyString());
		verify(userMapper, never()).fillPhoneIfBlank(any(), any());
	}

	@Test
	void existingIdentity_fxiaokeLookupFails_loginStillSucceeds_andWarnHasFullContext() {
		existingIdentity();
		when(fxiaokeClient.queryEmployeeByOpenUserId(OPEN_USER_ID))
				.thenThrow(BusinessException.ssoFailed("纷享销客查询员工失败：20016 token expired"));

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(userMapper, never()).fillPhoneIfBlank(any(), any());
		assertThat(user.getPhone()).isNull();
		assertThat(logged(Level.WARN)).contains("phone backfill failed at employee lookup (existing-identity)",
				user.getId().toString(), "alex", "alex@example.com", OPEN_USER_ID,
				"20016 token expired", LOGIN_TENANT.toString(), "tenantCode=demo",
				REQUESTED_TENANT.toString(), "app=notes");
	}

	@Test
	void existingIdentity_unexpectedLookupError_loginStillSucceeds() {
		existingIdentity();
		when(fxiaokeClient.queryEmployeeByOpenUserId(OPEN_USER_ID)).thenThrow(new IllegalStateException("socket reset"));

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(userMapper, never()).fillPhoneIfBlank(any(), any());
		assertThat(logged(Level.WARN)).contains("java.lang.IllegalStateException", "socket reset", OPEN_USER_ID);
	}

	@Test
	void existingIdentity_fxiaokeHasNoPhone_nothingWritten() {
		existingIdentity();
		when(fxiaokeClient.queryEmployeeByOpenUserId(OPEN_USER_ID))
				.thenReturn(new FxiaokeEmployee(OPEN_USER_ID, "Alex", "alex@example.com", " "));

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(userMapper, never()).fillPhoneIfBlank(any(), any());
		assertThat(logged(Level.WARN)).isEmpty();
	}

	@Test
	void existingIdentity_tooLongPhone_isSkippedWithWarn_loginStillSucceeds() {
		String tooLong = "+86-" + "1".repeat(40);
		existingIdentity();
		when(fxiaokeClient.queryEmployeeByOpenUserId(OPEN_USER_ID))
				.thenReturn(new FxiaokeEmployee(OPEN_USER_ID, "Alex", "alex@example.com", tooLong));

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(userMapper, never()).fillPhoneIfBlank(any(), any());
		assertThat(logged(Level.WARN)).contains("phone backfill skipped (existing-identity)", tooLong,
				"44 characters", "VARCHAR(32)", user.getId().toString(), OPEN_USER_ID, "tenantCode=demo");
	}

	@Test
	void existingIdentity_dbWriteFails_loginStillSucceeds() {
		existingIdentity();
		when(userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE))
				.thenThrow(new DataIntegrityViolationException("value too long for type character varying(32)"));

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		assertThat(user.getPhone()).isNull();
		assertThat(logged(Level.WARN)).contains("phone backfill failed at users.phone update (existing-identity)",
				FX_PHONE, user.getId().toString(), OPEN_USER_ID, "value too long", LOGIN_TENANT.toString());
	}

	@Test
	void existingIdentity_phoneSetConcurrently_isNotOverwritten() {
		existingIdentity();
		when(userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE)).thenReturn(0);

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		assertThat(user.getPhone()).isNull();
		assertThat(logged(Level.INFO)).contains("not written", "existing phone not overwritten");
	}

	// ---------------- (b) 首登按邮箱绑定已有用户 ----------------

	@Test
	void linkByEmail_emptyPhone_isFilled_withoutSecondFxiaokeCall() {
		firstLoginLinksByEmail();
		when(userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE)).thenReturn(1);

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(userMapper).fillPhoneIfBlank(user.getId(), FX_PHONE);
		verify(fxiaokeClient, times(1)).queryEmployeeByOpenUserId(OPEN_USER_ID);
		assertThat(user.getPhone()).isEqualTo(FX_PHONE);
		assertThat(logged(Level.INFO)).contains("phone backfill (link-existing-by-email): set phone=" + FX_PHONE);
	}

	@Test
	void linkByEmail_nonEmptyPhone_isUnchanged() {
		user.setPhone("13900000000");
		firstLoginLinksByEmail();

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		assertThat(user.getPhone()).isEqualTo("13900000000");
		verify(userMapper, never()).fillPhoneIfBlank(any(), any());
		verify(fxiaokeClient, times(1)).queryEmployeeByOpenUserId(OPEN_USER_ID);
	}

	@Test
	void linkByEmail_phoneWriteFails_loginStillSucceeds() {
		firstLoginLinksByEmail();
		when(userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE)).thenThrow(new RuntimeException("db down"));

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		assertThat(logged(Level.WARN)).contains("phone backfill failed at users.phone update (link-existing-by-email)",
				"db down", user.getId().toString(), OPEN_USER_ID, "tenantCode=demo", "app=notes");
	}

	@Test
	void linkByEmail_tooLongPhone_isSkipped_loginStillSucceeds() {
		String tooLong = "1".repeat(33);
		firstLoginLinksByEmail();
		when(fxiaokeClient.queryEmployeeByOpenUserId(OPEN_USER_ID))
				.thenReturn(new FxiaokeEmployee(OPEN_USER_ID, "Alex", "alex@example.com", tooLong));

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(userMapper, never()).fillPhoneIfBlank(any(), any());
		assertThat(logged(Level.WARN)).contains("phone backfill skipped (link-existing-by-email)", tooLong);
	}

	@Test
	void linkByEmail_concurrentLinkReuse_stillBackfills() {
		when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null).thenReturn(identity());
		when(accountProvisioner.linkExistingUserByEmail(any(), any(), any(), any()))
				.thenThrow(new DuplicateKeyException("uk_federated_identities_provider_subject"));
		when(userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE)).thenReturn(1);

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(userMapper).fillPhoneIfBlank(user.getId(), FX_PHONE);
		verify(fxiaokeClient, times(1)).queryEmployeeByOpenUserId(OPEN_USER_ID);
	}

	// ---------------- (c) 首登新建用户 ----------------

	@Test
	void autoProvision_passesRawPhoneToProvisioner_noExtraWriteOrFxiaokeCall() {
		when(fxiaokeProperties.isAutoProvision()).thenReturn(true);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
		when(accountProvisioner.createForOpenUserId(OPEN_USER_ID, "Alex", "alex@example.com", FX_PHONE))
				.thenAnswer(inv -> {
					user.setPhone(FX_PHONE);
					return identity();
				});

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(accountProvisioner).createForOpenUserId(OPEN_USER_ID, "Alex", "alex@example.com", FX_PHONE);
		verify(userMapper, never()).fillPhoneIfBlank(any(), any());
		verify(fxiaokeClient, times(1)).queryEmployeeByOpenUserId(OPEN_USER_ID);
		assertThat(logged(Level.INFO)).contains("phone=" + FX_PHONE, "path=auto-provision");
	}

	@Test
	void autoProvision_concurrentReuse_backfillsEmptyPhone() {
		when(fxiaokeProperties.isAutoProvision()).thenReturn(true);
		when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null).thenReturn(identity());
		when(accountProvisioner.createForOpenUserId(any(), any(), any(), any()))
				.thenThrow(new DuplicateKeyException("uk_federated_identities_provider_subject"));
		when(userMapper.fillPhoneIfBlank(user.getId(), FX_PHONE)).thenReturn(1);

		LoginResponse response = fxiaokeSsoService.loginByFxiaokeCode(request());

		assertLoginSucceeded(response);
		verify(userMapper).fillPhoneIfBlank(user.getId(), FX_PHONE);
		verify(fxiaokeClient, times(1)).queryEmployeeByOpenUserId(OPEN_USER_ID);
	}
}
