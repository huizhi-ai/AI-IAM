package com.iam.config;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 基于 PostgreSQL Advisory Lock 的轻量级跨副本协调器（不引入 Redis/ShedLock）。
 * 必须在事务内调用（{@code *_advisory_xact_lock} 随事务提交/回滚自动释放）。
 * 事务外调用会直接抛错：自动提交下锁随语句结束就释放，{@code SET LOCAL lock_timeout} 也不会生效。
 */
@Component
@RequiredArgsConstructor
public class PostgresAdvisoryLock {

	public static final long LOCK_PLATFORM_ADMIN_BOOTSTRAP = 1001_0001L;
	public static final long LOCK_OAUTH_CLIENT_BOOTSTRAP = 1001_0002L;
	public static final long LOCK_EXPIRED_DATA_CLEANUP = 1001_0003L;
	/** 钉钉组织：导入 / 处理待确认变更 / 变更检测 / 正式组织映射 互斥（都会读写导入部门及其基线、org_units）。 */
	public static final long LOCK_DINGTALK_ORG_IMPORT = 1001_0004L;

	/** 平台超管人数守卫：移除 platform.admin / 停用超管前串行化，防止两人互相降权后一个超管都不剩。 */
	public static final long LOCK_PLATFORM_ADMIN_GUARD = 1001_0005L;

	private final JdbcTemplate jdbcTemplate;

	/** 阻塞等待直到拿到事务级咨询锁（适合多副本同时启动时的 Bootstrap 串行化）。 */
	public void lockXact(long key) {
		requireTransaction();
		jdbcTemplate.execute("SELECT pg_advisory_xact_lock(" + key + ")");
	}

	/**
	 * 阻塞等待事务级咨询锁，最多等 timeoutMs 毫秒（本事务内 SET LOCAL lock_timeout，事务结束自动恢复）；
	 * 超时抛 {@link org.springframework.dao.DataAccessException}（PostgreSQL lock_not_available），事务回滚。
	 */
	public void lockXact(long key, long timeoutMs) {
		requireTransaction();
		long ms = Math.max(1L, timeoutMs);
		jdbcTemplate.execute("SET LOCAL lock_timeout = '" + ms + "ms'");
		jdbcTemplate.execute("SELECT pg_advisory_xact_lock(" + key + ")");
		jdbcTemplate.execute("SET LOCAL lock_timeout = DEFAULT");
	}

	/** 非阻塞尝试拿事务级咨询锁；拿到返回 true，已被其他副本持有则立即返回 false。 */
	public boolean tryLockXact(long key) {
		requireTransaction();
		Boolean acquired = jdbcTemplate.queryForObject(
				"SELECT pg_try_advisory_xact_lock(?)", Boolean.class, key);
		return Boolean.TRUE.equals(acquired);
	}

	/**
	 * {@code pg_advisory_xact_lock} 只在当前事务内有效。没有 Spring 事务时，自动提交会在语句结束立刻放锁，
	 * {@code SET LOCAL} 也只打出 WARNING，30s 等待上限形同虚设。
	 */
	private static void requireTransaction() {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException(
					"事务级咨询锁必须在 Spring 事务内获取：事务外 pg_advisory_xact_lock 随语句结束立即释放，"
							+ "SET LOCAL lock_timeout 也不会生效");
		}
	}
}
