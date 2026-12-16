package com.iam.security;

import com.github.benmanes.caffeine.cache.Ticker;
import com.iam.common.BusinessException;
import com.iam.common.ErrorCodes;
import com.iam.config.IamProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptGuardTest {

	@AfterEach
	void tearDown() {
		RequestContextHolder.resetRequestAttributes();
	}

	@Test
	void lockPersistsFullDurationEvenWhenTriggeredNearEndOfWindow() {
		AtomicLong nanos = new AtomicLong(Duration.ofHours(1).toNanos());
		Ticker ticker = nanos::get;

		IamProperties props = new IamProperties();
		props.getLoginGuard().setMaxFailedAttempts(3);
		props.getLoginGuard().setWindowMinutes(15);
		props.getLoginGuard().setLockMinutes(15);
		LoginAttemptGuard guard = new LoginAttemptGuard(props, ticker);

		MockHttpServletRequest req = new MockHttpServletRequest();
		req.setRemoteAddr("203.0.113.10");
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(req));

		guard.recordLoginFailure("alice@example.com");
		guard.recordLoginFailure("alice@example.com");

		// 14 分钟后才触发第 3 次失败：如果未刷新 Caffeine 写入时间，1 分钟后锁定就会随窗口提前失效。
		nanos.addAndGet(Duration.ofMinutes(14).toNanos());
		guard.recordLoginFailure("alice@example.com");

		// 第 16 分钟（仅锁过去 2 分钟）：仍然必须处于锁定状态。
		nanos.addAndGet(Duration.ofMinutes(2).toNanos());
		assertThatThrownBy(() -> guard.checkLoginAllowed("alice@example.com"))
				.isInstanceOf(BusinessException.class)
				.satisfies(ex -> assertThat(((BusinessException) ex).getCode()).isEqualTo(ErrorCodes.TOO_MANY_REQUESTS));

		// 第 30 分钟（锁满 15 分钟后）才解除。
		nanos.addAndGet(Duration.ofMinutes(14).toNanos());
		assertThatCode(() -> guard.checkLoginAllowed("alice@example.com")).doesNotThrowAnyException();
	}
}
