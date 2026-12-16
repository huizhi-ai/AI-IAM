package com.iam.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PostgresAdvisoryLockTest {

	@AfterEach
	void clearTransactionFlag() {
		TransactionSynchronizationManager.clear();
	}

	@Test
	void lockXact_executesPostgresAdvisoryXactLockSql() {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		PostgresAdvisoryLock lock = new PostgresAdvisoryLock(jdbc);

		runInTransaction(() -> lock.lockXact(PostgresAdvisoryLock.LOCK_PLATFORM_ADMIN_BOOTSTRAP));

		verify(jdbc).execute("SELECT pg_advisory_xact_lock(10010001)");
	}

	@Test
	void lockXactWithTimeout_setsLocalLockTimeoutThenLocks() {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		PostgresAdvisoryLock lock = new PostgresAdvisoryLock(jdbc);

		runInTransaction(() -> lock.lockXact(PostgresAdvisoryLock.LOCK_DINGTALK_ORG_IMPORT, 30_000L));

		InOrder order = inOrder(jdbc);
		order.verify(jdbc).execute("SET LOCAL lock_timeout = '30000ms'");
		order.verify(jdbc).execute("SELECT pg_advisory_xact_lock(10010004)");
		order.verify(jdbc).execute("SET LOCAL lock_timeout = DEFAULT");
	}

	@Test
	void tryLockXact_returnsTrueWhenAcquiredAndFalseWhenBusy() {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		PostgresAdvisoryLock lock = new PostgresAdvisoryLock(jdbc);

		when(jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(?)", Boolean.class, 10010003L))
				.thenReturn(true, false);

		runInTransaction(() -> {
			assertThat(lock.tryLockXact(10010003L)).isTrue();
			assertThat(lock.tryLockXact(10010003L)).isFalse();
		});
	}

	@Test
	void xactLocksRejectCallsOutsideATransaction() {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		PostgresAdvisoryLock lock = new PostgresAdvisoryLock(jdbc);

		assertThatThrownBy(() -> lock.lockXact(1L))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("必须在 Spring 事务内");
		assertThatThrownBy(() -> lock.lockXact(1L, 30_000L))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> lock.tryLockXact(1L))
				.isInstanceOf(IllegalStateException.class);
		verify(jdbc, never()).execute(anyString());
		verify(jdbc, never()).queryForObject(anyString(), eq(Boolean.class), anyLong());
	}

	private static void runInTransaction(Runnable action) {
		TransactionSynchronizationManager.setActualTransactionActive(true);
		try {
			action.run();
		}
		finally {
			TransactionSynchronizationManager.setActualTransactionActive(false);
		}
	}
}
