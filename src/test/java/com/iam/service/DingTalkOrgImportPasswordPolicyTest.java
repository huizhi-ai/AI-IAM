package com.iam.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

@SuppressWarnings("deprecation")
class DingTalkOrgImportPasswordPolicyTest {

	@Test
	void blankMeansNoNewAccountsAndIsNotAnError() {
		assertThat(DingTalkOrgImportPasswordPolicy.validate(null)).isNull();
		assertThat(DingTalkOrgImportPasswordPolicy.validate("")).isNull();
		assertThat(DingTalkOrgImportPasswordPolicy.validate("      ")).isNull();
	}

	@Test
	void acceptsPasswordsMatchingUserPolicy() {
		assertThat(DingTalkOrgImportPasswordPolicy.validate("123456")).isNull();
		assertThat(DingTalkOrgImportPasswordPolicy.validate("abc 123")).isNull();
		assertThat(DingTalkOrgImportPasswordPolicy.validate("Init-Pass-1")).isNull();
	}

	@Test
	void rejectsShortLongAndControlChars() {
		assertThat(DingTalkOrgImportPasswordPolicy.validate("12345")).contains("至少 6 位");
		assertThat(DingTalkOrgImportPasswordPolicy.validate("a".repeat(21))).contains("不能超过 20 位");
		assertThat(DingTalkOrgImportPasswordPolicy.validate("abc\n123")).contains("控制字符");
	}
}
