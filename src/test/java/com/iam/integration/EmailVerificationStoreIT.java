package com.iam.integration;

import com.iam.service.EmailVerificationStore;
import com.iam.service.VerificationPurpose;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class EmailVerificationStoreIT extends AbstractIntegrationTest {

	@Autowired
	private EmailVerificationStore verificationStore;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Test
	void saveAndFindValid_roundTripsThroughPostgres() {
		String email = uniqueEmail();
		String code = "123456";
		OffsetDateTime now = OffsetDateTime.now();
		runCommitted(() -> verificationStore.save(
				email,
				VerificationPurpose.ACTIVATION,
				passwordEncoder.encode(code),
				now.plusMinutes(10),
				now));

		var stored = verificationStore.findValid(email, VerificationPurpose.ACTIVATION, now);

		assertThat(stored).isPresent();
		assertThat(passwordEncoder.matches(code, stored.get().codeHash())).isTrue();
	}

	@Test
	void findValid_returnsEmptyForExpiredCode() {
		String email = uniqueEmail();
		OffsetDateTime now = OffsetDateTime.now();
		runCommitted(() -> verificationStore.save(
				email,
				VerificationPurpose.PASSWORD_RESET,
				passwordEncoder.encode("654321"),
				now.minusMinutes(1),
				now.minusMinutes(10)));

		assertThat(verificationStore.findValid(email, VerificationPurpose.PASSWORD_RESET, now)).isEmpty();
	}
}
