package com.iam.service;

import com.iam.domain.EmailVerificationCode;
import com.iam.mapper.EmailVerificationCodeMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EmailVerificationStoreTest {

	@Mock
	private EmailVerificationCodeMapper mapper;

	@InjectMocks
	private EmailVerificationStore store;

	@Test
	void save_upsertsRow() {
		OffsetDateTime expiresAt = OffsetDateTime.now().plusMinutes(10);
		OffsetDateTime sentAt = OffsetDateTime.now();

		store.save("user@example.com", VerificationPurpose.ACTIVATION, "hash", expiresAt, sentAt);

		ArgumentCaptor<EmailVerificationCode> captor = ArgumentCaptor.forClass(EmailVerificationCode.class);
		verify(mapper).upsert(captor.capture());
		EmailVerificationCode row = captor.getValue();
		assertThat(row.getEmail()).isEqualTo("user@example.com");
		assertThat(row.getPurpose()).isEqualTo(VerificationPurpose.ACTIVATION);
		assertThat(row.getCodeHash()).isEqualTo("hash");
	}

	@Test
	void findValid_returnsStoredCodeWhenNotExpired() {
		OffsetDateTime now = OffsetDateTime.now();
		EmailVerificationCode row = new EmailVerificationCode();
		row.setCodeHash("hash");
		row.setExpiresAt(now.plusMinutes(5));
		row.setSentAt(now);
		when(mapper.findByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION)).thenReturn(row);

		var result = store.findValid("user@example.com", VerificationPurpose.ACTIVATION, now);

		assertThat(result).isPresent();
		assertThat(result.get().codeHash()).isEqualTo("hash");
	}

	@Test
	void findValid_deletesAndReturnsEmptyWhenExpired() {
		OffsetDateTime now = OffsetDateTime.now();
		EmailVerificationCode row = new EmailVerificationCode();
		row.setCodeHash("hash");
		row.setExpiresAt(now.minusMinutes(1));
		row.setSentAt(now.minusMinutes(10));
		when(mapper.findByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION)).thenReturn(row);

		var result = store.findValid("user@example.com", VerificationPurpose.ACTIVATION, now);

		assertThat(result).isEmpty();
		verify(mapper).deleteByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION);
	}

	@Test
	void wasSentRecently_returnsTrueWhenSentWithinWindow() {
		OffsetDateTime now = OffsetDateTime.now();
		EmailVerificationCode row = new EmailVerificationCode();
		row.setSentAt(now.minusSeconds(30));
		when(mapper.findByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION)).thenReturn(row);

		assertThat(store.wasSentRecently("user@example.com", VerificationPurpose.ACTIVATION, now.minusSeconds(60)))
				.isTrue();
	}

	@Test
	void remove_deletesByEmailAndPurpose() {
		store.remove("user@example.com", VerificationPurpose.PASSWORD_RESET);

		verify(mapper).deleteByEmailAndPurpose("user@example.com", VerificationPurpose.PASSWORD_RESET);
	}

	@Test
	void findValid_returnsEmptyWhenNoRow() {
		when(mapper.findByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION)).thenReturn(null);

		assertThat(store.findValid("user@example.com", VerificationPurpose.ACTIVATION, OffsetDateTime.now()))
				.isEmpty();
	}

	@Test
	void recordFailure_deletesAfterMaxAttempts() {
		EmailVerificationCode row = new EmailVerificationCode();
		row.setFailedAttempts(EmailVerificationStore.MAX_FAILED_ATTEMPTS);
		when(mapper.findByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION)).thenReturn(row);

		store.recordFailure("user@example.com", VerificationPurpose.ACTIVATION);

		verify(mapper).incrementFailedAttempts("user@example.com", VerificationPurpose.ACTIVATION);
		verify(mapper).deleteByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION);
	}

	@Test
	void findValid_deletesWhenFailedAttemptsExhausted() {
		OffsetDateTime now = OffsetDateTime.now();
		EmailVerificationCode row = new EmailVerificationCode();
		row.setCodeHash("hash");
		row.setExpiresAt(now.plusMinutes(5));
		row.setFailedAttempts(EmailVerificationStore.MAX_FAILED_ATTEMPTS);
		when(mapper.findByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION)).thenReturn(row);

		assertThat(store.findValid("user@example.com", VerificationPurpose.ACTIVATION, now)).isEmpty();
		verify(mapper).deleteByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION);
	}

	@Test
	void wasSentRecently_returnsFalseWhenNotSentWithinWindow() {
		OffsetDateTime now = OffsetDateTime.now();
		EmailVerificationCode row = new EmailVerificationCode();
		row.setSentAt(now.minusMinutes(5));
		when(mapper.findByEmailAndPurpose("user@example.com", VerificationPurpose.ACTIVATION)).thenReturn(row);

		assertThat(store.wasSentRecently("user@example.com", VerificationPurpose.ACTIVATION, now.minusSeconds(60)))
				.isFalse();
	}
}
