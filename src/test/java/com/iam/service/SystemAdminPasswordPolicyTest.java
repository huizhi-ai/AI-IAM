package com.iam.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SystemAdminPasswordPolicyTest {

	@Test
	void acceptsStrongPasswordsIncludingOverTwentyChars() {
		assertThat(SystemAdminPasswordPolicy.validate("Init-Pass-1")).isNull();
		assertThat(SystemAdminPasswordPolicy.validate("Fake-Test-Pass-0000-LongerThan20")).isNull();
	}

	@Test
	void rejectsWeakShortLongWhitespaceAndControlChars() {
		assertThat(SystemAdminPasswordPolicy.validate(null)).isNotNull();
		assertThat(SystemAdminPasswordPolicy.validate("")).isNotNull();
		assertThat(SystemAdminPasswordPolicy.validate("Ab1")).contains("至少 8 位");
		assertThat(SystemAdminPasswordPolicy.validate("Aa1".repeat(50))).contains("不能超过 128 位");
		assertThat(SystemAdminPasswordPolicy.validate("12345678")).contains("太简单");
		assertThat(SystemAdminPasswordPolicy.validate("abcdefgh")).contains("太简单");
		assertThat(SystemAdminPasswordPolicy.validate("Abc 12345")).contains("空格");
		assertThat(SystemAdminPasswordPolicy.validate("Abc\n12345")).contains("控制字符");
	}
}
