package com.iam.common;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class EmailNormalizerTest {

	@Test
	void trimsAndLowercases() {
		assertThat(EmailNormalizer.normalize("  Alex@Example.com \t")).isEqualTo("alex@example.com");
		assertThat(EmailNormalizer.normalize("user@example.com")).isEqualTo("user@example.com");
	}

	@Test
	void nullAndBlankBecomeNull() {
		assertThat(EmailNormalizer.normalize(null)).isNull();
		assertThat(EmailNormalizer.normalize("")).isNull();
		assertThat(EmailNormalizer.normalize("   ")).isNull();
	}

	@Test
	void usesRootLocale_notJvmDefault() {
		Locale previous = Locale.getDefault();
		try {
			Locale.setDefault(Locale.forLanguageTag("tr-TR"));
			// 土耳其语环境下 "I".toLowerCase() 是无点 ı；Locale.ROOT 必须得到 ascii i
			assertThat(EmailNormalizer.normalize("ADMIN@IAM.IO")).isEqualTo("admin@iam.io");
		}
		finally {
			Locale.setDefault(previous);
		}
	}
}
