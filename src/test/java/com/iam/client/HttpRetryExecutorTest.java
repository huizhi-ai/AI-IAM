package com.iam.client;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpRetryExecutorTest {

	private final HttpRetryExecutor executor = new HttpRetryExecutor();

	@Test
	void execute_succeedsAfterTransient5xxAndNetworkFailure() {
		AtomicInteger attempts = new AtomicInteger(0);

		String result = executor.execute("test-op", () -> {
			int n = attempts.incrementAndGet();
			if (n == 1) {
				throw new ResourceAccessException("timeout");
			}
			if (n == 2) {
				throw new HttpServerErrorException(HttpStatus.BAD_GATEWAY);
			}
			return "ok";
		});

		assertThat(result).isEqualTo("ok");
		assertThat(attempts.get()).isEqualTo(3);
	}

	@Test
	void execute_doesNotRetry4xxClientErrors() {
		AtomicInteger attempts = new AtomicInteger(0);

		assertThatThrownBy(() -> executor.execute("client-err", () -> {
			attempts.incrementAndGet();
			throw new HttpClientErrorException(HttpStatus.BAD_REQUEST);
		})).isInstanceOf(HttpClientErrorException.class);

		assertThat(attempts.get()).isEqualTo(1);
	}

	@Test
	void execute_throwsAfterMaxAttemptsExhausted() {
		AtomicInteger attempts = new AtomicInteger(0);

		assertThatThrownBy(() -> executor.execute("always-fail", () -> {
			attempts.incrementAndGet();
			throw new ResourceAccessException("io error");
		})).isInstanceOf(RuntimeException.class)
				.hasMessageContaining("always-fail failed after 3 attempt(s)");

		assertThat(attempts.get()).isEqualTo(3);
	}
}
