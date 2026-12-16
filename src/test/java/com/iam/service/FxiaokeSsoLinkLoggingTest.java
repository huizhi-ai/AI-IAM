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
import com.iam.domain.Tenant;
import com.iam.domain.User;
import com.iam.dto.FxiaokeSsoLoginRequest;
import com.iam.dto.LoginResponse;
import com.iam.dto.UserResponse;
import com.iam.mapper.UserMapper;
import com.iam.service.FxiaokeAccountProvisioner.LinkOutcome;
import com.iam.service.FxiaokeAccountProvisioner.LinkRejectReason;
import com.iam.service.FxiaokeAccountProvisioner.LinkResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 首登按邮箱绑定的日志必须不脱敏、带全量上下文：openUserId、纷享姓名/邮箱/手机、匹配到的 IAM 用户
 * id/username/email/status、租户、app、原因；授权码 code 不打印。
 */
@ExtendWith(MockitoExtension.class)
class FxiaokeSsoLinkLoggingTest {

	private static final String OPEN_USER_ID = "FSUID_LOG_0001";
	private static final String AUTH_CODE = "secret-oauth-code-123";
	private static final UUID REQUESTED_TENANT = UUID.randomUUID();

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

	@BeforeEach
	void setUp() {
		logger = (Logger) LoggerFactory.getLogger(FxiaokeSsoService.class);
		appender = new ListAppender<>();
		appender.start();
		logger.addAppender(appender);
		logger.setLevel(Level.INFO);
		lenient().when(fxiaokeProperties.isSsoConfigured()).thenReturn(true);
		lenient().when(fxiaokeProperties.isLinkExistingByEmail()).thenReturn(true);
		lenient().when(fxiaokeProperties.getDefaultTenantCode()).thenReturn("demo");
		lenient().when(fxiaokeClient.resolveOpenUserIdByCode(AUTH_CODE)).thenReturn(OPEN_USER_ID);
		lenient().when(fxiaokeClient.queryEmployeeByOpenUserId(OPEN_USER_ID)).thenReturn(
				new FxiaokeEmployee(OPEN_USER_ID, "Alex", "Alex@example.com", "13800000000"));
		lenient().when(accountProvisioner.findByOpenUserId(OPEN_USER_ID)).thenReturn(null);
	}

	@AfterEach
	void tearDown() {
		logger.detachAppender(appender);
	}

	private static FxiaokeSsoLoginRequest request() {
		FxiaokeSsoLoginRequest request = new FxiaokeSsoLoginRequest();
		request.setCode(AUTH_CODE);
		request.setState("state");
		request.setTenantId(REQUESTED_TENANT);
		request.setApp("notes");
		return request;
	}

	private static User iamUser(String status) {
		User user = new User();
		user.setId(UUID.randomUUID());
		user.setUsername("alex");
		user.setDisplayName("Mark");
		user.setEmail("Alex@example.com");
		user.setStatus(status);
		return user;
	}

	private static Tenant tenant() {
		Tenant tenant = new Tenant();
		tenant.setId(UUID.randomUUID());
		tenant.setCode("demo");
		return tenant;
	}

	private String logged(Level level) {
		return appender.list.stream()
				.filter(e -> e.getLevel() == level)
				.map(ILoggingEvent::getFormattedMessage)
				.reduce("", (a, b) -> a + "\n" + b);
	}

	@Test
	void rejectionLog_hasFullContext_andNoAuthCode() {
		User disabled = iamUser("DISABLED");
		when(accountProvisioner.linkExistingUserByEmail(eq(OPEN_USER_ID), eq("Alex"), eq("Alex@example.com"),
				eq("13800000000"))).thenReturn(new LinkResult(LinkOutcome.REJECTED, null, null, disabled.getId(),
				LinkRejectReason.USER_DISABLED, "账号已停用，请联系管理员", "alex@example.com", disabled,
				List.of(disabled), null, null, false, List.of(), List.of(), null));

		assertThrows(BusinessException.class, () -> fxiaokeSsoService.loginByFxiaokeCode(request()));

		String warn = logged(Level.WARN);
		assertThat(warn).contains("link-existing-by-email", OPEN_USER_ID, "Alex", "Alex@example.com",
				"13800000000", disabled.getId().toString(), "username=alex", "email=Alex@example.com",
				"status=DISABLED", "USER_DISABLED", "demo", REQUESTED_TENANT.toString(), "app=notes");
		assertThat(warn).doesNotContain("*");
		assertThat(logged(Level.WARN) + logged(Level.INFO) + logged(Level.ERROR)).doesNotContain(AUTH_CODE);
	}

	@Test
	void ambiguousRejectionLog_listsEveryMatchedUser() {
		User a = iamUser("ACTIVE");
		User b = iamUser("ACTIVE");
		b.setEmail("alex@example.com");
		when(accountProvisioner.linkExistingUserByEmail(any(), any(), any(), any())).thenReturn(new LinkResult(
				LinkOutcome.REJECTED, null, null, null, LinkRejectReason.AMBIGUOUS_EMAIL,
				"该纷享账号的邮箱对应多个 IAM 账号，请联系管理员", "alex@example.com", null, List.of(a, b), null,
				null, false, List.of(), List.of(), null));

		assertThrows(BusinessException.class, () -> fxiaokeSsoService.loginByFxiaokeCode(request()));

		assertThat(logged(Level.WARN)).contains("AMBIGUOUS_EMAIL", "matches 2 IAM user(s)", a.getId().toString(),
				b.getId().toString(), OPEN_USER_ID, "Alex", "13800000000", REQUESTED_TENANT.toString(), "app=notes");
	}

	@Test
	void successLog_hasFullContext() {
		User active = iamUser("ACTIVE");
		Tenant tenant = tenant();
		FederatedIdentity identity = new FederatedIdentity();
		identity.setId(UUID.randomUUID());
		identity.setUserId(active.getId());
		when(accountProvisioner.linkExistingUserByEmail(any(), any(), any(), any())).thenReturn(new LinkResult(
				LinkOutcome.LINKED, identity, tenant.getId(), active.getId(), null, null, "alex@example.com",
				active, List.of(active), tenant, "ACTIVE", true, List.of("user"), List.of("notes"), null));
		when(userMapper.findById(active.getId())).thenReturn(active);
		UserResponse response = new UserResponse();
		response.setId(active.getId());
		response.setTenantId(tenant.getId());
		when(authService.issueLoginForUser(any(), any(), any(), eq(AuthService.AUTH_METHOD_FXIAOKE)))
				.thenReturn(new LoginResponse("token", 3600L, response));

		fxiaokeSsoService.loginByFxiaokeCode(request());

		assertThat(logged(Level.INFO)).contains("linked fxiaoke employee", OPEN_USER_ID, "Alex",
				"Alex@example.com", "13800000000", active.getId().toString(), "username=alex",
				"status=ACTIVE", "code=demo", tenant.getId().toString(), "membership created", "[user]", "[notes]",
				REQUESTED_TENANT.toString(), "app=notes");
		assertThat(logged(Level.INFO) + logged(Level.WARN)).doesNotContain(AUTH_CODE);
	}
}
