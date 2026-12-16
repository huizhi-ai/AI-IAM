package com.iam.service;

import com.iam.config.PostgresAdvisoryLock;
import com.iam.mapper.DingTalkOrgImportMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 同步后自动检测走 Spring 代理上的 {@code afterMirrorSynced}。
 * 类内部再调 {@code detectAll} 时，只有外层事务还在，导入锁才真的持有到检测结束。
 * 直接 {@code new} 出来、再 mock 掉锁的单测看不出这个边界。
 */
@ExtendWith(SpringExtension.class)
@ContextConfiguration(classes = DingTalkOrgImportChangeDetectorTransactionTest.Config.class)
class DingTalkOrgImportChangeDetectorTransactionTest {

	@Autowired
	private DingTalkOrgImportChangeDetector detector;

	@Autowired
	private DingTalkOrgSyncListener listener;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private DingTalkOrgImportMapper mapper;

	@BeforeEach
	void stubEmptyImport() {
		reset(jdbc, mapper);
		when(mapper.findUnits(isNull())).thenReturn(List.of());
		doAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive())
					.as("咨询锁 SQL 必须跑在 Spring 事务里")
					.isTrue();
			return null;
		}).when(jdbc).execute(anyString());
	}

	@Test
	void afterMirrorSyncedHoldsImportLockInsideATransaction() {
		assertThat(listener.afterMirrorSynced(UUID.randomUUID(), "SCHEDULED")).isZero();

		verify(jdbc).execute("SET LOCAL lock_timeout = '30000ms'");
		verify(jdbc).execute("SELECT pg_advisory_xact_lock(" + PostgresAdvisoryLock.LOCK_DINGTALK_ORG_IMPORT + ")");
		verify(jdbc).execute("SET LOCAL lock_timeout = DEFAULT");
	}

	@Test
	void redetectPathAlsoHoldsImportLockInsideATransaction() {
		assertThat(detector.detectAll(null).unitsChecked()).isZero();

		verify(jdbc, times(1)).execute("SELECT pg_advisory_xact_lock(" + PostgresAdvisoryLock.LOCK_DINGTALK_ORG_IMPORT + ")");
	}

	@Configuration
	@EnableTransactionManagement(proxyTargetClass = true)
	static class Config {

		@Bean
		PlatformTransactionManager transactionManager() {
			return new MarkerTransactionManager();
		}

		@Bean
		JdbcTemplate jdbcTemplate() {
			return mock(JdbcTemplate.class);
		}

		@Bean
		DingTalkOrgImportMapper dingTalkOrgImportMapper() {
			return mock(DingTalkOrgImportMapper.class);
		}

		@Bean
		PostgresAdvisoryLock advisoryLock(JdbcTemplate jdbcTemplate) {
			return new PostgresAdvisoryLock(jdbcTemplate);
		}

		@Bean
		DingTalkOrgImportChangeDetector detector(DingTalkOrgImportMapper mapper, PostgresAdvisoryLock advisoryLock) {
			return new DingTalkOrgImportChangeDetector(mapper, advisoryLock);
		}
	}

	/** 不连数据库，只把 Spring 的「当前有事务」标记立起来，用来卡住事务边界。 */
	static final class MarkerTransactionManager extends AbstractPlatformTransactionManager {

		@Override
		protected Object doGetTransaction() {
			return new Object();
		}

		@Override
		protected void doBegin(Object transaction, TransactionDefinition definition) {
		}

		@Override
		protected void doCommit(DefaultTransactionStatus status) {
		}

		@Override
		protected void doRollback(DefaultTransactionStatus status) {
		}
	}
}
