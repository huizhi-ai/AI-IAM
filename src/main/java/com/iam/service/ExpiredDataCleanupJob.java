package com.iam.service;

import com.iam.config.PostgresAdvisoryLock;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** 每天清过期一次性票据，避免 revoked_jtis / codes / sso_states 只增不减。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ExpiredDataCleanupJob {

	private final JdbcTemplate jdbcTemplate;
	private final PostgresAdvisoryLock advisoryLock;

	@Scheduled(cron = "${iam.cleanup-cron:0 15 3 * * *}")
	@Transactional
	public void purgeExpired() {
		if (!advisoryLock.tryLockXact(PostgresAdvisoryLock.LOCK_EXPIRED_DATA_CLEANUP)) {
			log.debug("expired data cleanup skipped: another replica holds the lock");
			return;
		}
		int jtis = jdbcTemplate.update("DELETE FROM revoked_jtis WHERE expires_at < NOW()");
		int otps = jdbcTemplate.update("DELETE FROM email_verification_codes WHERE expires_at < NOW()");
		int codes = jdbcTemplate.update("""
				DELETE FROM authorization_codes
				WHERE expires_at < NOW() OR consumed_at IS NOT NULL
				""");
		int states = jdbcTemplate.update("""
				DELETE FROM sso_states
				WHERE expires_at < NOW() OR consumed_at IS NOT NULL
				""");
		int refresh = jdbcTemplate.update("""
				DELETE FROM refresh_tokens
				WHERE expires_at < NOW() OR revoked_at IS NOT NULL
				""");
		log.info("expired data cleanup jtis={} otps={} authz={} sso={} refresh={}",
				jtis, otps, codes, states, refresh);
	}
}
