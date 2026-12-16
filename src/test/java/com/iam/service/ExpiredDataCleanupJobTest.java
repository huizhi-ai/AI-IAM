package com.iam.service;

import com.iam.config.PostgresAdvisoryLock;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExpiredDataCleanupJobTest {

	@Test
	void purgeExpired_deletesFiveLifecycleTables() {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		PostgresAdvisoryLock lock = mock(PostgresAdvisoryLock.class);
		when(lock.tryLockXact(anyLong())).thenReturn(true);
		when(jdbc.update(anyString())).thenReturn(0);
		new ExpiredDataCleanupJob(jdbc, lock).purgeExpired();
		verify(jdbc, times(5)).update(anyString());
	}

	@Test
	void purgeExpired_skipsWhenAnotherReplicaHoldsLock() {
		JdbcTemplate jdbc = mock(JdbcTemplate.class);
		PostgresAdvisoryLock lock = mock(PostgresAdvisoryLock.class);
		when(lock.tryLockXact(anyLong())).thenReturn(false);
		new ExpiredDataCleanupJob(jdbc, lock).purgeExpired();
		verify(jdbc, never()).update(anyString());
	}
}
