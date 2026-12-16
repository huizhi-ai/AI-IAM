package com.iam.service;

import com.iam.domain.EmailVerificationCode;
import com.iam.mapper.EmailVerificationCodeMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * Postgres-backed email verification codes — safe for multi-instance deployment.
 */
@Component
@RequiredArgsConstructor
public class EmailVerificationStore {

	public static final int MAX_FAILED_ATTEMPTS = 5;

	private final EmailVerificationCodeMapper mapper;

	public void save(String email, String purpose, String codeHash, OffsetDateTime expiresAt, OffsetDateTime sentAt) {
		EmailVerificationCode row = new EmailVerificationCode();
		row.setEmail(email);
		row.setPurpose(purpose);
		row.setCodeHash(codeHash);
		row.setExpiresAt(expiresAt);
		row.setSentAt(sentAt);
		mapper.upsert(row);
	}

	public Optional<StoredCode> findValid(String email, String purpose, OffsetDateTime now) {
		EmailVerificationCode row = mapper.findByEmailAndPurpose(email, purpose);
		if (row == null) {
			return Optional.empty();
		}
		if (row.getExpiresAt().isBefore(now) || row.getFailedAttempts() >= MAX_FAILED_ATTEMPTS) {
			mapper.deleteByEmailAndPurpose(email, purpose);
			return Optional.empty();
		}
		return Optional.of(new StoredCode(row.getCodeHash(), row.getExpiresAt(), row.getSentAt()));
	}

	/** 输错一次；满 5 次删行，堵住 6 位数字穷举。 */
	public void recordFailure(String email, String purpose) {
		mapper.incrementFailedAttempts(email, purpose);
		EmailVerificationCode row = mapper.findByEmailAndPurpose(email, purpose);
		if (row != null && row.getFailedAttempts() >= MAX_FAILED_ATTEMPTS) {
			mapper.deleteByEmailAndPurpose(email, purpose);
		}
	}

	public boolean wasSentRecently(String email, String purpose, OffsetDateTime since) {
		EmailVerificationCode row = mapper.findByEmailAndPurpose(email, purpose);
		return row != null && row.getSentAt() != null && !row.getSentAt().isBefore(since);
	}

	public void remove(String email, String purpose) {
		mapper.deleteByEmailAndPurpose(email, purpose);
	}

	public record StoredCode(String codeHash, OffsetDateTime expiresAt, OffsetDateTime sentAt) {
	}
}
