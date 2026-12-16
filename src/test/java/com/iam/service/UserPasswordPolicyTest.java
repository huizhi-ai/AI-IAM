package com.iam.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserPasswordPolicyTest {

	@Test
	void acceptsSimplePasswordsSpacesAndBoundaryLengths() {
		assertThat(UserPasswordPolicy.validateRequired("123456")).isNull();
		assertThat(UserPasswordPolicy.validateRequired("abc 123")).isNull();
		assertThat(UserPasswordPolicy.validateRequired("a".repeat(6))).isNull();
		assertThat(UserPasswordPolicy.validateRequired("a".repeat(20))).isNull();
		assertThat(UserPasswordPolicy.validateIfPresent("123456")).isNull();
		assertThat(UserPasswordPolicy.validateIfPresent("abc 123")).isNull();
	}

	@Test
	void rejectsTooShortTooLongAndControlChars() {
		assertThat(UserPasswordPolicy.validateRequired("12345")).contains("至少 6 位");
		assertThat(UserPasswordPolicy.validateRequired("a".repeat(21))).contains("不能超过 20 位");
		assertThat(UserPasswordPolicy.validateRequired("abc\n123")).contains("控制字符");
		assertThat(UserPasswordPolicy.validateRequired("abc\u0001123")).contains("控制字符");
		assertThat(UserPasswordPolicy.validateRequired("abc\t123")).contains("控制字符");
		assertThat(UserPasswordPolicy.validateRequired("12345")).doesNotContain("12345");
	}

	@Test
	void handlesBlankAccordingToRequiredOrOptional() {
		assertThat(UserPasswordPolicy.validateRequired(null)).isNotNull();
		assertThat(UserPasswordPolicy.validateRequired("")).isNotNull();
		assertThat(UserPasswordPolicy.validateRequired("      ")).isNotNull();

		assertThat(UserPasswordPolicy.validateIfPresent(null)).isNull();
		assertThat(UserPasswordPolicy.validateIfPresent("")).isNull();
		assertThat(UserPasswordPolicy.validateIfPresent("      ")).isNull();
	}
}
